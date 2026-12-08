package ru.ssau.autoreview.analysis;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import ru.ssau.autoreview.analysis.SourceTokens.Token;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.entity.enums.Severity;

/**
 * Лексические проверки производительности одного файла: PERF-001 – PERF-006 по странице требований
 * «Требования к правилам производительности PERF» (#46). Типов нет, код не исполняется, поэтому правила
 * срабатывают только на однозначных шаблонах. Пять правил из шести опираются на общий поиск циклов
 * ({@link #loops()}). Тестовые файлы пропускаются. Формат замечаний как у {@link ReliabilityAnalyzer}, категория
 * {@code Performance}.
 */
public final class PerformanceAnalyzer {
    public static final Set<String> SUPPORTED_RULES =
            Set.of("PERF-001", "PERF-002", "PERF-003", "PERF-004", "PERF-005", "PERF-006");
    private static final Map<String, Set<Platform>> PLATFORMS = Map.of(
            "PERF-001", Set.of(Platform.java, Platform.ts_backend),
            "PERF-002", Set.of(Platform.java, Platform.ts_backend),
            "PERF-003", Set.of(Platform.angular),
            "PERF-004", Set.of(Platform.values()),
            "PERF-005", Set.of(Platform.values()),
            "PERF-006", Set.of(Platform.java));
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");
    private static final Pattern SKIPPED_PATH = Pattern.compile(
            "(^|/)(node_modules|dist|build|target|\\.git|test|tests|__tests__|fixtures)(/|$)"
                    + "|\\.min\\.js$|\\.d\\.ts$|Test\\.java$|\\.(spec|test)\\.tsx?$");
    private static final Set<String> JAVA_STREAM_OPS = Set.of("map", "filter", "flatMap", "forEach", "anyMatch",
            "allMatch", "noneMatch", "peek");
    private static final Set<String> TS_LOOP_METHODS = Set.of("forEach", "map", "filter", "flatMap", "some", "every",
            "reduce", "find", "findIndex");
    private static final Pattern PAGINATION = Pattern.compile("(?i).*(page|offset|cursor|after|pageable|lastid).*");
    private static final Set<String> TS_DB_RECEIVERS = Set.of("pool", "client", "db", "conn", "connection");
    private static final Set<String> COMPLETABLE_CALLBACKS = Set.of("thenApply", "thenAccept", "thenCompose",
            "thenRun", "thenCombine", "whenComplete", "handle");
    private static final Set<String> EXPRESS = Set.of("get", "post", "put", "patch", "delete", "all", "use");
    private static final Set<String> TIMER_CALLS = Set.of("addEventListener", "setTimeout", "setInterval",
            "requestAnimationFrame");
    private static final Set<String> MUTATORS = Set.of("push", "pop", "splice", "shift", "unshift");

    private final String file;
    private final String source;
    private final Platform platform;
    private final Set<String> enabled;
    private final SourceTokens scanned;
    private final List<Token> tokens;
    private final int[] lineStarts;
    private final List<SecurityFinding> findings = new ArrayList<>();
    private final Set<String> emitted = new HashSet<>();
    private List<Loop> loops = List.of();

    /** Цикл: тело — токены {@code bodyStart..bodyEnd}, {@code iterations} — число итераций, если оно известно. */
    private record Loop(int header, int bodyStart, int bodyEnd, boolean whileLoop, Set<String> variables,
            String iterated, int iterations) {
        boolean contains(int i) { return i >= bodyStart && i <= bodyEnd; }
        boolean small(int limit) { return iterations >= 0 && iterations <= limit; }
    }

    public PerformanceAnalyzer(String file, String source, Platform platform, Set<String> enabledRules) {
        if (file == null || file.isBlank()) throw new IllegalArgumentException("Путь файла обязателен");
        this.file = file;
        this.source = Objects.requireNonNull(source, "Исходный код обязателен");
        this.platform = Objects.requireNonNull(platform, "Платформа обязательна");
        Objects.requireNonNull(enabledRules, "Список правил обязателен");
        if (!SUPPORTED_RULES.containsAll(enabledRules)) {
            throw new IllegalArgumentException("Передано неподдерживаемое правило производительности");
        }
        var forPlatform = new HashSet<String>();
        for (String rule : enabledRules) if (PLATFORMS.get(rule).contains(platform)) forPlatform.add(rule);
        this.enabled = Set.copyOf(forPlatform);
        scanned = new SourceTokens(source);
        tokens = scanned.tokens;
        var starts = new ArrayList<Integer>();
        starts.add(0);
        for (int i = 0; i < source.length(); i++) if (source.charAt(i) == '\n') starts.add(i + 1);
        lineStarts = starts.stream().mapToInt(Integer::intValue).toArray();
    }

    public List<SecurityFinding> analyze() {
        String path = file.replace('\\', '/');
        if (enabled.isEmpty() || SKIPPED_PATH.matcher(path).find()) return List.of();
        loops = loops();
        if (enabled.contains("PERF-001")) databaseInLoop();
        if (enabled.contains("PERF-002") && !script(path)) blockingCalls();
        if (enabled.contains("PERF-003")) nestedSubscribe();
        if (enabled.contains("PERF-004")) linearSearch();
        if (enabled.contains("PERF-005")) expensiveInLoop();
        if (enabled.contains("PERF-006")) stringConcatenation();
        findings.sort(Comparator.comparingInt(SecurityFinding::lineStart).thenComparing(SecurityFinding::ruleId));
        return List.copyOf(findings);
    }

    // Циклы -----------------------------------------------------------------------------------------------

    private List<Loop> loops() {
        var result = new ArrayList<Loop>();
        for (int i = 0; i < tokens.size(); i++) {
            if ((at(i, "for") || at(i, "while")) && at(i + 1, "(") && !at(i - 1, ".")) {
                if (at(i, "while") && doWhileCondition(i)) continue;
                int close = close(i + 1);
                int[] body = statementBody(close + 1);
                if (body == null) continue;
                result.add(at(i, "for") ? forLoop(i, close, body) : new Loop(i, body[0], body[1], true, Set.of(), null, -1));
            } else if (at(i, "do") && at(i + 1, "{")) {
                result.add(new Loop(i, i + 1, close(i + 1), true, Set.of(), null, -1));
            } else if (at(i - 1, ".") && at(i + 1, "(") && methodLoop(i)) {
                int end = close(i + 1);
                String receiver = receiver(i);
                result.add(new Loop(i, i + 1, end, false, callbackParameters(i + 1, end), receiver, receiverSize(i)));
            }
        }
        return result;
    }

    /** {@code while} после {@code do { ... }}: условие цикла do-while, а не новый цикл. */
    private boolean doWhileCondition(int i) {
        if (!at(i - 1, "}")) return false;
        int open = openOf(i - 1, "{", "}");
        return open > 0 && at(open - 1, "do");
    }

    private int[] statementBody(int start) {
        if (start >= tokens.size()) return null;
        if (at(start, "{")) return new int[] {start, close(start)};
        int k = start;
        while (k < tokens.size() && !at(k, ";") && !at(k, "}")) {
            if (at(k, "(") || at(k, "[") || at(k, "{")) k = close(k);
            k++;
        }
        return new int[] {start, Math.min(k, tokens.size() - 1)};
    }

    private Loop forLoop(int i, int close, int[] body) {
        var variables = new HashSet<String>();
        String iterated = null;
        int iterations = -1;
        int colon = -1;
        int of = -1;
        for (int k = i + 2; k < close; k++) {
            if (at(k, "(") || at(k, "[") || at(k, "{")) { k = close(k); continue; }
            if (at(k, ":") && colon < 0 && java()) colon = k;
            if ((at(k, "of") || at(k, "in")) && of < 0 && !java()) of = k;
        }
        int split = colon >= 0 ? colon : of;
        if (split >= 0) { // for-each, for...of, for...in
            if (java()) variables.add(text(split - 1));
            else for (int k = i + 2; k < split; k++) if (identifier(k) && !at(k, "const") && !at(k, "let") && !at(k, "var")) variables.add(text(k));
            if (identifier(split + 1) && split + 2 == close) iterated = text(split + 1);
            iterations = literalSize(split + 1, close);
        } else { // классический for: переменная перед первым «=», число итераций из «< N»
            for (int k = i + 2; k < close; k++) {
                if (at(k, "=") && !at(k + 1, "=") && identifier(k - 1)) { variables.add(text(k - 1)); break; }
                if (at(k, ";")) break;
            }
            for (int k = i + 2; k < close; k++) {
                if (at(k, "<") && !at(k + 1, "<")) {
                    boolean inclusive = at(k + 1, "=");
                    int bound = integerAt(inclusive ? k + 2 : k + 1);
                    if (bound >= 0) iterations = inclusive ? bound + 1 : bound;
                    break;
                }
            }
        }
        return new Loop(i, body[0], body[1], false, variables, iterated, iterations);
    }

    /** Метод-итератор: Java {@code forEach} и операции потока после {@code stream()}; TS — методы массива с колбэком. */
    private boolean methodLoop(int i) {
        String name = text(i);
        if (java()) {
            if (name.equals("forEach")) return true;
            return JAVA_STREAM_OPS.contains(name) && chainHasStream(i);
        }
        if (!TS_LOOP_METHODS.contains(name)) return false;
        int end = close(i + 1);
        for (int k = i + 2; k < end; k++) if (arrow(k) || at(k, "function")) return true;
        return false;
    }

    private boolean chainHasStream(int i) {
        for (int k = chainStart(i); k < i; k++) {
            if ((at(k, "stream") || at(k, "parallelStream")) && at(k - 1, ".")) return true;
            if ((at(k, "Stream") || at(k, "IntStream") || at(k, "LongStream")) && at(k + 1, ".")) return true;
        }
        return false;
    }

    /** Начало цепочки вызовов перед токеном {@code i}: {@code a.b(...).c[...].i}. */
    private int chainStart(int i) {
        int k = i;
        while (k > 0 && at(k - 1, ".")) {
            int prev = k - 2;
            while (prev >= 0 && (at(prev, ")") || at(prev, "]"))) {
                prev = at(prev, ")") ? openOf(prev, "(", ")") - 1 : openOf(prev, "[", "]") - 1;
            }
            if (prev < 0 || (!identifier(prev) && !at(prev, "this"))) return Math.max(prev + 1, 0);
            k = prev;
        }
        return k;
    }

    /** Имя коллекции перед {@code .method}: {@code orders.filter} → orders; иначе null. */
    private String receiver(int method) {
        return identifier(method - 2) && !at(method - 3, ".") ? text(method - 2) : null;
    }

    /** Число элементов литерала перед {@code .method}: {@code [a, b].forEach}, {@code List.of(a, b).forEach}. */
    private int receiverSize(int method) {
        int end = method - 2;
        if (at(end, "]")) return literalSize(openOf(end, "[", "]"), end + 1);
        if (at(end, ")")) {
            int open = openOf(end, "(", ")");
            return literalSize(open - 3, end + 1);
        }
        return -1;
    }

    /** Размер литерала {@code [..]}, {@code List.of(..)}, {@code Arrays.asList(..)}, {@code Set.of(..)} в {@code from..to-1}. */
    private int literalSize(int from, int to) {
        if (from < 0) return -1;
        if (at(from, "[")) {
            int end = close(from);
            return end + 1 == to ? SourceTokens.arguments(tokens, from, end).size() : -1;
        }
        boolean factory = (at(from, "List") || at(from, "Set")) && at(from + 2, "of")
                || at(from, "Arrays") && at(from + 2, "asList");
        if (factory && at(from + 1, ".") && at(from + 3, "(")) {
            int end = close(from + 3);
            return end + 1 == to ? SourceTokens.arguments(tokens, from + 3, end).size() : -1;
        }
        return -1;
    }

    /** Параметры колбэка в аргументах вызова {@code open..end}: {@code (a, b) =>}, {@code x ->}, {@code function (a)}. */
    private Set<String> callbackParameters(int open, int end) {
        var names = new HashSet<String>();
        for (int k = open + 1; k < end; k++) {
            if (!arrow(k)) {
                if (at(k, "function") && at(k + 1, "(")) collectParameters(k + 1, close(k + 1), names);
                continue;
            }
            int before = k - 1;
            if (at(before, ")")) collectParameters(openOf(before, "(", ")"), before, names);
            else if (identifier(before)) names.add(text(before));
        }
        return names;
    }

    private void collectParameters(int open, int end, Set<String> names) {
        for (int k = open + 1; k < end; k++) {
            if (identifier(k) && (at(k - 1, "(") || at(k - 1, ",") || at(k - 1, "{") || at(k - 1, "["))) names.add(text(k));
        }
    }

    /** {@code =>} (TS) или {@code ->} (Java); {@code k} — первый символ. */
    private boolean arrow(int k) {
        return (at(k, "=") || at(k, "-")) && at(k + 1, ">") && tokens.get(k).end() == tokens.get(k + 1).start();
    }

    private List<Loop> enclosing(int i) {
        return loops.stream().filter(loop -> loop.contains(i)).toList();
    }

    private Loop innermost(List<Loop> list) {
        return list.stream().max(Comparator.comparingInt(Loop::bodyStart)).orElse(null);
    }

    /** Переменные, объявленные в теле цикла: {@code const x}, {@code Type x =}, параметры вложенных колбэков. */
    private Set<String> declaredIn(Loop loop) {
        var names = new HashSet<String>(loop.variables());
        for (int k = loop.bodyStart(); k <= loop.bodyEnd() && k < tokens.size(); k++) {
            if ((at(k, "const") || at(k, "let") || at(k, "var")) && identifier(k + 1)) names.add(text(k + 1));
            if (identifier(k) && (at(k + 1, "=") && !at(k + 2, "=") || at(k + 1, ":") && java())
                    && (identifier(k - 1) && !at(k - 1, "return") || at(k - 1, ">") || at(k - 1, "]"))) names.add(text(k));
            if (arrow(k)) {
                if (identifier(k - 1)) names.add(text(k - 1));
                else if (at(k - 1, ")")) collectParameters(openOf(k - 1, "(", ")"), k - 1, names);
            }
        }
        return names;
    }

    // PERF-001 --------------------------------------------------------------------------------------------

    private void databaseInLoop() {
        Map<String, String> types = java() ? declaredTypes() : Map.of();
        Set<String> tsConnections = java() ? Set.of() : tsConnections();
        for (int i = 2; i < tokens.size(); i++) {
            if (!at(i - 1, ".") || !at(i + 1, "(") || !identifier(i - 2)) continue;
            String receiver = text(i - 2);
            String method = text(i);
            boolean query = java() ? javaQuery(receiver, types.getOrDefault(receiver, ""), method)
                    : method.equals("query") && (TS_DB_RECEIVERS.contains(receiver) || tsConnections.contains(receiver));
            if (!query) continue;
            var around = enclosing(i).stream().filter(loop -> !loop.small(3)).toList();
            if (around.isEmpty()) continue;
            int end = close(i + 1);
            var arguments = identifiersIn(i + 2, end);
            if (around.stream().allMatch(loop -> loop.whileLoop() && arguments.stream().anyMatch(a -> PAGINATION.matcher(a).matches()))) continue;
            Loop loop = innermost(around);
            String dependsOn = null;
            for (Loop candidate : around) {
                var declared = declaredIn(candidate);
                for (String argument : arguments) if (declared.contains(argument)) { dependsOn = argument; break; }
                if (dependsOn != null) break;
            }
            String call = receiver + "." + method + "(...)";
            int loopLine = lineAt(loop.header());
            if (dependsOn != null) {
                emit("PERF-001", Severity.MEDIUM, i - 2, end, "Запрос к БД " + call + " выполняется на каждой итерации цикла (строка "
                        + loopLine + "). Аргумент зависит от " + dependsOn + ": для 500 элементов это 500 запросов вместо одного.",
                        "Соберите идентификаторы и выполните один запрос: findAllById в Spring Data, WHERE id = ANY($1) в "
                                + "node-postgres. Затем работайте с результатом через Map по идентификатору.");
            } else {
                emit("PERF-001", Severity.LOW, i - 2, end, "Запрос к БД " + call + " выполняется на каждой итерации цикла (строка "
                        + loopLine + "), хотя его аргументы от итерации не зависят.",
                        "Выполните запрос один раз перед циклом и используйте результат внутри цикла.");
            }
        }
    }

    private static boolean javaQuery(String receiver, String type, String method) {
        boolean repository = endsWithAny(receiver, "Repository", "Repo", "repository", "repo")
                || endsWithAny(type, "Repository", "Repo");
        if (repository && (method.startsWith("find") || method.startsWith("exists") || method.startsWith("count")
                || method.equals("getById"))) return true;
        boolean entityManager = type.equals("EntityManager") || receiver.equals("entityManager") || receiver.equals("em");
        if (entityManager && Set.of("find", "createQuery", "createNativeQuery", "createNamedQuery").contains(method)) return true;
        boolean jdbc = type.equals("JdbcTemplate") || type.equals("NamedParameterJdbcTemplate")
                || receiver.equals("jdbcTemplate") || receiver.equals("jdbc");
        if (jdbc && (method.startsWith("query") || method.equals("update") || method.equals("batchUpdate"))) return true;
        boolean statement = Set.of("Statement", "PreparedStatement", "CallableStatement").contains(type);
        return statement && Set.of("execute", "executeQuery", "executeUpdate").contains(method);
    }

    private static boolean endsWithAny(String value, String... suffixes) {
        for (String suffix : suffixes) if (value.endsWith(suffix)) return true;
        return false;
    }

    /** TS: переменные из {@code new Pool(...)}, {@code new Client(...)}, {@code pool.connect()}. */
    private Set<String> tsConnections() {
        var names = new HashSet<String>();
        for (int i = 0; i + 3 < tokens.size(); i++) {
            if (!identifier(i) || !at(i + 1, "=")) continue;
            int k = at(i + 2, "await") ? i + 3 : i + 2;
            if (at(k, "new") && (at(k + 1, "Pool") || at(k + 1, "Client"))) names.add(text(i));
            if (identifier(k) && at(k + 1, ".") && at(k + 2, "connect")) names.add(text(i));
        }
        return names;
    }

    // PERF-002 --------------------------------------------------------------------------------------------

    private boolean script(String path) {
        return source.startsWith("#!") || Pattern.compile("(^|/)(scripts|bin|tools)/").matcher(path).find()
                || path.endsWith(".config.ts");
    }

    private void blockingCalls() {
        var contexts = java() ? javaAsyncContexts() : tsAsyncContexts();
        if (contexts.isEmpty()) return;
        Set<String> futures = java() ? declaredTypes().entrySet().stream()
                .filter(e -> e.getValue().equals("Future") || e.getValue().equals("CompletableFuture"))
                .map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()) : Set.of();
        var modules = java() ? Map.<String, String>of() : tsModules();
        for (int i = 0; i < tokens.size(); i++) {
            String call = java() ? javaBlocking(i, futures) : tsBlocking(i, modules);
            if (call == null) continue;
            Context context = null;
            for (Context candidate : contexts) {
                if (i <= candidate.start() || i >= candidate.end()) continue;
                // Java: ближайший контекст (thenApply внутри метода Mono); TS: внешний (обработчик Express, а не его колбэк).
                if (context == null || (java() ? candidate.start() > context.start() : candidate.start() < context.start())) context = candidate;
            }
            if (context == null || java() && elasticCallable(i)) continue;
            int end = at(i + 1, "(") ? close(i + 1) : i;
            String message = java()
                    ? (context.label().startsWith("метод")
                            ? "Блокирующий вызов " + call + " в " + context.label() + ": поток обработки ждёт завершения операции и не может обслуживать другие запросы."
                            : "Блокирующий вызов " + call + " внутри " + context.label() + ": поток пула ждёт завершения операции.")
                    : "Синхронный вызов " + call + " внутри " + context.label() + ": пока он выполняется, Node.js не обрабатывает другие запросы.";
            emit("PERF-002", Severity.MEDIUM, i, end, message, "Java: возвращайте Mono или Flux и комбинируйте их через flatMap, "
                    + "блокирующие библиотеки вызывайте через Mono.fromCallable с subscribeOn(Schedulers.boundedElastic()). "
                    + "TypeScript: используйте асинхронные версии API (fs.promises.*, bcrypt.hash) с await.");
        }
    }

    private record Context(int start, int end, String label) {}

    private List<Context> javaAsyncContexts() {
        var result = new ArrayList<Context>();
        for (int i = 0; i + 1 < tokens.size(); i++) {
            if ((at(i, "Mono") || at(i, "Flux")) && !at(i - 1, ".") && !at(i + 1, ".")) {
                int k = i + 1;
                if (at(k, "<")) k = angleEnd(k) + 1;
                if (identifier(k) && at(k + 1, "(")) {
                    int params = close(k + 1);
                    int open = params + 1;
                    while (open < tokens.size() && !at(open, "{") && !at(open, ";")) open++;
                    if (at(open, "{")) result.add(new Context(open, close(open), "методе " + text(k) + ", который возвращает " + text(i)));
                }
            }
            if (at(i - 1, ".") && COMPLETABLE_CALLBACKS.contains(text(i)) && at(i + 1, "(")) {
                result.add(new Context(i + 1, close(i + 1), text(i)));
            }
        }
        return result;
    }

    private String javaBlocking(int i, Set<String> futures) {
        if (at(i - 1, ".") && at(i + 1, "(")) {
            String name = text(i);
            if (name.equals("block") || name.equals("blockFirst") || name.equals("blockLast")) return "." + name + "()";
            if (name.equals("join") && at(i + 2, ")")) return ".join()";
            if (name.equals("get") && identifier(i - 2) && futures.contains(text(i - 2))) return text(i - 2) + ".get()";
            if (name.equals("sleep") && at(i - 2, "Thread")) return "Thread.sleep(...)";
        }
        return null;
    }

    /** Вызов внутри {@code Mono.fromCallable/fromRunnable(...)}, если в той же цепочке есть {@code boundedElastic}. */
    private boolean elasticCallable(int i) {
        for (int k = i; k >= 0 && !at(k, ";") && !at(k, "{"); k--) {
            if ((at(k, "fromCallable") || at(k, "fromRunnable")) && at(k + 1, "(") && close(k + 1) > i) {
                for (int m = close(k + 1); m < tokens.size() && !at(m, ";"); m++) if (at(m, "boundedElastic")) return true;
            }
        }
        return false;
    }

    private List<Context> tsAsyncContexts() {
        var result = new ArrayList<Context>();
        for (int i = 0; i + 1 < tokens.size(); i++) {
            if (at(i, "async")) {
                int k = i + 1;
                String name = null;
                if (at(k, "function")) k++;
                if (identifier(k) && at(k + 1, "(")) { name = text(k); k++; }
                if (!at(k, "(") && !(identifier(k) && arrow(k + 1))) continue;
                int params = at(k, "(") ? close(k) : k;
                int next = params + 1;
                if (at(next, ":")) while (next < tokens.size() && !at(next, "{") && !arrow(next)) next++; // тип результата
                if (arrow(next)) next += 2;
                if (at(next, "{")) result.add(new Context(next, close(next), name == null ? "async-функции" : "async-функции " + name));
                else result.add(new Context(next - 1, expressionEnd(next), "async-функции"));
            }
            if (at(i - 1, ".") && (at(i - 2, "app") || at(i - 2, "router")) && EXPRESS.contains(text(i)) && at(i + 1, "(")) {
                String route = tokens.size() > i + 2 && tokens.get(i + 2).literal() ? "(\"" + text(i + 2) + "\")" : "";
                result.add(new Context(i + 1, close(i + 1), "обработчика " + text(i - 2) + "." + text(i) + route));
            }
        }
        return result;
    }

    /** Псевдонимы модулей: {@code import fs from "node:fs"}, {@code const cp = require("child_process")}, именованный импорт. */
    private Map<String, String> tsModules() {
        var result = new HashMap<String, String>(Map.of("fs", "fs", "cp", "child_process", "child_process", "child_process",
                "crypto", "crypto", "zlib", "zlib", "bcrypt", "bcrypt"));
        for (int i = 0; i < tokens.size(); i++) {
            if (!tokens.get(i).literal()) continue;
            String module = text(i).startsWith("node:") ? text(i).substring(5) : text(i);
            if (!Set.of("fs", "child_process", "crypto", "zlib", "bcrypt").contains(module)) continue;
            int k = i - 1;
            if (at(k, "(") && at(k - 1, "require")) k -= 3; // const x = require("fs")
            else if (at(k, "from")) k--;
            else continue;
            if (at(k, "}")) { // именованный импорт: { readFileSync, execSync as run }
                for (int m = openOf(k, "{", "}") + 1; m < k; m++) {
                    if (identifier(m) && !at(m, "as") && (at(m + 1, ",") || at(m + 1, "}"))) result.put("#" + text(m), module);
                }
            } else if (identifier(k)) {
                result.put(text(k), module);
            }
        }
        return result;
    }

    private String tsBlocking(int i, Map<String, String> modules) {
        if (!at(i + 1, "(") || !identifier(i)) return null;
        String name = text(i);
        String module;
        String shown;
        if (at(i - 1, ".")) {
            if (!identifier(i - 2) || at(i - 3, ".")) return null;
            module = modules.get(text(i - 2));
            shown = text(i - 2) + "." + name;
        } else {
            module = modules.get("#" + name);
            shown = name;
        }
        if (module == null) return null;
        boolean blocking = switch (module) {
            case "fs", "zlib" -> name.endsWith("Sync");
            case "child_process" -> Set.of("execSync", "spawnSync", "execFileSync").contains(name);
            case "crypto" -> name.equals("pbkdf2Sync") || name.equals("scryptSync");
            case "bcrypt" -> name.equals("hashSync") || name.equals("compareSync");
            default -> false;
        };
        return blocking ? shown + "(...)" : null;
    }

    // PERF-003 --------------------------------------------------------------------------------------------

    private void nestedSubscribe() {
        var subscriptions = new ArrayList<int[]>(); // {позиция subscribe, открывающая скобка, закрывающая}
        for (int i = 1; i + 1 < tokens.size(); i++) {
            if (at(i, "subscribe") && at(i - 1, ".") && at(i + 1, "(")) subscriptions.add(new int[] {i, i + 1, close(i + 1)});
        }
        for (int[] inner : subscriptions) {
            int[] outer = null;
            for (int[] candidate : subscriptions) {
                if (candidate[1] < inner[0] && candidate[2] > inner[0] && (outer == null || candidate[1] > outer[1])) outer = candidate;
            }
            if (outer == null || insideTimer(outer[1], inner[0])) continue;
            int expression = chainStart(inner[0]);
            // Параметры колбэков внешнего subscribe, объявленные до внутреннего вызова, и переменные его колбэка.
            var outerNames = new HashSet<String>(callbackParameters(outer[1], expression));
            for (int k = outer[1]; k < expression; k++) {
                if ((at(k, "const") || at(k, "let") || at(k, "var")) && identifier(k + 1)) outerNames.add(text(k + 1));
                if (at(k, "function") && at(k + 1, "(")) collectParameters(k + 1, close(k + 1), outerNames);
            }
            String used = null;
            for (String name : identifiersIn(expression, inner[2])) {
                if (outerNames.contains(name)) { used = name; break; }
            }
            int outerLine = line(tokens.get(outer[0]).start());
            if (used != null) {
                emit("PERF-003", Severity.MEDIUM, inner[0], inner[0], "Вложенный subscribe: подписка внутри колбэка внешнего subscribe (строка "
                        + outerLine + ") использует " + used + ". При новом значении внешнего потока старый запрос не отменяется, "
                        + "и его ответ может перезаписать актуальные данные.", SUBSCRIBE_FIX);
            } else {
                emit("PERF-003", Severity.LOW, inner[0], inner[0], "Вложенный subscribe: подписка внутри колбэка внешнего subscribe (строка "
                        + outerLine + "). Вложенные подписки сложнее отменять и обрабатывать в них ошибки.", SUBSCRIBE_FIX);
            }
        }
    }

    private static final String SUBSCRIBE_FIX = "Объедините потоки операторами в pipe: switchMap отменяет предыдущий запрос, "
            + "mergeMap выполняет параллельно, concatMap по очереди; для независимых потоков используйте forkJoin или "
            + "combineLatest. Подписывайтесь один раз.";

    private boolean insideTimer(int from, int i) {
        for (int k = from + 1; k < i; k++) {
            if (TIMER_CALLS.contains(text(k)) && at(k + 1, "(") && close(k + 1) > i) return true;
        }
        return false;
    }

    // PERF-004 --------------------------------------------------------------------------------------------

    private void linearSearch() {
        Map<String, List<int[]>> declarations = collectionDeclarations();
        Set<String> integers = java() ? integerVariables() : Set.of();
        Set<String> methods = java() ? Set.of("contains", "indexOf", "lastIndexOf", "remove")
                : Set.of("includes", "indexOf", "lastIndexOf", "find", "findIndex", "some");
        for (int i = 2; i + 1 < tokens.size(); i++) {
            String collection = null;
            int callStart;
            if (java() && at(i, "frequency") && at(i - 1, ".") && at(i - 2, "Collections") && at(i + 1, "(") && identifier(i + 2)) {
                collection = text(i + 2);
                callStart = i - 2;
            } else if (at(i - 1, ".") && methods.contains(text(i)) && at(i + 1, "(")) {
                callStart = i - 2;
                if (identifier(i - 2) && !at(i - 3, ".")) collection = text(i - 2);
                else if (at(i - 2, "]")) {
                    int open = openOf(i - 2, "[", "]");
                    if (literalSize(open, i - 1) > 10) collection = "[...]";
                    callStart = open;
                }
            } else continue;
            if (collection == null) continue;
            if (text(i).equals("remove") && indexArgument(i + 1, integers)) continue; // remove(int) — удаление по индексу
            Integer declaredAt = collection.equals("[...]") ? Integer.valueOf(callStart) : nearestList(declarations, collection, i);
            if (declaredAt == null) continue;
            String name = collection;
            var around = enclosing(i).stream().filter(loop -> !loop.small(10) && !name.equals(loop.iterated())
                    && (name.equals("[...]") || !loop.contains(declaredAt))).toList();
            if (around.isEmpty()) continue;
            Loop loop = innermost(around);
            emit("PERF-004", Severity.MEDIUM, callStart, close(i + 1), "Линейный поиск " + name + "." + text(i)
                    + "(...) по списку выполняется на каждой итерации цикла (строка " + lineAt(loop.header())
                    + "). Время работы растёт как произведение размеров коллекций: для 10 000 × 10 000 элементов это до 100 млн сравнений.",
                    "Перед циклом постройте Set (для проверки наличия) или Map по ключу (для поиска объекта) и используйте "
                            + "внутри цикла contains, has или get.");
        }
    }

    /**
     * Объявления коллекций и других переменных: имя → {позиция, 1 — список или массив, 0 — нет}. Имя одной и той же
     * переменной встречается в разных методах с разными типами, поэтому берётся ближайшее объявление перед вызовом.
     * Литералы до 10 элементов списком не считаются.
     */
    private Map<String, List<int[]>> collectionDeclarations() {
        var result = new HashMap<String, List<int[]>>();
        for (int i = 0; i + 1 < tokens.size(); i++) {
            if (java()) {
                if (identifier(i) && Character.isUpperCase(text(i).charAt(0)) && !at(i - 1, ".")) {
                    int k = at(i + 1, "<") ? angleEnd(i + 1) + 1 : i + 1;
                    if (identifier(k) && (at(k + 1, "=") || at(k + 1, ";") || at(k + 1, ",") || at(k + 1, ")"))) {
                        boolean list = Set.of("List", "ArrayList", "LinkedList").contains(text(i)) && !smallInitializer(k + 1);
                        declare(result, text(k), k, list);
                    }
                }
                if (identifier(i) && at(i - 1, "var") && at(i + 1, "=")) {
                    declare(result, text(i), i, listInitializer(i + 2) && !smallInitializer(i + 1));
                }
            } else if (identifier(i) && !at(i - 1, ".")) {
                if (at(i + 1, ":") && !at(i + 2, ":")) { // x: T[], x: Array<T>, x: ReadonlyArray<T>
                    int k = i + 2;
                    boolean list = ((at(k, "Array") || at(k, "ReadonlyArray")) && at(k + 1, "<")
                            || identifier(k) && at(k + 1, "[") && at(k + 2, "]")) && !smallInitializer(typeEnd(k));
                    declare(result, text(i), i, list);
                } else if (at(i + 1, "=") && !at(i + 2, "=") && (at(i - 1, "const") || at(i - 1, "let") || at(i - 1, "var"))) {
                    declare(result, text(i), i, listInitializer(i + 2) && !smallInitializer(i + 1));
                }
            }
        }
        return result;
    }

    private static void declare(Map<String, List<int[]>> declarations, String name, int index, boolean list) {
        declarations.computeIfAbsent(name, key -> new ArrayList<>()).add(new int[] {index, list ? 1 : 0});
    }

    private static Integer nearestList(Map<String, List<int[]>> declarations, String name, int call) {
        int[] nearest = null;
        for (int[] declaration : declarations.getOrDefault(name, List.of())) {
            if (declaration[0] < call && (nearest == null || declaration[0] > nearest[0])) nearest = declaration;
        }
        return nearest != null && nearest[1] == 1 ? nearest[0] : null;
    }

    /** Java: переменные {@code int}, {@code long}, {@code short}, {@code byte} и счётчики классических for. */
    private Set<String> integerVariables() {
        var names = new HashSet<String>();
        for (int i = 0; i + 1 < tokens.size(); i++) {
            if (Set.of("int", "long", "short", "byte").contains(text(i)) && identifier(i + 1)) names.add(text(i + 1));
        }
        return names;
    }

    /** Аргумент {@code remove(...)} — индекс: числовой литерал или целочисленная переменная. */
    private boolean indexArgument(int open, Set<String> integers) {
        int end = close(open);
        return end == open + 2 && (integerAt(open + 1) >= 0 || integers.contains(text(open + 1)));
    }

    private int typeEnd(int k) {
        while (k < tokens.size() && !at(k, "=") && !at(k, ";") && !at(k, ",") && !at(k, ")")) {
            if (at(k, "<")) k = angleEnd(k);
            k++;
        }
        return k;
    }

    private boolean listInitializer(int k) {
        if (at(k, "await")) k++;
        if (java()) {
            if (at(k, "new") && (at(k + 1, "ArrayList") || at(k + 1, "LinkedList"))) return true;
            if (literalSize(k, statementEnd(k)) >= 0) return true;
            int end = statementEnd(k);
            return at(end - 3, "toList") && at(end - 4, ".") || containsSequence(k, end, "Collectors", ".", "toList");
        }
        if (at(k, "[")) return true;
        if ((at(k, "Array") && at(k + 2, "from")) || (at(k, "Object") && (at(k + 2, "keys") || at(k + 2, "values")))) return true;
        int end = statementEnd(k);
        for (int m = k; m < end; m++) {
            if (at(m, ".") && (at(m + 1, "map") || at(m + 1, "filter") || at(m + 1, "slice")) && at(m + 2, "(")
                    && close(m + 2) + 1 >= end) return true;
        }
        return false;
    }

    /** {@code = [..]} или {@code = List.of(..)} не больше чем из 10 элементов. */
    private boolean smallInitializer(int equals) {
        if (!at(equals, "=")) return false;
        int size = literalSize(equals + 1, statementEnd(equals + 1));
        return size >= 0 && size <= 10;
    }

    private int statementEnd(int k) {
        int m = k;
        while (m < tokens.size() && !at(m, ";") && !at(m, "}")
                && !(m > k && line(tokens.get(m).start()) > line(tokens.get(m - 1).start()) && !java() && identifier(m) && !at(m - 1, "."))) {
            if (at(m, "(") || at(m, "[") || at(m, "{")) m = close(m);
            m++;
        }
        return m;
    }

    private boolean containsSequence(int from, int to, String... values) {
        outer:
        for (int k = from; k + values.length <= to; k++) {
            for (int v = 0; v < values.length; v++) if (!at(k + v, values[v])) continue outer;
            return true;
        }
        return false;
    }

    // PERF-005 --------------------------------------------------------------------------------------------

    private void expensiveInLoop() {
        for (int i = 0; i + 1 < tokens.size(); i++) {
            int[] cost = expensive(i); // {начало аргумента, конец аргумента (не включая), начало операции}
            if (cost == null) continue;
            Loop loop = innermost(enclosing(i));
            if (loop == null || loop.small(10)) continue;
            Set<String> changing = declaredIn(loop);
            changing.addAll(mutatedIn(loop));
            boolean depends = identifiersIn(cost[0], cost[1]).stream().anyMatch(changing::contains);
            if (depends) continue;
            String operation = operationName(cost[2], i);
            boolean regex = Set.of("matches", "replaceAll", "replaceFirst", "split").contains(text(i)) && java();
            String argument = cost[1] > cost[0] ? source.substring(tokens.get(cost[0]).start(), tokens.get(cost[1] - 1).end()) : "";
            String message = regex
                    ? operation + " компилирует регулярное выражение при каждом вызове на каждой итерации цикла (строка "
                            + lineAt(loop.header()) + "), хотя шаблон " + argument + " не меняется между итерациями. "
                            + "Результат можно вычислить один раз перед циклом."
                    : operation + " выполняется на каждой итерации цикла (строка " + lineAt(loop.header()) + ")"
                            + (argument.isEmpty() ? ", хотя результат всегда одинаков." : ", хотя " + argument + " не меняется между итерациями.")
                            + " Результат можно вычислить один раз перед циклом.";
            emit("PERF-005", Severity.LOW, cost[2], at(i + 1, "(") ? close(i + 1) : i, message,
                    "Выполните вычисление один раз перед циклом и переиспользуйте результат: скомпилированный Pattern, "
                            + "готовый форматтер, разобранный объект, отсортированный массив. В Java неизменяемые значения уровня "
                            + "класса вынесите в поля private static final.");
        }
    }

    private String operationName(int start, int i) {
        return source.substring(tokens.get(start).start(), tokens.get(i).end()) + "(...)";
    }

    /** Дорогая операция в позиции {@code i} (имя метода или класса): диапазон «стоимостного» аргумента. */
    private int[] expensive(int i) {
        if (!at(i + 1, "(")) return null;
        int open = i + 1;
        int end = close(open);
        var args = SourceTokens.arguments(tokens, open, end);
        String name = text(i);
        boolean isNew = at(i - 1, "new");
        boolean member = at(i - 1, ".");
        if (java()) {
            if (member && at(i - 2, "Pattern") && name.equals("compile")) return first(args, i - 2);
            if (member && Set.of("matches", "replaceAll", "replaceFirst").contains(name) && !args.isEmpty()) return first(args, i - 2);
            if (member && name.equals("split") && args.size() == 1 && args.get(0).size() == 1
                    && args.get(0).get(0).literal() && args.get(0).get(0).text().length() > 1) return first(args, i - 2);
            if (member && at(i - 2, "DateTimeFormatter") && name.equals("ofPattern")) return first(args, i - 2);
            if (isNew && (name.equals("SimpleDateFormat") || name.equals("DecimalFormat"))) return first(args, i - 1);
            if (isNew && (name.equals("ObjectMapper") || name.equals("Gson")) && args.isEmpty()) return new int[] {open + 1, open + 1, i - 1};
            if (member && (at(i - 2, "MessageDigest") || at(i - 2, "Cipher")) && name.equals("getInstance")) return first(args, i - 2);
            return null;
        }
        if (isNew && name.equals("RegExp")) return first(args, i - 1);
        if (member && at(i - 2, "JSON") && (name.equals("parse") || name.equals("stringify"))) return first(args, i - 2);
        if (!member && name.equals("structuredClone")) return first(args, i);
        if (member && (name.equals("sort") || name.equals("toSorted")) && identifier(i - 2) && !at(i - 3, ".")) {
            return new int[] {i - 2, i - 1, i - 2};
        }
        if (member && isIntl(i) && Set.of("NumberFormat", "DateTimeFormat", "Collator").contains(name)) {
            return new int[] {open + 1, end, i - 3};
        }
        return null;
    }

    private boolean isIntl(int i) {
        return at(i - 2, "Intl") && at(i - 3, "new");
    }

    private int[] first(List<List<Token>> args, int operationStart) {
        if (args.isEmpty() || args.get(0).isEmpty()) return null;
        var argument = args.get(0);
        return new int[] {tokens.indexOf(argument.get(0)), tokens.indexOf(argument.get(argument.size() - 1)) + 1, operationStart};
    }

    /** Переменные, которые меняются в цикле: присваивание, ++/--, push/pop/splice, запись элемента или свойства. */
    private Set<String> mutatedIn(Loop loop) {
        var names = new HashSet<String>();
        for (int k = loop.bodyStart(); k <= loop.bodyEnd() && k < tokens.size(); k++) {
            if (!identifier(k) || at(k - 1, ".")) continue;
            int next = k + 1;
            while (at(next, ".") && identifier(next + 1) || at(next, "[")) next = at(next, "[") ? close(next) + 1 : next + 2;
            boolean assignment = at(next, "=") && !at(next + 1, "=")
                    || (at(next, "+") || at(next, "-") || at(next, "*") || at(next, "/")) && at(next + 1, "=")
                    || at(next, "+") && at(next + 1, "+") || at(next, "-") && at(next + 1, "-");
            boolean mutator = at(k + 1, ".") && MUTATORS.contains(text(k + 2)) && at(k + 3, "(");
            if (assignment || mutator) names.add(text(k));
        }
        return names;
    }

    // PERF-006 --------------------------------------------------------------------------------------------

    private void stringConcatenation() {
        var strings = new ArrayList<int[]>(); // {позиция имени String-переменной}
        for (int i = 0; i + 2 < tokens.size(); i++) {
            if (at(i, "String") && !at(i - 1, ".") && identifier(i + 1)
                    && (at(i + 2, "=") || at(i + 2, ";") || at(i + 2, ","))) strings.add(new int[] {i + 1});
        }
        var groups = new HashMap<String, int[]>(); // «имя@цикл» → {первая, последняя позиция}
        var order = new ArrayList<String>();
        for (int i = 0; i + 2 < tokens.size(); i++) {
            if (!identifier(i) || at(i - 1, ".")) continue;
            boolean plusAssign = at(i + 1, "+") && at(i + 2, "=");
            boolean selfConcat = at(i + 1, "=") && !at(i + 2, "=") && at(i + 2, text(i)) && at(i + 3, "+");
            if (!plusAssign && !selfConcat) continue;
            String name = text(i);
            int declaration = -1;
            for (int[] candidate : strings) if (candidate[0] < i && text(candidate[0]).equals(name)) declaration = candidate[0];
            if (declaration < 0) continue;
            int declaredAt = declaration;
            var around = enclosing(i).stream().filter(loop -> !loop.contains(declaredAt)).toList();
            if (around.isEmpty() || around.stream().allMatch(loop -> loop.small(10))) continue;
            Loop outermost = around.stream().min(Comparator.comparingInt(Loop::bodyStart)).orElseThrow();
            String key = name + "@" + outermost.header();
            int[] range = groups.get(key);
            if (range == null) {
                groups.put(key, new int[] {i, statementEnd(i), outermost.header(), plusAssign ? 1 : 0});
                order.add(key);
            } else {
                range[1] = statementEnd(i);
            }
        }
        for (String key : order) {
            int[] range = groups.get(key);
            String name = key.substring(0, key.indexOf('@'));
            emit("PERF-006", Severity.LOW, range[0], Math.max(range[0], range[1] - 1), "Строка " + name + " накапливается через "
                    + (range[3] == 1 ? "+=" : name + " = " + name + " + ...") + " в цикле (строка " + lineAt(range[2])
                    + "). Каждая итерация создаёт новую строку и копирует всё накопленное: время растёт квадратично от длины результата.",
                    "Используйте StringBuilder; для объединения коллекции через разделитель – String.join или Collectors.joining.");
        }
    }

    // Общие помощники --------------------------------------------------------------------------------------

    /** Java: имя переменной, поля или параметра → простое имя типа ({@code UserRepository users} → users: UserRepository). */
    private Map<String, String> declaredTypes() {
        var result = new HashMap<String, String>();
        for (int i = 0; i + 1 < tokens.size(); i++) {
            if (!identifier(i) || tokens.get(i).string() || at(i - 1, ".") || !Character.isUpperCase(text(i).charAt(0))) continue;
            int k = i + 1;
            if (at(k, "<")) k = angleEnd(k) + 1;
            if (identifier(k) && (at(k + 1, "=") || at(k + 1, ";") || at(k + 1, ",") || at(k + 1, ")"))) result.put(text(k), text(i));
        }
        return result;
    }

    private int angleEnd(int open) {
        int angle = 0;
        for (int k = open; k < tokens.size(); k++) {
            if (at(k, "<")) angle++;
            if (at(k, ">") && --angle == 0) return k;
            if (at(k, ";") || at(k, "{")) return open;
        }
        return open;
    }

    private Set<String> identifiersIn(int from, int to) {
        var names = new HashSet<String>();
        for (int k = Math.max(0, from); k < to && k < tokens.size(); k++) {
            if (identifier(k) && !at(k - 1, ".")) names.add(text(k));
        }
        return names;
    }

    private int expressionEnd(int start) {
        int end = start;
        while (end < tokens.size() && !at(end, ";") && !at(end, "}") && !at(end, ")") && !at(end, ",")) {
            if (at(end, "(") || at(end, "[") || at(end, "{")) end = close(end);
            end++;
        }
        return end;
    }

    /** Целое число, записанное с позиции токена {@code k}: токенизатор делит «500» на отдельные цифры. */
    private int integerAt(int k) {
        if (k >= tokens.size() || tokens.get(k).string()) return -1;
        int offset = tokens.get(k).start();
        int end = offset;
        while (end < source.length() && Character.isDigit(source.charAt(end))) end++;
        if (end == offset || end - offset > 6 || end < source.length() && Character.isLetter(source.charAt(end))) return -1;
        return Integer.parseInt(source.substring(offset, end));
    }

    private boolean java() { return platform == Platform.java; }
    private boolean at(int i, String text) { return i >= 0 && i < tokens.size() && tokens.get(i).is(text); }
    private String text(int i) { return i >= 0 && i < tokens.size() ? tokens.get(i).text() : ""; }
    private int close(int open) { return SourceTokens.close(tokens, open); }

    private boolean identifier(int i) {
        if (i < 0 || i >= tokens.size()) return false;
        Token token = tokens.get(i);
        return !token.string() && IDENTIFIER.matcher(token.text()).matches();
    }

    private int openOf(int closing, String open, String close) {
        int count = 0;
        for (int k = closing; k >= 0; k--) {
            if (at(k, close)) count++;
            if (at(k, open) && --count == 0) return k;
        }
        return -1;
    }

    /** Строка токена с индексом {@code index}. */
    private int lineAt(int index) {
        return line(tokens.get(index).start());
    }

    private int line(int offset) {
        int index = Arrays.binarySearch(lineStarts, offset);
        return index >= 0 ? index + 1 : -index - 1;
    }

    private void emit(String rule, Severity severity, int start, int end, String message, String recommendation) {
        start = Math.max(0, start);
        end = Math.min(tokens.size() - 1, Math.max(start, end));
        int first = line(tokens.get(start).start());
        int last = line(Math.max(tokens.get(end).start(), tokens.get(end).end() - 1));
        if (!emitted.add(rule + ":" + first)) return;
        int begin = lineStarts[first - 1];
        int finish = first < lineStarts.length ? lineStarts[first] - 1 : source.length();
        String snippet = source.substring(begin, finish).stripTrailing();
        if (snippet.length() > 200) snippet = snippet.substring(0, 199) + "…";
        var ignore = Pattern.compile("reviewer-ignore:\\s*" + rule + "\\s+[^\\s*/].*");
        boolean suppressed = scanned.comments.stream().anyMatch(comment -> {
            int commentLine = line(comment.start());
            return (commentLine == first || commentLine == first - 1) && ignore.matcher(comment.text()).find();
        });
        findings.add(new SecurityFinding(rule, "Performance", severity, 1.0, null, file, first, last,
                snippet, message, recommendation, null, suppressed));
    }
}
