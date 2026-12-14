package ru.ssau.autoreview.analysis;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import ru.ssau.autoreview.analysis.SourceTokens.Comment;
import ru.ssau.autoreview.analysis.SourceTokens.Token;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.entity.enums.Severity;

/**
 * Лексические проверки надёжности одного файла: REL-001, REL-003, REL-004, REL-005, REL-006, REL-007.
 * Код не исполняется, внешние сервисы не вызываются, информации о типах нет. Поэтому правила, которым по
 * спецификации нужны типы (REL-005, REL-006 для TypeScript), реализованы приближённо и срабатывают только на
 * однозначных шаблонах. Формат замечаний тот же, что у {@link SecurityAnalyzer}, категория {@code Reliability}.
 */
public final class ReliabilityAnalyzer {
    public static final Set<String> SUPPORTED_RULES =
            Set.of("REL-001", "REL-003", "REL-004", "REL-005", "REL-006", "REL-007");
    private static final Map<String, Set<Platform>> PLATFORMS = Map.of(
            "REL-001", Set.of(Platform.values()),
            "REL-003", Set.of(Platform.java, Platform.ts_backend),
            "REL-004", Set.of(Platform.react, Platform.angular),
            "REL-005", Set.of(Platform.ts_backend, Platform.react, Platform.angular),
            "REL-006", Set.of(Platform.values()),
            "REL-007", Set.of(Platform.java));
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");
    private static final Set<String> BROAD_EXCEPTIONS = Set.of("Exception", "Throwable", "RuntimeException", "Error");
    private static final Set<String> LOGGERS = Set.of("log", "logger", "LOG", "LOGGER", "Log", "Logger", "console");
    private static final Pattern ERROR_HANDLER = Pattern.compile("(?i).*(error|fail|reject|report|notify|alert|toast).*");
    private static final Set<String> CLOSEABLE = Set.of("Connection", "Statement", "PreparedStatement",
            "CallableStatement", "ResultSet", "InputStream", "OutputStream", "FileInputStream", "FileOutputStream",
            "BufferedInputStream", "BufferedOutputStream", "ObjectInputStream", "ObjectOutputStream",
            "DataInputStream", "DataOutputStream", "Reader", "Writer", "FileReader", "FileWriter",
            "BufferedReader", "BufferedWriter", "InputStreamReader", "OutputStreamWriter", "PrintWriter",
            "Scanner", "Socket", "ServerSocket", "ZipFile", "RandomAccessFile", "FileChannel");
    private static final Set<String> FACTORIES = Set.of("getConnection", "prepareStatement", "createStatement",
            "prepareCall", "executeQuery", "openStream", "openConnection", "newInputStream", "newOutputStream",
            "newBufferedReader", "newBufferedWriter", "getInputStream", "getOutputStream", "accept");
    private static final Set<String> MAYBE_EMPTY_CALLS = Set.of("find", "findLast", "querySelector",
            "getElementById", "getItem", "closest");
    private static final Set<String> ENTRY_POINTS = Set.of("createRoot", "hydrateRoot", "render", "hydrate");
    private static final Set<String> ANGULAR_SOURCES = Set.of("interval", "timer", "fromEvent");
    private static final Set<String> ANGULAR_LIMITS = Set.of("takeUntil", "takeUntilDestroyed", "take", "first");
    private static final Set<String> SUBJECTS = Set.of("Subject", "BehaviorSubject", "ReplaySubject");
    private static final Set<String> PROMISE_COMBINATORS = Set.of("all", "allSettled", "race", "any");

    private final String file;
    private final String source;
    private final Platform platform;
    private final Set<String> enabled;
    private final SourceTokens scanned;
    private final List<Token> tokens;
    private final int[] lineStarts;
    private final int[] depth;
    private final List<int[]> finallyBlocks = new ArrayList<>();
    private final List<SecurityFinding> findings = new ArrayList<>();
    private final Set<String> emitted = new HashSet<>();

    public ReliabilityAnalyzer(String file, String source, Platform platform, Set<String> enabledRules) {
        if (file == null || file.isBlank()) throw new IllegalArgumentException("Путь файла обязателен");
        this.file = file;
        this.source = Objects.requireNonNull(source, "Исходный код обязателен");
        this.platform = Objects.requireNonNull(platform, "Платформа обязательна");
        Objects.requireNonNull(enabledRules, "Список правил обязателен");
        if (!SUPPORTED_RULES.containsAll(enabledRules)) {
            throw new IllegalArgumentException("Передано неподдерживаемое правило надёжности");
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
        depth = new int[tokens.size() + 1];
        int level = 0;
        for (int i = 0; i < tokens.size(); i++) {
            if (tokens.get(i).is("}")) level = Math.max(0, level - 1);
            depth[i] = level;
            if (tokens.get(i).is("{")) level++;
        }
        for (int i = 0; i + 1 < tokens.size(); i++) {
            if (at(i, "finally") && at(i + 1, "{")) finallyBlocks.add(new int[] {i + 1, close(i + 1)});
        }
    }

    public List<SecurityFinding> analyze() {
        String path = file.replace('\\', '/');
        if (Pattern.compile("(^|/)(node_modules|dist|build|target|\\.git)(/|$)").matcher(path).find()
                || path.endsWith(".min.js") || path.endsWith(".d.ts") || enabled.isEmpty()) return List.of();
        Set<String> asyncNames = enabled.contains("REL-005") ? asyncNames() : Set.of();
        Set<String> optionals = enabled.contains("REL-006") && java() ? declared(Set.of("Optional", "OptionalInt",
                "OptionalLong", "OptionalDouble")) : Set.of();
        Set<String> strings = enabled.contains("REL-007") ? declared(Set.of("String")) : Set.of();
        boolean component = platform == Platform.angular && angularComponent();
        Set<String> angularSources = component && enabled.contains("REL-004") ? angularSourceFields() : Set.of();
        int[] destroy = component ? methodBody("ngOnDestroy") : null;
        Set<String> stringMethods = enabled.contains("REL-007") ? stringMethods() : Set.of();
        for (int i = 0; i < tokens.size(); i++) {
            if (enabled.contains("REL-001")) {
                if (at(i, "catch") && !at(i - 1, ".")) catchBlock(i);
                if (!java() && at(i, "catch") && at(i - 1, ".") && at(i + 1, "(")) promiseCatch(i);
            }
            if (enabled.contains("REL-003")) {
                if (java()) javaResource(i);
                else nodeResource(i);
            }
            if (enabled.contains("REL-004")) {
                if (platform == Platform.react && (at(i, "useEffect") || at(i, "useLayoutEffect")) && at(i + 1, "(")) effect(i);
                if (component && at(i, "subscribe") && at(i - 1, ".") && at(i + 1, "(")) angularSubscription(i, angularSources, destroy);
            }
            if (enabled.contains("REL-005")) floatingPromise(i, asyncNames);
            if (enabled.contains("REL-006")) {
                if (java()) optionalGet(i, optionals);
                else nonNullAssertion(i);
            }
            if (enabled.contains("REL-007")) stringComparison(i, strings, stringMethods);
        }
        findings.sort(Comparator.comparingInt(SecurityFinding::lineStart).thenComparing(SecurityFinding::ruleId));
        return List.copyOf(findings);
    }

    // REL-001 ---------------------------------------------------------------------------------------------

    private void catchBlock(int i) {
        int j = i + 1;
        String variable = null;
        var types = new ArrayList<String>();
        if (at(j, "(")) {
            int end = close(j);
            if (end >= tokens.size()) return;
            var names = new ArrayList<String>();
            for (Token token : tokens.subList(j + 1, end)) {
                if (identifier(token) && !token.is("final")) names.add(token.text());
            }
            if (!names.isEmpty()) {
                if (java()) {
                    variable = names.getLast();
                    types.addAll(names.subList(0, names.size() - 1));
                } else {
                    variable = names.getFirst();
                }
            }
            j = end + 1;
        }
        if (!at(j, "{")) return;
        int end = close(j);
        if (end >= tokens.size()) return;
        var body = tokens.subList(j + 1, end);
        var comments = commentsBetween(tokens.get(j).start(), tokens.get(end).start());
        if (comments.stream().anyMatch(c -> Pattern.compile("^(//|/\\*+)\\s*ignore:\\s*\\S").matcher(c.text()).find())) return;
        for (int k = j + 1; k < end; k++) {
            if (at(k, "interrupt") && at(k - 1, ".")) return; // Thread.currentThread().interrupt()
        }
        boolean narrow = java() && !types.isEmpty() && types.stream().noneMatch(BROAD_EXCEPTIONS::contains);
        if (!body.isEmpty() && handled(j + 1, end, variable, narrow)) return;
        Severity severity = narrow && !comments.isEmpty() ? Severity.LOW : Severity.MEDIUM;
        emit("REL-001", severity, i, end, body.isEmpty()
                        ? "Пустой блок catch: ошибка скрывается от вызывающего кода."
                        : "Исключение перехватывается, но не логируется, не пробрасывается и не обрабатывается.",
                "Логировать ошибку с контекстом и пробросить её либо преобразовать в осмысленный результат. "
                        + "Если игнорирование намеренное, оставить комментарий ignore: с причиной.");
    }

    private boolean handled(int from, int to, String variable, boolean narrow) {
        for (int k = from; k < to; k++) {
            Token token = tokens.get(k);
            if (token.string()) continue;
            if (variable != null && token.is(variable) && !at(k - 1, ".")) return true;
            if (token.is("throw")) return true;
            if (narrow && token.is("return")) return true; // значение по умолчанию для ожидаемого узкого исключения
            if (LOGGERS.contains(token.text()) && at(k + 1, ".")) {
                if (!token.is("console") || at(k + 2, "error") || at(k + 2, "warn")) return true;
            }
            if ((token.is("status") || token.is("sendStatus")) && at(k + 1, "(") && k + 2 < to
                    && tokens.get(k + 2).text().equals("5")) return true;
            if (at(k + 1, "(") && identifier(token) && (token.is("next") || ERROR_HANDLER.matcher(token.text()).matches())) {
                return true;
            }
        }
        return false;
    }

    private void promiseCatch(int i) {
        int end = close(i + 1);
        if (end >= tokens.size()) return;
        var args = SourceTokens.arguments(tokens, i + 1, end);
        if (args.size() != 1) return;
        var arg = args.getFirst();
        int n = arg.size();
        boolean emptyArrow = n >= 4 && arg.get(n - 1).is("}") && arg.get(n - 2).is("{")
                && arg.get(n - 3).is(">") && arg.get(n - 4).is("=");
        boolean emptyFunction = n >= 5 && arg.getFirst().is("function") && arg.get(n - 1).is("}") && arg.get(n - 2).is("{");
        boolean noop = (n == 1 && arg.getFirst().is("noop")) || (n == 3 && arg.get(1).is(".") && arg.get(2).is("noop"));
        if (!emptyArrow && !emptyFunction && !noop) return;
        if (!commentsBetween(tokens.get(i).start(), tokens.get(end).end()).stream()
                .filter(c -> Pattern.compile("^(//|/\\*+)\\s*ignore:\\s*\\S").matcher(c.text()).find()).toList().isEmpty()) return;
        emit("REL-001", Severity.MEDIUM, i - 1, end, "Ошибка промиса подавляется пустым обработчиком .catch.",
                "Логировать ошибку и сообщить пользователю либо пробросить её дальше.");
    }

    // REL-003 ---------------------------------------------------------------------------------------------

    private void javaResource(int i) {
        boolean inferred = at(i, "var"); // var conn = dataSource.getConnection();
        if ((!inferred && !CLOSEABLE.contains(text(i))) || tokens.get(i).string() || i + 3 >= tokens.size()
                || !identifier(tokens.get(i + 1)) || !at(i + 2, "=") || at(i + 3, "=")) return;
        if (insideTryHeader(i)) return;
        int end = expressionEnd(i + 3);
        String type = inferred ? null : text(i);
        boolean created = false;
        for (int k = i + 3; k < end; k++) {
            boolean constructed = at(k, "new") && (!inferred || CLOSEABLE.contains(text(k + 1)));
            if (constructed || (FACTORIES.contains(text(k)) && at(k + 1, "("))) {
                created = true;
                if (type == null && constructed) type = text(k + 1);
            }
        }
        if (!created) return;
        String variable = text(i + 1);
        if (released(variable, end, "close")) return;
        emit("REL-003", Severity.MEDIUM, i, i + 1,
                "Ресурс " + (type != null ? type : variable) + " создаётся вне try-with-resources и не закрывается в finally.",
                "Использовать try-with-resources.");
    }

    private void nodeResource(int i) {
        if (platform != Platform.ts_backend) return;
        boolean pool = at(i, "connect") && at(i - 1, ".") && i >= 2 && text(i - 2).toLowerCase().contains("pool")
                && at(i + 1, "(") && at(i + 2, ")");
        boolean file = at(i, "open") && at(i - 1, ".") && i >= 2
                && Set.of("promises", "fsp", "fsPromises").contains(text(i - 2)) && at(i + 1, "(");
        if (!pool && !file) return;
        int k = i - 2; // начало цепочки receiver: pool, this.pool, fs.promises
        while (at(k - 1, ".") && k >= 2 && identifier(tokens.get(k - 2))) k -= 2;
        k--;
        if (at(k, "await")) k--;
        if (!at(k, "=") || k < 1 || !identifier(tokens.get(k - 1))) return;
        String variable = text(k - 1);
        int end = expressionEnd(i);
        if (released(variable, end, pool ? "release" : "close")) return;
        emit("REL-003", Severity.MEDIUM, k - 1, end - 1,
                pool ? "Клиент пула соединений не освобождается в finally." : "Файл не закрывается в finally.",
                "Освобождать ресурс в finally: client.release() или filehandle.close().");
    }

    /** Освобождение в finally, возврат, сохранение в поле или передача в другой вызов (смена владельца). */
    private boolean released(String variable, int from, String method) {
        int limit = blockEnd(from);
        for (int k = from; k < limit; k++) {
            if (!at(k, variable)) continue;
            if (at(k + 1, ".") && at(k + 2, method) && at(k + 3, "(") && inFinally(k)) return true;
            // return input передаёт поток вызывающему коду, return input.read() возвращает только результат чтения.
            if (at(k - 1, "return") && expressionEnd(k) == k + 1) return true;
            boolean whole = at(k + 1, ";") || at(k + 1, ")") || at(k + 1, ",");
            if (whole && at(k - 1, "=") && !at(k - 2, "=") && !at(k - 2, "!")) return true;
            if (whole && (at(k - 1, "(") || at(k - 1, ","))) return true;
        }
        return false;
    }

    private boolean insideTryHeader(int i) {
        int parens = 0;
        for (int k = i - 1; k >= 0; k--) {
            if (at(k, ")")) parens++;
            else if (at(k, "(")) {
                if (parens == 0) return at(k - 1, "try");
                parens--;
            } else if (parens == 0 && (at(k, "{") || at(k, "}"))) return false;
        }
        return false;
    }

    private boolean inFinally(int k) {
        return finallyBlocks.stream().anyMatch(block -> k > block[0] && k < block[1]);
    }

    // REL-004 ---------------------------------------------------------------------------------------------

    private void effect(int i) {
        int end = close(i + 1);
        if (end >= tokens.size()) return;
        var args = SourceTokens.arguments(tokens, i + 1, end);
        if (args.isEmpty()) return;
        var callback = args.getFirst();
        int open = -1;
        int offset = tokens.indexOf(callback.getFirst());
        for (int k = 0; k + 1 < callback.size(); k++) {
            if ((callback.get(k).is(">") && k > 0 && callback.get(k - 1).is("=") && callback.get(k + 1).is("{"))
                    || (callback.getFirst().is("function") && callback.get(k + 1).is("{") && callback.get(k).is(")"))) {
                open = offset + k + 1;
                break;
            }
        }
        if (open < 0) return; // стрелка без тела: возвращает результат выражения
        int bodyEnd = close(open);
        List<Token> cleanup = null;
        int nested = 0;
        for (int k = open + 1; k < bodyEnd; k++) {
            if (at(k, "{")) nested++;
            if (at(k, "}")) nested--;
            if (nested == 0 && at(k, "return")) {
                int stop = expressionEnd(k + 1);
                var returned = tokens.subList(k + 1, Math.max(k + 1, stop));
                boolean function = returned.stream().anyMatch(t -> t.is("function"))
                        || (returned.size() >= 2 && containsArrow(returned));
                if (!function) return; // возвращается переменная или вызов: очистку проверить нельзя
                cleanup = returned;
            }
        }
        for (int k = open + 1; k < bodyEnd; k++) {
            String pair = null;
            String what = null;
            if (at(k, "setInterval") && at(k + 1, "(")) { pair = "clearInterval"; what = "Таймер setInterval"; }
            else if (at(k, "addEventListener") && at(k + 1, "(")) { pair = "removeEventListener"; what = "Слушатель события"; }
            else if (at(k, "new") && (at(k + 1, "WebSocket") || at(k + 1, "EventSource"))) { pair = "close"; what = text(k + 1); }
            else if (at(k, "subscribe") && at(k - 1, ".") && at(k + 1, "(")) { pair = "unsubscribe"; what = "Подписка"; }
            else if (at(k, "observe") && at(k - 1, ".") && at(k + 1, "(")) { pair = "disconnect"; what = "Наблюдатель"; }
            if (pair == null) continue;
            String handle = pair.equals("clearInterval") ? intervalHandle(k) : null;
            if (cleanup != null && containsPair(cleanup, pair, handle)) continue;
            emit("REL-004", Severity.MEDIUM, k, k, what + " в эффекте не отменяется при размонтировании компонента.",
                    "Вернуть из эффекта функцию очистки с " + pair + ".");
        }
    }

    private static boolean containsArrow(List<Token> list) {
        for (int k = 1; k < list.size(); k++) if (list.get(k).is(">") && list.get(k - 1).is("=")) return true;
        return false;
    }

    private String intervalHandle(int call) {
        int start = at(call - 1, ".") ? call - 2 : call;
        int target = start - 2;
        if (!at(start - 1, "=") || target < 0 || !identifier(tokens.get(target))
                || at(target - 1, ".") || at(target - 1, ":")) return null;
        return text(target);
    }

    private static boolean containsPair(List<Token> cleanup, String pair, String handle) {
        for (int i = 0; i < cleanup.size(); i++) {
            Token token = cleanup.get(i);
            if (token.is(pair) && (handle == null || i + 3 < cleanup.size()
                    && cleanup.get(i + 1).is("(") && cleanup.get(i + 2).is(handle) && cleanup.get(i + 3).is(")"))) {
                return true;
            }
            if (pair.equals("disconnect") && token.is("unobserve")) return true;
        }
        return false;
    }

    private boolean angularComponent() {
        for (int i = 0; i + 1 < tokens.size(); i++) {
            if (at(i, "@") && (at(i + 1, "Component") || at(i + 1, "Directive"))) return true;
        }
        return false;
    }

    private void angularSubscription(int i, Set<String> sourceFields, int[] destroy) {
        int start = statementStart(i);
        boolean source = false;
        boolean limited = false;
        for (int k = start; k < i; k++) {
            if (longLived(k)) source = true;
            // Поле, которому в классе присвоен долгоживущий поток: this.tick$ = interval(1000) ... this.tick$.subscribe(...)
            if (sourceFields.contains(text(k)) && !at(k + 1, "=") && (at(k - 1, ".") ? at(k - 2, "this") : true)) source = true;
            if (ANGULAR_LIMITS.contains(text(k)) && at(k + 1, "(")) limited = true;
        }
        if (!source || limited) return;
        // Подписка сохранена и отменяется в ngOnDestroy: x = ...subscribe(...) и x.unsubscribe(), или subs.add(...).
        String saved = null;
        for (int k = start; k < i; k++) {
            if (at(k, "=") && !at(k + 1, "=") && !at(k - 1, "=") && !at(k - 1, "!") && k > start) { saved = text(k - 1); break; }
            if (at(k, "add") && at(k - 1, ".") && at(k + 1, "(")) { saved = k >= 2 ? text(k - 2) : "*"; break; }
        }
        if (saved != null && destroy != null) {
            for (int k = destroy[0]; k < destroy[1]; k++) {
                if (at(k, "unsubscribe") && at(k - 1, ".") && (saved.equals("*") || at(k - 2, saved))) return;
            }
        }
        emit("REL-004", Severity.MEDIUM, start, i, "Подписка на долгоживущий поток не отменяется при уничтожении компонента.",
                "Использовать takeUntilDestroyed(this.destroyRef), async-пайп или отписку в ngOnDestroy.");
    }

    /** Токен начинает долгоживущий поток: interval(), timer(), fromEvent(), valueChanges, router.events, store.select, new Subject. */
    private boolean longLived(int k) {
        if (ANGULAR_SOURCES.contains(text(k)) && at(k + 1, "(")) return true;
        if (at(k, "valueChanges") || (at(k, "events") && at(k - 1, ".") && text(k - 2).toLowerCase().contains("router"))) return true;
        if (at(k, "select") && at(k - 1, ".") && text(k - 2).toLowerCase().contains("store")) return true;
        return at(k, "new") && SUBJECTS.contains(text(k + 1));
    }

    /** Поля и переменные, которым присвоен долгоживущий поток. */
    private Set<String> angularSourceFields() {
        var names = new HashSet<String>();
        for (int i = 1; i + 1 < tokens.size(); i++) {
            if (!at(i, "=") || at(i + 1, "=") || at(i - 1, "=") || at(i - 1, "!") || !identifier(tokens.get(i - 1))) continue;
            int end = expressionEnd(i + 1);
            for (int k = i + 1; k < end; k++) {
                if (longLived(k)) { names.add(text(i - 1)); break; }
            }
        }
        // Поле с типом без инициализатора не считается: его значение неизвестно.
        return names;
    }

    /** Границы тела метода класса с данным именем или null. */
    private int[] methodBody(String name) {
        for (int i = 0; i + 1 < tokens.size(); i++) {
            if (!at(i, name) || !at(i + 1, "(") || at(i - 1, ".")) continue;
            int k = close(i + 1) + 1;
            if (at(k, ":")) while (k < tokens.size() && !at(k, "{") && !at(k, ";")) k++; // : void
            if (at(k, "{")) return new int[] {k, close(k)};
        }
        return null;
    }

    // REL-005 ---------------------------------------------------------------------------------------------

    private Set<String> asyncNames() {
        var names = new HashSet<String>();
        if (!java()) names.add("fetch");
        for (int i = 0; i + 2 < tokens.size(); i++) {
            if (!at(i, "async")) continue;
            if (at(i + 1, "function") && identifier(tokens.get(i + 2)) && at(i + 3, "(")) names.add(text(i + 2));
            else if (identifier(tokens.get(i + 1)) && !at(i + 1, "function") && at(i + 2, "(")) names.add(text(i + 1));
            else if (at(i - 1, "=") && i >= 2 && identifier(tokens.get(i - 2))) names.add(text(i - 2));
        }
        return names;
    }

    private void floatingPromise(int i, Set<String> asyncNames) {
        if (at(i, "forEach") && at(i - 1, ".") && at(i + 1, "(") && at(i + 2, "async")) {
            emit("REL-005", Severity.MEDIUM, i, i + 2, "forEach не ожидает асинхронные колбэки: ошибки и порядок теряются.",
                    "Использовать await Promise.all(items.map(...)) или цикл for...of с await.");
            return;
        }
        boolean combinator = at(i, "Promise") && at(i + 1, ".") && PROMISE_COMBINATORS.contains(text(i + 2)) && at(i + 3, "(");
        if (!combinator && (!asyncNames.contains(text(i)) || !at(i + 1, "(") || tokens.get(i).string())) return;
        int start = statementStart(i);
        boolean bare = start == i || (start == i - 2 && at(start, "this") && at(start + 1, "."));
        if (!bare) return;
        int end = close(combinator ? i + 3 : i + 1);
        if (end >= tokens.size()) return;
        // Цепочка .then(...)/.finally(...) без обработчика ошибки промис не спасает; .catch или .then(ok, fail) спасает.
        boolean chained = false;
        while (at(end + 1, ".") && at(end + 3, "(")) {
            String method = text(end + 2);
            int callEnd = close(end + 3);
            if (callEnd >= tokens.size()) return;
            if (method.equals("catch")) return;
            if (method.equals("then") && SourceTokens.arguments(tokens, end + 3, callEnd).size() >= 2) return;
            if (!method.equals("then") && !method.equals("finally")) return; // не цепочка промиса
            chained = true;
            end = callEnd;
        }
        int next = end + 1;
        boolean statementEnd = next >= tokens.size() || at(next, ";") || at(next, "}")
                || (line(tokens.get(next).start()) > line(tokens.get(end).start()) && !at(next, ".")
                    && !at(next, "{") && !at(next, "?"));
        if (!statementEnd) return;
        String what = combinator ? "Promise." + text(i + 2) : text(i);
        emit("REL-005", Severity.MEDIUM, start, end, chained
                        ? "Цепочка " + what + "().then(...) не обрабатывает ошибку и не ожидается: отказ промиса останется необработанным."
                        : "Промис из " + what + "() не ожидается: ошибка останется необработанной.",
                "Добавить await, вернуть промис или явно обработать ошибку через .catch; для явного «запустить и забыть» — void.");
    }

    // REL-006 ---------------------------------------------------------------------------------------------

    private void optionalGet(int i, Set<String> optionals) {
        if (!(at(i, "get") || at(i, "getAsInt") || at(i, "getAsLong") || at(i, "getAsDouble"))
                || !at(i - 1, ".") || !at(i + 1, "(") || !at(i + 2, ")") || i < 2) return;
        boolean risky;
        if (at(i - 2, ")")) {
            int open = openOf(i - 2);
            String method = open > 0 ? text(open - 1) : "";
            risky = method.startsWith("find") || Set.of("max", "min", "average", "reduce", "ofNullable").contains(method);
        } else {
            String variable = text(i - 2);
            risky = optionals.contains(variable) && !at(i - 3, ".") && !guardedOptionalGet(variable, i);
        }
        if (risky) emit("REL-006", Severity.MEDIUM, i - 2, i + 2, "Optional.get() без проверки наличия значения.",
                "Использовать orElseThrow с осмысленным исключением, orElse или ifPresent.");
    }

    private boolean guardedOptionalGet(String variable, int i) {
        for (int k = i - 1; k >= 1 && depth[k] >= 2; k--) {
            if (!at(k, "if") || !at(k + 1, "(")) continue;
            boolean negated = at(k + 2, "!");
            int check = k + (negated ? 3 : 2);
            boolean present = at(check + 2, "isPresent");
            if (!at(check, variable) || !at(check + 1, ".") || (!present && !at(check + 2, "isEmpty"))
                    || !at(check + 3, "(") || !at(check + 4, ")") || !at(check + 5, ")")) continue;

            int body = check + 6;
            if (body >= i) continue;
            boolean braced = at(body, "{");
            if (present != negated) {
                int end = braced ? close(body) : body;
                if (!braced) {
                    while (end < i && !at(end, ";") && !at(end, "{") && !at(end, "}")) end++;
                    if (end == i) return true;
                } else if (i < end) return true;
            } else if ((at(k - 1, "{") || at(k - 1, ";") || at(k - 1, "}")) && i < blockEnd(k)) {
                int first = braced ? body + 1 : body;
                if (!at(first, "return") && !at(first, "throw")) continue;
                int semi = expressionEnd(first + 1);
                int end = braced ? close(body) : semi;
                if (at(semi, ";") && (!braced || semi + 1 == end) && end < i && !at(end + 1, "else")) return true;
            }
        }
        return false;
    }

    private void nonNullAssertion(int i) {
        if (!at(i, "!") || !at(i - 1, ")") || tokens.get(i).start() != tokens.get(i - 1).end() || at(i + 1, "=")) return;
        int open = openOf(i - 1);
        if (open < 1) return;
        String method = text(open - 1);
        boolean get = method.equals("get") && at(open - 2, ".") && !at(open + 1, ")");
        if (!get && !MAYBE_EMPTY_CALLS.contains(method)) return;
        if (at(i + 1, ")")) {
            int outer = openOf(i + 1);
            if (outer > 0 && ENTRY_POINTS.contains(text(outer - 1))) return; // createRoot(document.getElementById("root")!)
        }
        emit("REL-006", Severity.MEDIUM, open - 1, i, "Оператор ! отключает проверку на отсутствие значения из " + method + "().",
                "Проверить значение явно и вернуть осмысленную ошибку (например, ответ 4xx) вместо !.");
    }

    // REL-007 ---------------------------------------------------------------------------------------------

    private void stringComparison(int i, Set<String> strings, Set<String> stringMethods) {
        if (i < 1 || i + 2 >= tokens.size() || !at(i + 1, "=") || tokens.get(i + 1).start() != tokens.get(i).end()) return;
        boolean equals = at(i, "=") && !Set.of("=", "!", "<", ">", "+", "-", "*", "/", "%", "&", "|", "^").contains(text(i - 1));
        boolean notEquals = at(i, "!");
        if ((!equals && !notEquals) || at(i + 2, "=")) return;
        Token left = tokens.get(i - 1);
        Token right = tokens.get(i + 2);
        if (left.is("null") || right.is("null")) return;
        boolean leftString = stringOperand(i - 1, strings, true) || leftStringCall(i - 1, stringMethods);
        boolean rightString = stringOperand(i + 2, strings, false) || rightStringCall(i + 2, stringMethods);
        if (!leftString && !rightString) return;
        emit("REL-007", Severity.MEDIUM, i - 1, i + 2, "Строки сравниваются оператором " + (equals ? "==" : "!=")
                        + ": сравниваются ссылки, а не содержимое.",
                "Использовать .equals(): \"ADMIN\".equals(role) или Objects.equals(a, b).");
    }

    private boolean stringOperand(int k, Set<String> strings, boolean left) {
        Token token = tokens.get(k);
        if (token.string()) return source.charAt(token.start()) == '"'; // 'a' — char
        if (!identifier(token) || !strings.contains(token.text())) return false;
        if (at(k - 1, ".") && !(at(k - 2, "this"))) return false;
        return left || !at(k + 1, ".") && !at(k + 1, "(") && !at(k + 1, "[");
    }

    /** Левый операнд — вызов метода этого файла, объявленного с типом String: getRole() == ... */
    private boolean leftStringCall(int k, Set<String> stringMethods) {
        if (!at(k, ")")) return false;
        int open = openOf(k);
        if (open < 1 || !stringMethods.contains(text(open - 1))) return false;
        return !at(open - 2, ".") || (at(open - 3, "this") && !at(open - 4, "."));
    }

    /** Правый операнд — вызов метода этого файла с типом String, результат которого сравнивается целиком. */
    private boolean rightStringCall(int k, Set<String> stringMethods) {
        if (at(k, "this") && at(k + 1, ".")) k += 2;
        if (!stringMethods.contains(text(k)) || !at(k + 1, "(")) return false;
        int end = close(k + 1);
        return end < tokens.size() && !at(end + 1, ".") && !at(end + 1, "[");
    }

    /** Методы, объявленные в файле с возвращаемым типом String. */
    private Set<String> stringMethods() {
        var names = new HashSet<String>();
        for (int i = 1; i + 2 < tokens.size(); i++) {
            if (!at(i, "String") || tokens.get(i).string() || at(i - 1, "new") || at(i - 1, ".")
                    || !identifier(tokens.get(i + 1)) || !at(i + 2, "(")) continue;
            int end = close(i + 2);
            if (at(end + 1, "{") || at(end + 1, "throws") || at(end + 1, ";")) names.add(text(i + 1));
        }
        return names;
    }

    // Общие помощники --------------------------------------------------------------------------------------

    /** Имена переменных, параметров и полей, объявленных с одним из типов в этом файле. */
    private Set<String> declared(Set<String> types) {
        var names = new HashSet<String>();
        for (int i = 0; i + 1 < tokens.size(); i++) {
            if (!types.contains(text(i)) || tokens.get(i).string()) continue;
            int k = i + 1;
            if (at(k, "<")) {
                int angle = 0;
                for (; k < tokens.size(); k++) {
                    if (at(k, "<")) angle++;
                    if (at(k, ">") && --angle == 0) { k++; break; }
                }
            }
            if (k + 1 < tokens.size() && identifier(tokens.get(k))
                    && (at(k + 1, "=") || at(k + 1, ";") || at(k + 1, ",") || at(k + 1, ")"))) names.add(text(k));
        }
        return names;
    }

    private boolean java() { return platform == Platform.java; }
    private boolean at(int i, String text) { return i >= 0 && i < tokens.size() && tokens.get(i).is(text); }
    private String text(int i) { return i >= 0 && i < tokens.size() ? tokens.get(i).text() : ""; }
    private int close(int open) { return SourceTokens.close(tokens, open); }
    private static boolean identifier(Token token) { return !token.string() && IDENTIFIER.matcher(token.text()).matches(); }

    private int openOf(int closing) {
        int count = 0;
        for (int k = closing; k >= 0; k--) {
            if (at(k, ")")) count++;
            if (at(k, "(") && --count == 0) return k;
        }
        return -1;
    }

    private int statementStart(int i) {
        int k = i;
        while (k > 0 && !at(k - 1, ";") && !at(k - 1, "{") && !at(k - 1, "}")) k--;
        return k;
    }

    private int expressionEnd(int start) {
        int end = start;
        while (end < tokens.size() && !at(end, ";") && !at(end, "}")) {
            if (at(end, "(") || at(end, "[") || at(end, "{")) {
                int close = close(end);
                if (close == tokens.size()) break;
                end = close;
            }
            end++;
            if (end < tokens.size() && !java() && line(tokens.get(end).start()) > line(tokens.get(end - 1).start())
                    && identifier(tokens.get(end)) && !at(end - 1, ".") && !at(end - 1, "=") && !at(end - 1, ",")
                    && !at(end - 1, "(") && !at(end - 1, ">") && !at(end, "from")) break; // конец строки без ;
        }
        return end;
    }

    private int blockEnd(int from) {
        int level = 0;
        for (int k = from; k < tokens.size(); k++) {
            if (at(k, "{")) level++;
            if (at(k, "}") && --level < 0) return k;
        }
        return tokens.size();
    }

    private List<Comment> commentsBetween(int from, int to) {
        return scanned.comments.stream().filter(c -> c.start() > from && c.start() < to).toList();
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
        boolean suppressed = scanned.comments.stream().anyMatch(comment -> {
            int commentLine = line(comment.start());
            return (commentLine == first || commentLine == first - 1)
                    && Pattern.compile("reviewer-ignore:\\s*" + rule + "\\s+[^\\s*/].*").matcher(comment.text()).find();
        });
        findings.add(new SecurityFinding(rule, "Reliability", severity, 1.0, null, file, first, last,
                snippet, message, recommendation, null, suppressed));
    }
}
