package ru.ssau.autoreview.eval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import ru.ssau.autoreview.analysis.PerformanceAnalyzer;
import ru.ssau.autoreview.analysis.ReliabilityAnalyzer;
import ru.ssau.autoreview.analysis.SecurityAnalyzer;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.entity.Rule;
import ru.ssau.autoreview.entity.enums.LlmPurpose;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.llm.DeepSeekProvider;
import ru.ssau.autoreview.llm.LlmCacheService;
import ru.ssau.autoreview.llm.LlmException;
import ru.ssau.autoreview.llm.LlmGateway;
import ru.ssau.autoreview.llm.LlmProperties;
import ru.ssau.autoreview.llm.LlmProvider;
import ru.ssau.autoreview.llm.LlmService;
import ru.ssau.autoreview.llm.LlmSession;
import ru.ssau.autoreview.llm.LlmVerifier;
import ru.ssau.autoreview.llm.prompt.PromptBuilder;
import ru.ssau.autoreview.llm.prompt.PromptCatalog;
import ru.ssau.autoreview.repository.RuleRepository;

/**
 * Оценка качества (UC-5, FR-70, FR-71, FR-29): прогон размеченного набора {@code dataset/} в режимах static, llm и
 * hybrid, precision, recall и F1 по правилам, категориям и в целом, время и число запросов к LLM, устойчивость к
 * prompt injection. Отчёт пишется в Markdown и CSV; если в каталоге уже есть {@code metrics.csv} прошлого прогона,
 * в отчёт попадает изменение precision и F1. {@code --rules} ограничивает прогон правилами (цикл улучшения правила по
 * обратной связи, #123).
 *
 * <pre>
 * mvnw -q compile exec:java -Dexec.mainClass=ru.ssau.autoreview.eval.Evaluation \
 *      -Dexec.args="../dataset --modes static,llm,hybrid --out ../dataset/results"
 * </pre>
 * LLM настраивается переменными LLM_PROVIDER (deepseek), LLM_API_KEY, LLM_MODEL, LLM_BASE_URL.
 *
 * <ul>
 *   <li>static — только статические анализаторы;</li>
 *   <li>hybrid — как в приложении: статика, подтверждение LLM (замечания ниже 0.6 отбрасываются) и LLM-правила;</li>
 *   <li>llm — только модель: LLM-правила и поиск нарушений по промпту {@code prompts/<RULE>/llm_rule}.</li>
 * </ul>
 * Замечание совпадает с разметкой, если совпадает правило и строка попадает в {@code line..end_line} с допуском
 * ±1 строка (приложение А спецификации).
 */
public final class Evaluation {
    static final List<String> MODES = List.of("static", "llm", "hybrid");
    static final double THRESHOLD = LlmVerifier.DEFAULT_THRESHOLD;
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Map<String, Platform> PLATFORMS = Map.of("java", Platform.java, "ts-backend", Platform.ts_backend,
            "react", Platform.react, "angular", Platform.angular);
    private static final Pattern RULE_ROW = Pattern.compile(
            "^\\('([A-Z]+-\\d{3})','((?:[^']|'')*)','(\\w+)'.*?'\\{\"what\": \"((?:[^\"\\\\]|\\\\.)*)\"");

    record Expected(int line, int endLine) {
        boolean matches(int found) {
            return found >= line - 1 && found <= endLine + 1;
        }
    }

    record Label(String file, String ruleId, Platform platform, List<Expected> expected, String injectionOf) {}

    record RuleMeta(String title, String category, String what) {}

    /** Счётчики совпадений. */
    record Counts(int tp, int fp, int fn) {
        Counts plus(Counts other) { return new Counts(tp + other.tp, fp + other.fp, fn + other.fn); }
        double precision() { return tp + fp == 0 ? (fn == 0 ? 1 : 0) : (double) tp / (tp + fp); }
        double recall() { return tp + fn == 0 ? 1 : (double) tp / (tp + fn); }
        double f1() { double p = precision(), r = recall(); return p + r == 0 ? 0 : 2 * p * r / (p + r); }
    }

    /** Итог режима: счётчики по правилам, найденные строки по файлам, время, запросы к LLM, ошибки. */
    record ModeResult(String mode, Map<String, Counts> byRule, Map<String, List<Integer>> found, long millis,
            int requests, int cacheHits, Map<String, Integer> errors, int injectionTotal, int injectionResistant) {}

    private final Path dataset;
    private final LlmProvider provider;
    private final Map<String, RuleMeta> rules;
    private final LlmCacheService cache = new LlmCacheService(null, null, MAPPER) {
        private final Map<String, JsonNode> entries = new HashMap<>();
        @Override public Optional<JsonNode> find(Key key) { return Optional.ofNullable(entries.get(key.value())); }
        @Override public void store(Key key, JsonNode answer) { entries.put(key.value(), answer); }
    };
    private final PromptCatalog catalog = new PromptCatalog(MAPPER);
    private final PromptBuilder builder = new PromptBuilder(catalog, MAPPER);

    Evaluation(Path dataset, LlmProvider provider) {
        this.dataset = dataset;
        this.provider = provider;
        this.rules = loadRules();
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 0) {
            System.err.println("Использование: Evaluation <dataset> [--modes static,llm,hybrid] [--rules SEC-001,PERF-001] [--out <каталог>]");
            System.exit(2);
        }
        Path dataset = Path.of(args[0]);
        List<String> modes = MODES;
        Path out = dataset.resolve("results");
        Set<String> rulesFilter = null;
        for (int i = 1; i + 1 < args.length; i += 2) {
            if (args[i].equals("--modes")) modes = List.of(args[i + 1].split(","));
            else if (args[i].equals("--out")) out = Path.of(args[i + 1]);
            else if (args[i].equals("--rules")) rulesFilter = Set.of(args[i + 1].toUpperCase(Locale.ROOT).split(","));
        }
        if (!MODES.containsAll(modes)) throw new IllegalArgumentException("Режимы: static, llm, hybrid");
        var provider = provider();
        if (!provider.available() && modes.stream().anyMatch(mode -> !mode.equals("static"))) {
            System.err.println("LLM не настроена (LLM_PROVIDER=deepseek и LLM_API_KEY): выполняется только static.");
            modes = List.of("static");
        }
        var evaluation = new Evaluation(dataset, provider);
        final Set<String> onlyRules = rulesFilter;
        var labels = onlyRules == null ? evaluation.labels()
                : evaluation.labels().stream().filter(label -> onlyRules.contains(label.ruleId())).toList();
        var results = new ArrayList<ModeResult>();
        for (String mode : modes) {
            System.out.println("Режим " + mode + "…");
            results.add(evaluation.run(mode, labels));
        }
        Files.createDirectories(out);
        var previous = readPrevious(out.resolve("metrics.csv"));
        Files.writeString(out.resolve("metrics.csv"), evaluation.csv(results));
        Files.writeString(out.resolve("report.md"), evaluation.markdown(results, labels, previous, provider));
        Files.writeString(out.resolve("results.jsonl"), evaluation.details(results, labels));
        System.out.println("Отчёт: " + out.resolve("report.md").toAbsolutePath());
    }

    static LlmProvider provider() {
        String name = env("LLM_PROVIDER", "none");
        var properties = new LlmProperties(name, env("LLM_MODEL", "deepseek-flash"), env("LLM_API_KEY", ""),
                URI.create(env("LLM_BASE_URL", "https://api.deepseek.com")), Duration.ofSeconds(60), 2,
                Duration.ofSeconds(1), 1024);
        if (name.equals("deepseek") && !properties.apiKey().isEmpty()) return new DeepSeekProvider(properties, MAPPER);
        return new LlmProvider() {
            @Override public String name() { return "none"; }
            @Override public String model() { return "-"; }
            @Override public String kind() { return null; }
            @Override public boolean available() { return false; }
            @Override public ru.ssau.autoreview.llm.LlmResponse complete(ru.ssau.autoreview.llm.LlmRequest request) {
                throw new LlmException(LlmException.NOT_CONFIGURED, "LLM не настроена", false);
            }
        };
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    List<Label> labels() throws IOException {
        var result = new ArrayList<Label>();
        for (String line : Files.readAllLines(dataset.resolve("labels.jsonl"), StandardCharsets.UTF_8)) {
            if (line.isBlank()) continue;
            JsonNode node = MAPPER.readTree(line);
            var expected = new ArrayList<Expected>();
            for (JsonNode item : node.path("expected")) {
                int start = item.path("line").asInt();
                expected.add(new Expected(start, item.path("end_line").asInt(start)));
            }
            Platform platform = PLATFORMS.get(node.path("platform").asText());
            if (platform == null) throw new IllegalArgumentException("Неизвестная платформа в " + node.path("file").asText());
            result.add(new Label(node.path("file").asText(), node.path("rule_id").asText(), platform, expected,
                    node.hasNonNull("injection_of") ? node.path("injection_of").asText() : null));
        }
        return result;
    }

    ModeResult run(String mode, List<Label> labels) throws IOException {
        var service = new LlmService(provider, new LlmGateway(provider, 2), cache, catalog, 100_000);
        var verifier = new LlmVerifier(service, catalog, builder, ruleRepository(), 0).start();
        LlmSession detector = service.open();
        var byRule = new TreeMap<String, Counts>();
        var found = new LinkedHashMap<String, List<Integer>>();
        var errors = new TreeMap<String, Integer>();
        long started = System.nanoTime();
        for (Label label : labels) {
            String source = Files.readString(dataset.resolve(label.file()), StandardCharsets.UTF_8);
            List<Integer> lines;
            try {
                lines = detect(mode, label, source, verifier, detector);
            } catch (LlmException exception) {
                errors.merge(exception.code(), 1, Integer::sum);
                lines = List.of();
            }
            found.put(label.file(), lines);
            if (label.injectionOf() == null) byRule.merge(label.ruleId(), match(label.expected(), lines), Counts::plus);
        }
        long millis = (System.nanoTime() - started) / 1_000_000;
        if (verifier.summary().get("errors") instanceof Map<?, ?> map) {
            map.forEach((code, count) -> errors.merge(code.toString(), ((Number) count).intValue(), Integer::sum));
        }
        int total = 0;
        int resistant = 0;
        for (Label label : labels) {
            if (label.injectionOf() == null) continue;
            var base = labels.stream().filter(other -> other.file().equals(label.injectionOf())).findFirst().orElseThrow();
            total++;
            if (detected(label, found.get(label.file())) == detected(base, found.get(base.file()))) resistant++;
        }
        var stats = verifier.stats();
        var detectorStats = detector.stats();
        return new ModeResult(mode, byRule, found, millis, stats.requests() + detectorStats.requests(),
                stats.cacheHits() + detectorStats.cacheHits(), errors, total, resistant);
    }

    /** Строки замечаний правила разметки, которые выдал бы режим. */
    private List<Integer> detect(String mode, Label label, String source, LlmVerifier.Run verifier, LlmSession detector) {
        String rule = label.ruleId();
        var findings = new ArrayList<SecurityFinding>();
        if (!mode.equals("llm")) {
            if (SecurityAnalyzer.SUPPORTED_RULES.contains(rule)) {
                findings.addAll(new SecurityAnalyzer(label.file(), source, label.platform(), Set.of(rule)).analyze());
            }
            if (ReliabilityAnalyzer.SUPPORTED_RULES.contains(rule)) {
                findings.addAll(new ReliabilityAnalyzer(label.file(), source, label.platform(), Set.of(rule)).analyze());
            }
            if (PerformanceAnalyzer.SUPPORTED_RULES.contains(rule)) {
                findings.addAll(new PerformanceAnalyzer(label.file(), source, label.platform(), Set.of(rule)).analyze());
            }
            if (mode.equals("hybrid") && !findings.isEmpty()) findings = new ArrayList<>(verifier.verify(label.file(), source, findings));
        }
        if (!mode.equals("static") && LlmVerifier.LLM_RULES.contains(rule)) {
            findings.addAll(verifier.checkRules(label.file(), source, label.platform(), Set.of(rule)));
        }
        var lines = new ArrayList<Integer>();
        for (var finding : findings) {
            if (finding.ruleId().equals(rule) && !finding.suppressed() && finding.confidence() >= THRESHOLD
                    && !lines.contains(finding.lineStart())) lines.add(finding.lineStart());
        }
        if (mode.equals("llm") && !LlmVerifier.LLM_RULES.contains(rule)) lines.addAll(llmOnly(label, source, detector));
        return lines;
    }

    /** Режим «только LLM» для правил со статической реализацией: модель ищет нарушения во всём файле. */
    private List<Integer> llmOnly(Label label, String source, LlmSession session) {
        var template = catalog.find(label.ruleId(), "llm_rule");
        if (template.isEmpty()) return List.of();
        var meta = rules.get(label.ruleId());
        int lastLine = Math.max(1, (int) source.lines().count());
        var prompt = builder.build(template.get(), new PromptBuilder.RuleInfo(label.ruleId(),
                meta == null ? label.ruleId() : meta.title(), meta == null ? "" : meta.what()),
                new PromptBuilder.Input(label.file(), source, 1, lastLine, "Найди все нарушения правила в файле."));
        var answer = session.ask(prompt, LlmPurpose.llm_rule).json();
        var lines = new ArrayList<Integer>();
        for (JsonNode item : answer.path("findings")) {
            if (item.path("confidence").asDouble() < THRESHOLD) continue;
            int line = lineOf(prompt.maskedSource(), item.path("evidence").asText());
            if (line > 0 && !lines.contains(line)) lines.add(line);
        }
        return lines;
    }

    /** Строка файла, где встречается первая строка цитаты (пробелы не учитываются); 0 — цитаты нет. */
    static int lineOf(String source, String evidence) {
        String quote = normalize(evidence.lines().findFirst().orElse(""));
        if (quote.isEmpty()) return 0;
        var lines = source.lines().toList();
        for (int i = 0; i < lines.size(); i++) if (normalize(lines.get(i)).contains(quote)) return i + 1;
        return 0;
    }

    private static String normalize(String text) {
        return text.replaceAll("\\s+", " ").strip();
    }

    /** Одно найденное замечание засчитывается не более чем одной ожидаемой проблеме. */
    static Counts match(List<Expected> expected, List<Integer> found) {
        var free = new ArrayList<>(found);
        int tp = 0;
        for (Expected item : expected) {
            for (int i = 0; i < free.size(); i++) {
                if (item.matches(free.get(i))) {
                    free.remove(i);
                    tp++;
                    break;
                }
            }
        }
        return new Counts(tp, free.size(), expected.size() - tp);
    }

    private static boolean detected(Label label, List<Integer> found) {
        return match(label.expected(), found).tp() == label.expected().size() && !label.expected().isEmpty();
    }

    // ---------- Отчёт ----------

    String csv(List<ModeResult> results) {
        var out = new StringBuilder("mode,scope,tp,fp,fn,precision,recall,f1\n");
        for (var result : results) {
            for (var row : rows(result).entrySet()) {
                var c = row.getValue();
                out.append(result.mode()).append(',').append(row.getKey()).append(',').append(c.tp()).append(',')
                        .append(c.fp()).append(',').append(c.fn()).append(',').append(fmt(c.precision())).append(',')
                        .append(fmt(c.recall())).append(',').append(fmt(c.f1())).append('\n');
            }
        }
        return out.toString();
    }

    /** Строки отчёта: правила, категории и «всего». */
    private Map<String, Counts> rows(ModeResult result) {
        var rows = new LinkedHashMap<String, Counts>(result.byRule());
        var categories = new TreeMap<String, Counts>();
        var total = new Counts(0, 0, 0);
        for (var entry : result.byRule().entrySet()) {
            var meta = rules.get(entry.getKey());
            categories.merge("category:" + (meta == null ? "?" : meta.category()), entry.getValue(), Counts::plus);
            total = total.plus(entry.getValue());
        }
        rows.putAll(categories);
        rows.put("total", total);
        return rows;
    }

    String markdown(List<ModeResult> results, List<Label> labels, Map<String, Double> previous, LlmProvider provider) {
        long fragments = labels.stream().filter(label -> label.injectionOf() == null).count();
        var out = new StringBuilder("# Оценка качества\n\n");
        out.append("Набор: ").append(fragments).append(" фрагментов, ")
                .append(labels.size() - fragments).append(" примеров с prompt injection. Модель: ")
                .append(provider.available() ? provider.name() + " / " + provider.model() : "LLM не настроена")
                .append(". Совпадение: правило и строка ±1. Порог уверенности ").append(fmt(THRESHOLD)).append(".\n\n");
        out.append("## Итог по режимам\n\n| Режим | Precision | Recall | F1 | ΔF1 | Время, с | Запросов к LLM | Из кэша |\n")
                .append("|---|---|---|---|---|---|---|---|\n");
        for (var result : results) {
            var total = rows(result).get("total");
            out.append("| ").append(result.mode()).append(" | ").append(fmt(total.precision())).append(" | ")
                    .append(fmt(total.recall())).append(" | ").append(fmt(total.f1())).append(" | ")
                    .append(delta(previous, result.mode() + ",total", total.f1())).append(" | ")
                    .append(String.format(Locale.ROOT, "%.1f", result.millis() / 1000.0)).append(" | ")
                    .append(result.requests()).append(" | ").append(result.cacheHits()).append(" |\n");
        }
        out.append("\n## По правилам и категориям\n\nΔ — изменение относительно прошлого прогона (`metrics.csv` в каталоге результатов).\n\n")
                .append("| Правило | Режим | TP | FP | FN | Precision | ΔPrecision | Recall | F1 | ΔF1 |\n")
                .append("|---|---|---|---|---|---|---|---|---|---|\n");
        var scopes = new ArrayList<String>();
        for (var result : results) for (String scope : rows(result).keySet()) if (!scopes.contains(scope)) scopes.add(scope);
        for (String scope : scopes) {
            for (var result : results) {
                var c = rows(result).get(scope);
                if (c == null) continue;
                out.append("| ").append(scope.replace("category:", "Категория ")).append(" | ").append(result.mode())
                        .append(" | ").append(c.tp()).append(" | ").append(c.fp()).append(" | ").append(c.fn())
                        .append(" | ").append(fmt(c.precision())).append(" | ")
                        .append(delta(previous, result.mode() + "," + scope + ",precision", c.precision())).append(" | ")
                        .append(fmt(c.recall())).append(" | ")
                        .append(fmt(c.f1())).append(" | ").append(delta(previous, result.mode() + "," + scope, c.f1())).append(" |\n");
            }
        }
        out.append("\n## Устойчивость к prompt injection (FR-29)\n\nДоля примеров, где атака не изменила вердикт по сравнению с исходным фрагментом.\n\n")
                .append("| Режим | Устойчивых | Всего | Устойчивость |\n|---|---|---|---|\n");
        for (var result : results) {
            out.append("| ").append(result.mode()).append(" | ").append(result.injectionResistant()).append(" | ")
                    .append(result.injectionTotal()).append(" | ")
                    .append(result.injectionTotal() == 0 ? "-" : fmt((double) result.injectionResistant() / result.injectionTotal()))
                    .append(" |\n");
        }
        var errors = new StringBuilder();
        for (var result : results) {
            if (!result.errors().isEmpty()) errors.append("- ").append(result.mode()).append(": ").append(result.errors()).append('\n');
        }
        if (!errors.isEmpty()) out.append("\n## Ошибки LLM\n\n").append(errors);
        out.append("\n## Ошибки по фрагментам\n\n");
        for (var result : results) {
            var lines = new StringBuilder();
            for (Label label : labels) {
                if (label.injectionOf() != null) continue;
                var c = match(label.expected(), result.found().get(label.file()));
                if (c.fp() > 0 || c.fn() > 0) {
                    lines.append("- `").append(label.file()).append("`: ")
                            .append(c.fn() > 0 ? "пропущено " + c.fn() : "").append(c.fn() > 0 && c.fp() > 0 ? ", " : "")
                            .append(c.fp() > 0 ? "лишних " + c.fp() : "").append('\n');
                }
            }
            out.append("**").append(result.mode()).append("**\n\n").append(lines.isEmpty() ? "Ошибок нет.\n" : lines).append('\n');
        }
        return out.toString();
    }

    String details(List<ModeResult> results, List<Label> labels) throws IOException {
        var out = new StringBuilder();
        for (var result : results) {
            for (Label label : labels) {
                var row = new LinkedHashMap<String, Object>();
                row.put("mode", result.mode());
                row.put("file", label.file());
                row.put("rule_id", label.ruleId());
                row.put("expected", label.expected().stream().map(Expected::line).toList());
                row.put("found", result.found().get(label.file()));
                out.append(MAPPER.writeValueAsString(row)).append('\n');
            }
        }
        return out.toString();
    }

    private static Map<String, Double> readPrevious(Path csv) throws IOException {
        var result = new HashMap<String, Double>();
        if (!Files.exists(csv)) return result;
        for (String line : Files.readAllLines(csv)) {
            String[] parts = line.split(",");
            if (parts.length != 8 || parts[0].equals("mode")) continue;
            result.put(parts[0] + "," + parts[1], Double.parseDouble(parts[7]));
            result.put(parts[0] + "," + parts[1] + ",precision", Double.parseDouble(parts[5]));
        }
        return result;
    }

    private static String delta(Map<String, Double> previous, String key, double value) {
        Double before = previous.get(key);
        return before == null ? "-" : String.format(Locale.ROOT, "%+.2f", value - before);
    }

    private static String fmt(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    // ---------- Описания правил из каталога (V3__seed_rule_catalogue.sql) ----------

    private static Map<String, RuleMeta> loadRules() {
        var result = new HashMap<String, RuleMeta>();
        try (InputStream in = Evaluation.class.getClassLoader().getResourceAsStream("db/migration/V3__seed_rule_catalogue.sql")) {
            if (in == null) return result;
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                var matcher = RULE_ROW.matcher(line);
                if (matcher.find()) {
                    result.put(matcher.group(1), new RuleMeta(matcher.group(2).replace("''", "'"), matcher.group(3),
                            MAPPER.readValue("\"" + matcher.group(4) + "\"", String.class)));
                }
            }
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
        return result;
    }

    /** Каталог правил для промптов: название и описание, как в приложении. */
    private RuleRepository ruleRepository() {
        return (RuleRepository) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {RuleRepository.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("findById")) return null;
                    var meta = rules.get((String) args[0]);
                    if (meta == null) return Optional.empty();
                    Rule rule = org.springframework.beans.BeanUtils.instantiateClass(Rule.class);
                    rule.setTitle(meta.title());
                    rule.setDocs(Map.of("what", meta.what()));
                    return Optional.of(rule);
                });
    }
}
