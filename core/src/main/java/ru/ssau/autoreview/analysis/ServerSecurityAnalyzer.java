package ru.ssau.autoreview.analysis;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import ru.ssau.autoreview.analysis.SourceTokens.Token;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.entity.enums.Severity;

/**
 * Серверные правила безопасности SEC-002, SEC-006, SEC-007, SEC-008, SEC-010 для Java и TS-бэкенда по странице
 * требований «Требования к правилам безопасности SEC-002-006-007-008-010» (#36). Анализ лексический: источник
 * значения отслеживается только внутри метода, код не исполняется. Вызывается из {@link SecurityAnalyzer}.
 */
final class ServerSecurityAnalyzer {
    static final Set<String> RULES = Set.of("SEC-002", "SEC-006", "SEC-007", "SEC-008", "SEC-010");
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");
    private static final Pattern CONSTANT = Pattern.compile("[A-Z][A-Z0-9_]*");
    private static final Pattern SQL = Pattern.compile("(?i)\\b(select|insert|update|delete|merge|with|call)\\b");
    private static final Pattern TEST_PATH = Pattern.compile(
            "(^|/)(__tests__|test|tests|fixtures)(/|$)|Test\\.java$|\\.(spec|test)\\.ts$");
    private static final Pattern TEMPLATE_PART = Pattern.compile("\\$\\{([^}]*)}");
    private static final Set<String> KEYWORDS = Set.of("new", "this", "true", "false", "null", "undefined", "typeof",
            "instanceof", "await", "return", "super", "class", "void");
    private static final Set<String> NOT_METHODS = Set.of("if", "for", "while", "switch", "catch", "synchronized",
            "return", "function", "else", "try", "do");
    private static final Set<String> NUMERIC = Set.of("int", "long", "short", "byte", "double", "float", "boolean",
            "Integer", "Long", "Short", "Byte", "Double", "Float", "Boolean", "UUID", "number");
    private static final Set<String> HTTP_ANNOTATIONS = Set.of("RequestParam", "PathVariable", "RequestBody",
            "RequestHeader", "CookieValue", "ModelAttribute");
    private static final Set<String> JAVA_REQUEST_CALLS = Set.of("getParameter", "getHeader", "getQueryString",
            "getOriginalFilename");
    private static final Set<String> TS_REQUEST_FIELDS = Set.of("query", "body", "params", "headers", "cookies", "file");
    private static final Pattern SQL_RECEIVER = Pattern.compile(
            "(?i)stmt|statement|ps|em|entitymanager|session|conn|connection|jdbc\\w*|\\w*template|db");
    private static final Set<String> TS_DB = Set.of("pool", "client", "db", "conn", "connection");

    private final String file;
    private final String source;
    private final Platform platform;
    private final Set<String> enabled;
    private final List<Token> tokens;
    private final List<SourceTokens.Comment> comments;
    private final int[] lineStarts;
    private final List<SecurityFinding> findings = new ArrayList<>();
    private final Set<String> emitted = new HashSet<>();
    private final Set<String> constants = new HashSet<>();
    private final List<Scope> scopes = new ArrayList<>();
    private final Map<Integer, Map<String, Source>> taints = new HashMap<>();

    /** Тело метода или функции: токены {@code start..end}, параметры Java в {@code (paramsOpen, paramsClose)}. */
    private record Scope(int start, int end, int paramsOpen, int paramsClose) {
        boolean contains(int i) { return i >= start && i <= end; }
    }

    /** Источник «данные HTTP-запроса»: как его назвать в сообщении и от какого значения он идёт. */
    private record Source(String description, String root) {}

    /** Нелитеральная часть строки: имя, позиция, источник (если из запроса). */
    private record Part(String name, int index, Source source) {}

    ServerSecurityAnalyzer(String file, String source, Platform platform, Set<String> enabled, SourceTokens scanned,
            int[] lineStarts) {
        this.file = file;
        this.source = source;
        this.platform = platform;
        this.enabled = enabled;
        this.tokens = scanned.tokens;
        this.comments = scanned.comments;
        this.lineStarts = lineStarts;
    }

    List<SecurityFinding> analyze() {
        if (!java() && platform != Platform.ts_backend || TEST_PATH.matcher(file.replace('\\', '/')).find()) return List.of();
        collectConstants();
        collectScopes();
        if (enabled.contains("SEC-002")) sql();
        if (enabled.contains("SEC-006")) commands();
        if (enabled.contains("SEC-007")) paths();
        if (enabled.contains("SEC-008") && java()) deserialization();
        if (enabled.contains("SEC-010")) cors();
        findings.sort(Comparator.comparingInt(SecurityFinding::lineStart).thenComparing(SecurityFinding::ruleId));
        return findings;
    }

    // Методы и источники ------------------------------------------------------------------------------------

    private void collectConstants() {
        for (int i = 0; i + 3 < tokens.size(); i++) {
            if (at(i, "static") && (at(i + 1, "final") || at(i - 1, "final"))) {
                int k = i + 1;
                while (k < tokens.size() && !at(k, "=") && !at(k, ";")) k++;
                if (at(k, "=") && tok(k + 1).literal() && identifier(k - 1)) constants.add(text(k - 1));
            }
        }
    }

    private void collectScopes() {
        for (int b = 0; b < tokens.size(); b++) {
            boolean block = at(b, "{");
            if (!java() && arrow(b - 2) && !block) { // стрелка с выражением: x => expr
                int open = paramsBefore(b - 2);
                scopes.add(new Scope(b, expressionEnd(b), open, b - 2));
                continue;
            }
            if (!block) continue;
            if (!java() && arrow(b - 2)) {
                scopes.add(new Scope(b, close(b), paramsBefore(b - 2), b - 2));
                continue;
            }
            int k = b - 1; // пропуск throws X, Y (Java) или типа результата «: Promise<T>» (TS)
            int guard = 0;
            while (k > 0 && !at(k, ")") && guard++ < 30
                    && (identifier(k) || at(k, ",") || at(k, ".") || at(k, ":") || at(k, "<") || at(k, ">")
                    || at(k, "[") || at(k, "]") || at(k, "|") || at(k, "?"))) k--;
            if (!at(k, ")")) continue;
            int open = openOf(k);
            if (open < 1 || !identifier(open - 1) && !at(open - 1, "function")) continue;
            String name = text(open - 1);
            if (NOT_METHODS.contains(name) && !name.equals("function") || at(open - 2, "new") || at(open - 2, ".")) continue;
            scopes.add(new Scope(b, close(b), open, k));
        }
    }

    private int paramsBefore(int arrow) {
        if (at(arrow - 1, ")")) return openOf(arrow - 1);
        return arrow - 1;
    }

    /** Java: ближайший метод (лямбды входят в метод); TS: внешняя функция (вложенные колбэки входят в неё); иначе файл. */
    private Scope scopeOf(int i) {
        Scope best = null;
        for (Scope scope : scopes) {
            if (!scope.contains(i)) continue;
            if (best == null || (java() ? scope.start() > best.start() : scope.start() < best.start())) best = scope;
        }
        return best != null ? best : new Scope(0, tokens.size() - 1, -1, -1);
    }

    /** Переменные метода, значения которых пришли из HTTP-запроса (параметры с аннотациями и цепочки присваиваний). */
    private Map<String, Source> taint(Scope scope) {
        return taints.computeIfAbsent(scope.start(), key -> {
            var result = new HashMap<String, Source>();
            if (java() && scope.paramsOpen() >= 0 && at(scope.paramsOpen(), "(")) {
                for (var parameter : SourceTokens.arguments(tokens, scope.paramsOpen(), scope.paramsClose())) {
                    String annotation = null;
                    for (int k = 0; k + 1 < parameter.size(); k++) {
                        if (parameter.get(k).is("@") && HTTP_ANNOTATIONS.contains(parameter.get(k + 1).text())) annotation = parameter.get(k + 1).text();
                    }
                    String name = lastIdentifier(parameter);
                    if (annotation != null && name != null) result.put(name, new Source("@" + annotation + " " + name, name));
                }
            }
            int from = scope.paramsOpen() >= 0 ? Math.min(scope.paramsOpen(), scope.start()) : scope.start();
            for (int i = from; i <= scope.end() && i < tokens.size(); i++) {
                if (!at(i, "=") || at(i + 1, "=") || at(i - 1, "=") || at(i - 1, "!") || at(i - 1, "<") || at(i - 1, ">")) continue;
                int end = statementEnd(i + 1);
                Source found = sourceIn(i + 1, end, result);
                if (found == null) continue;
                for (String name : assigned(i)) result.put(name, new Source(found.description(), found.root()));
            }
            return result;
        });
    }

    /** Имена слева от {@code =}: {@code x}, {@code Type x}, {@code const { a, b }}, {@code const [a, b]}. */
    private List<String> assigned(int equals) {
        int k = equals - 1;
        if (at(k, "}") || at(k, "]")) {
            var names = new ArrayList<String>();
            for (int m = openOf(k) + 1; m < k; m++) {
                if (identifier(m) && !at(m + 1, ":")) names.add(text(m));
            }
            return names;
        }
        if (at(k, "+") || at(k, "-")) k--; // +=
        return identifier(k) && !at(k - 1, ".") ? List.of(text(k)) : List.of();
    }

    /** Есть ли в диапазоне данные HTTP-запроса; первый найденный источник. */
    private Source sourceIn(int from, int to, Map<String, Source> taint) {
        for (int k = from; k < to && k < tokens.size(); k++) {
            Source source = sourceAt(k, taint);
            if (source != null) return source;
            Token token = tok(k);
            if (token.template()) {
                for (String inner : templateParts(token)) {
                    var nested = new SourceTokens(inner).tokens;
                    for (int m = 0; m < nested.size(); m++) {
                        Source found = nestedSource(nested, m, taint);
                        if (found != null) return found;
                    }
                }
            }
        }
        return null;
    }

    private Source sourceAt(int k, Map<String, Source> taint) {
        if (!identifier(k) || at(k - 1, ".")) {
            if (java() && at(k - 1, ".") && JAVA_REQUEST_CALLS.contains(text(k)) && at(k + 1, "(")) {
                return new Source(text(k - 2) + "." + text(k) + (at(k + 2, ")") ? "()" : "(...)"), text(k - 2) + "." + text(k));
            }
            return null;
        }
        if (taint.containsKey(text(k))) return taint.get(text(k));
        if (!java() && (at(k, "req") || at(k, "request")) && at(k + 1, ".") && TS_REQUEST_FIELDS.contains(text(k + 2))) {
            String description = text(k) + "." + text(k + 2) + (at(k + 3, ".") && identifier(k + 4) ? "." + text(k + 4) : "");
            return new Source(description, description);
        }
        return null;
    }

    private static Source nestedSource(List<Token> nested, int m, Map<String, Source> taint) {
        Token token = nested.get(m);
        if (token.string() || m > 0 && nested.get(m - 1).is(".")) return null;
        if (taint.containsKey(token.text())) return taint.get(token.text());
        if ((token.is("req") || token.is("request")) && m + 2 < nested.size() && nested.get(m + 1).is(".")
                && TS_REQUEST_FIELDS.contains(nested.get(m + 2).text())) {
            String description = token.text() + "." + nested.get(m + 2).text();
            return new Source(description, description);
        }
        return null;
    }

    private static List<String> templateParts(Token token) {
        var parts = new ArrayList<String>();
        Matcher matcher = TEMPLATE_PART.matcher(token.text());
        while (matcher.find()) parts.add(matcher.group(1));
        return parts;
    }

    /**
     * Нелитеральные части выражения: идентификаторы, поля, вызовы, {@code ${...}}. Литералы, константы
     * (ВЕРХНИЙ_РЕГИСТР, {@code static final} в файле) и имена классов перед точкой не считаются.
     */
    private List<Part> parts(int from, int to, Scope scope) {
        var taint = taint(scope);
        var result = new ArrayList<Part>();
        for (int k = from; k < to && k < tokens.size(); k++) {
            Token token = tok(k);
            if (token.template()) {
                for (String inner : templateParts(token)) {
                    var nested = new SourceTokens(inner).tokens;
                    for (int m = 0; m < nested.size(); m++) {
                        Token part = nested.get(m);
                        if (part.string() || m > 0 && nested.get(m - 1).is(".") || !IDENTIFIER.matcher(part.text()).matches()
                                || KEYWORDS.contains(part.text()) || CONSTANT.matcher(part.text()).matches()) continue;
                        result.add(new Part(chainText(nested, m), k, nestedSource(nested, m, taint)));
                    }
                }
                continue;
            }
            if (!identifier(k) || at(k - 1, ".") || KEYWORDS.contains(text(k)) && !at(k, "this") || at(k - 1, "new")) continue;
            String name = text(k);
            if (constants.contains(name) || CONSTANT.matcher(name).matches() && name.length() > 1) continue;
            if (Character.isUpperCase(name.charAt(0)) && at(k + 1, ".")) {
                Source source = sourceAt(k, taint);
                if (source == null) continue; // String.format, Paths.get, List.of — имя класса
            }
            if (at(k, "this") && at(k + 1, ".") && identifier(k + 2)) name = "this." + text(k + 2);
            else name = chainText(k);
            Source source = sourceAt(k, taint);
            if (source == null) {
                // вызов getOriginalFilename() и т. п. внутри цепочки
                for (int m = k + 1; m + 1 < to && at(m, ".") && identifier(m + 1); m = at(m + 2, "(") ? close(m + 2) + 1 : m + 2) {
                    Source call = sourceAt(m + 1, taint);
                    if (call != null) { source = call; break; }
                }
            }
            result.add(new Part(name, k, source));
        }
        return result;
    }

    private String chainText(int k) {
        var text = new StringBuilder(text(k));
        int m = k + 1;
        while (at(m, ".") && identifier(m + 1) && text.length() < 60) {
            text.append('.').append(text(m + 1));
            m += 2;
            if (at(m, "(")) { text.append(at(m + 1, ")") ? "()" : "(...)"); m = close(m) + 1; }
        }
        return text.toString();
    }

    private static String chainText(List<Token> nested, int m) {
        var text = new StringBuilder(nested.get(m).text());
        for (int k = m + 1; k + 1 < nested.size() && nested.get(k).is(".") && !nested.get(k + 1).string(); k += 2) {
            text.append('.').append(nested.get(k + 1).text());
        }
        return text.toString();
    }

    /** Части без числовых переменных: {@code int limit} и т. п., объявленных в этом методе. */
    private List<Part> withoutNumeric(List<Part> parts, Scope scope) {
        var numeric = new HashSet<String>();
        int from = scope.paramsOpen() >= 0 ? Math.min(scope.paramsOpen(), scope.start()) : 0;
        for (int k = from; k <= scope.end() && k + 1 < tokens.size(); k++) {
            if (NUMERIC.contains(text(k)) && identifier(k + 1)) numeric.add(text(k + 1));
            if (identifier(k) && at(k + 1, ":") && NUMERIC.contains(text(k + 2))) numeric.add(text(k));
        }
        return parts.stream().filter(part -> part.source() != null || !numeric.contains(part.name())).toList();
    }

    // SEC-002 ---------------------------------------------------------------------------------------------------

    private void sql() {
        var types = declaredTypes();
        Set<String> tsConnections = java() ? Set.of() : tsConnections();
        for (int i = 2; i + 1 < tokens.size(); i++) {
            if (!at(i - 1, ".") || !at(i + 1, "(") || !identifier(i - 2)) continue;
            String receiver = text(i - 2);
            String method = text(i);
            if (!(java() ? javaSql(receiver, types.getOrDefault(receiver, ""), method)
                    : method.equals("query") && (TS_DB.contains(receiver) || tsConnections.contains(receiver)))) continue;
            int end = close(i + 1);
            var args = SourceTokens.arguments(tokens, i + 1, end);
            if (args.isEmpty()) continue;
            Scope scope = scopeOf(i);
            int argStart = tokens.indexOf(args.get(0).get(0));
            int argEnd = tokens.indexOf(args.get(0).get(args.get(0).size() - 1)) + 1;
            var ranges = new ArrayList<int[]>();
            int builtAt = -1;
            String variable = argEnd - argStart == 1 && identifier(argStart) ? text(argStart)
                    : argEnd - argStart == 5 && identifier(argStart) && at(argStart + 2, "toString") ? text(argStart) : null;
            if (variable != null) {
                for (int[] range : buildRanges(variable, scope, i)) {
                    if (builtAt < 0) builtAt = range[0];
                    ranges.add(range);
                }
                if (ranges.isEmpty()) continue;
            } else {
                ranges.add(new int[] {argStart, argEnd});
            }
            boolean sqlLike = false;
            boolean assembled = variable != null && ranges.size() > 1;
            var parts = new ArrayList<Part>();
            for (int[] range : ranges) {
                for (int k = range[0]; k < range[1]; k++) {
                    Token token = tok(k);
                    if (token.string() && SQL.matcher(token.template() ? TEMPLATE_PART.matcher(token.text()).replaceAll(" ") : token.text()).find()) sqlLike = true;
                    if (token.template() && token.text().contains("${") || at(k, "+")
                            || at(k - 1, ".") && Set.of("format", "formatted", "concat", "append").contains(text(k))) assembled = true;
                }
                parts.addAll(parts(range[0], range[1], scope));
            }
            if (!sqlLike || !assembled) continue;
            var dangerous = withoutNumeric(parts, scope);
            if (dangerous.isEmpty()) continue;
            Part shown = dangerous.stream().filter(part -> part.source() != null).findFirst().orElse(dangerous.get(0));
            String call = receiver + "." + method + "(...)";
            String message = (builtAt >= 0 && lineAt(builtAt) != lineAt(i)
                    ? "SQL-запрос собран в строке " + lineAt(builtAt) + " с подстановкой " + shown.name()
                    : "SQL-запрос собран из строки с подстановкой " + shown.name()) + " и выполняется через " + call + ".";
            Severity severity = Severity.HIGH;
            if (shown.source() != null) {
                severity = Severity.CRITICAL;
                message += " Значение " + shown.name() + " получено из HTTP-запроса (" + shown.source().description() + ").";
            }
            emit("SEC-002", severity, i - 2, end, message, "Используйте параметризованный запрос: PreparedStatement с "
                    + "плейсхолдером ? в Java, плейсхолдеры $1, $2 с массивом значений в node-postgres. Значения не должны "
                    + "попадать в текст SQL.");
        }
    }

    private static boolean javaSql(String receiver, String type, String method) {
        boolean statement = Set.of("Statement", "PreparedStatement", "CallableStatement").contains(type);
        boolean byType = statement && Set.of("execute", "executeQuery", "executeUpdate", "executeLargeUpdate", "addBatch").contains(method)
                || type.equals("Connection") && Set.of("prepareStatement", "prepareCall").contains(method)
                || (type.equals("EntityManager") || type.equals("Session")) && Set.of("createQuery", "createNativeQuery").contains(method)
                || type.endsWith("JdbcTemplate") && (method.startsWith("query") || Set.of("update", "execute", "batchUpdate").contains(method));
        if (byType) return true;
        boolean sqlMethod = Set.of("execute", "executeQuery", "executeUpdate", "executeLargeUpdate", "addBatch", "prepareStatement",
                "prepareCall", "createQuery", "createNativeQuery", "update", "batchUpdate").contains(method) || method.startsWith("query");
        return type.isEmpty() && sqlMethod && SQL_RECEIVER.matcher(receiver).matches();
    }

    /** Части сборки переменной до вызова: инициализатор, {@code +=}, {@code x = x + ...}, {@code x.append(...)}. */
    private List<int[]> buildRanges(String variable, Scope scope, int before) {
        var ranges = new ArrayList<int[]>();
        int from = scope.paramsOpen() >= 0 ? scope.start() : 0;
        for (int k = from; k < before; k++) {
            if (!at(k, variable) || at(k - 1, ".")) continue;
            if (at(k + 1, "=") && !at(k + 2, "=")) ranges.add(new int[] {k + 2, statementEnd(k + 2)});
            else if (at(k + 1, "+") && at(k + 2, "=")) ranges.add(new int[] {k + 3, statementEnd(k + 3)});
            else if (at(k + 1, ".") && at(k + 2, "append") && at(k + 3, "(")) {
                int end = close(k + 3);
                ranges.add(new int[] {k + 1, end + 1});
                for (int m = end + 1; at(m, ".") && at(m + 1, "append") && at(m + 2, "("); m = close(m + 2) + 1) {
                    ranges.add(new int[] {m, close(m + 2) + 1});
                }
            }
        }
        return ranges;
    }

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

    // SEC-006 ---------------------------------------------------------------------------------------------------

    private static final Map<String, String> SHELLS = Map.ofEntries(Map.entry("sh", "-c"), Map.entry("bash", "-c"),
            Map.entry("/bin/sh", "-c"), Map.entry("/bin/bash", "-c"), Map.entry("zsh", "-c"), Map.entry("cmd", "/c"),
            Map.entry("cmd.exe", "/c"), Map.entry("powershell", "-command"), Map.entry("pwsh", "-command"));
    private static final String COMMAND_FIX = "Не запускайте оболочку. Передавайте программу и аргументы раздельно "
            + "(ProcessBuilder со списком, execFile с массивом) и проверяйте значение по белому списку. Если есть "
            + "библиотека для этой задачи, используйте её вместо внешней команды.";

    private void commands() {
        if (java()) javaCommands();
        else tsCommands();
    }

    private void javaCommands() {
        for (int i = 1; i + 1 < tokens.size(); i++) {
            boolean builder = at(i, "ProcessBuilder") && at(i - 1, "new") && at(i + 1, "(");
            boolean command = at(i, "command") && at(i - 1, ".") && at(i + 1, "(");
            boolean exec = at(i, "exec") && at(i - 1, ".") && at(i + 1, "(") && chainContains(i, "getRuntime");
            if (!builder && !command && !exec) continue;
            int end = close(i + 1);
            var args = flatten(SourceTokens.arguments(tokens, i + 1, end));
            int start = builder ? i - 1 : exec ? chainStart(i) : i - 2;
            Scope scope = scopeOf(i);
            if (exec && args.size() == 1 && !shell(args)) {
                var parts = parts(index(args.get(0), true), index(args.get(0), false), scope);
                if (parts.isEmpty()) continue;
                emit("SEC-006", Severity.MEDIUM, start, end, "Runtime.exec получает команду одной строкой с подстановкой "
                        + parts.get(0).name() + ": значение может добавить или подменить аргументы.", COMMAND_FIX);
                continue;
            }
            if (!shell(args) || args.size() < 3) continue;
            var parts = new ArrayList<Part>();
            for (var arg : args.subList(2, args.size())) parts.addAll(parts(index(arg, true), index(arg, false), scope));
            if (parts.isEmpty()) continue;
            String shell = args.get(0).get(0).text() + " " + args.get(1).get(0).text();
            commandFinding(start, end, shell, parts);
        }
    }

    /** Аргументы, раскрытые из {@code List.of(...)}, {@code Arrays.asList(...)}, {@code new String[] {...}}. */
    private List<List<Token>> flatten(List<List<Token>> args) {
        if (args.size() != 1 || args.get(0).isEmpty()) return args;
        var arg = args.get(0);
        int first = index(arg, true);
        int last = index(arg, false) - 1;
        int open = -1;
        if ((at(first, "List") || at(first, "Arrays")) && at(first + 1, ".") && at(first + 3, "(")) open = first + 3;
        if (at(first, "new") && at(last, "}")) open = openOf(last);
        if (!java() && at(first, "[")) open = first;
        return open >= 0 ? SourceTokens.arguments(tokens, open, close(open)) : args;
    }

    private boolean shell(List<List<Token>> args) {
        if (args.size() < 2 || args.get(0).size() != 1 || args.get(1).size() != 1) return false;
        Token program = args.get(0).get(0);
        Token flag = args.get(1).get(0);
        if (!program.literal() || !flag.literal()) return false;
        String expected = SHELLS.get(program.text().toLowerCase());
        return expected != null && expected.equalsIgnoreCase(flag.text());
    }

    private void tsCommands() {
        var aliases = childProcessAliases();
        for (int i = 0; i + 1 < tokens.size(); i++) {
            if (!at(i + 1, "(") || !identifier(i)) continue;
            String function;
            int start;
            if (at(i - 1, ".")) {
                if (!aliases.containsKey("module:" + text(i - 2)) || at(i - 3, ".")) continue;
                function = text(i);
                start = i - 2;
            } else {
                function = aliases.get(text(i));
                start = i;
                if (function == null) continue;
            }
            int end = close(i + 1);
            var args = SourceTokens.arguments(tokens, i + 1, end);
            if (args.isEmpty()) continue;
            Scope scope = scopeOf(i);
            var parts = new ArrayList<Part>();
            String shell;
            if (function.equals("exec") || function.equals("execSync")) {
                parts.addAll(parts(index(args.get(0), true), index(args.get(0), false), scope));
                shell = "exec";
            } else if (Set.of("spawn", "spawnSync", "execFile", "execFileSync").contains(function)) {
                var options = args.stream().filter(arg -> arg.get(0).is("{")).findFirst().orElse(null);
                if (options == null || !shellOption(options)) continue;
                for (var arg : args) if (arg != options) parts.addAll(parts(index(arg, true), index(arg, false), scope));
                shell = function + " с shell: true";
            } else continue;
            if (parts.isEmpty()) continue;
            commandFinding(start, end, shell, parts);
        }
    }

    private void commandFinding(int start, int end, String shell, List<Part> parts) {
        Part shown = parts.stream().filter(part -> part.source() != null).findFirst().orElse(parts.get(0));
        String message = "Команда запускается через оболочку " + shell + ", в строку команды подставляется " + shown.name()
                + ". Символы ;, && и | в значении выполнят дополнительные команды.";
        Severity severity = Severity.HIGH;
        if (shown.source() != null) {
            severity = Severity.CRITICAL;
            message += " Значение " + shown.name() + " получено из HTTP-запроса (" + shown.source().description() + ").";
        }
        emit("SEC-006", severity, start, end, message, COMMAND_FIX);
    }

    private boolean shellOption(List<Token> options) {
        for (int k = 0; k + 2 < options.size(); k++) {
            if (options.get(k).is("shell") && options.get(k + 1).is(":")) {
                Token value = options.get(k + 2);
                return value.is("true") || value.literal() && !value.text().isEmpty();
            }
        }
        return false;
    }

    /**
     * Функции из child_process: {@code import { exec } from "child_process"}, {@code const { spawn } = require(...)},
     * {@code const cp = require(...)} (ключ «module:cp»), {@code const run = promisify(exec)}.
     */
    private Map<String, String> childProcessAliases() {
        var result = new HashMap<String, String>();
        result.put("module:child_process", "child_process");
        for (int i = 0; i < tokens.size(); i++) {
            Token token = tok(i);
            if (!token.literal() || !(token.text().equals("child_process") || token.text().equals("node:child_process"))) continue;
            int k = i - 1;
            if (at(k, "(") && at(k - 1, "require")) k -= 3;
            else if (at(k, "from")) k--;
            else continue;
            if (at(k, "}")) {
                for (int m = openOf(k) + 1; m < k; m++) {
                    if (!identifier(m)) continue;
                    if (at(m + 1, "as") || at(m + 1, ":")) { result.put(text(m + 2), text(m)); m += 2; }
                    else result.put(text(m), text(m));
                }
            } else if (identifier(k)) {
                result.put("module:" + text(k), "child_process");
            }
        }
        for (int i = 0; i + 4 < tokens.size(); i++) { // const run = promisify(exec)
            if (identifier(i) && at(i + 1, "=") && at(i + 2, "promisify") && at(i + 3, "(") && result.containsKey(text(i + 4))) {
                result.put(text(i), result.get(text(i + 4)));
            }
        }
        return result;
    }

    // SEC-007 ---------------------------------------------------------------------------------------------------

    private static final Set<String> JAVA_FILE_CLASSES = Set.of("File", "FileInputStream", "FileOutputStream", "FileReader", "FileWriter");
    private static final Pattern TS_FS = Pattern.compile("readFile\\w*|writeFile\\w*|createReadStream|createWriteStream");

    private void paths() {
        for (int i = 1; i + 1 < tokens.size(); i++) {
            if (!at(i + 1, "(")) continue;
            int start = sinkStart(i);
            if (start < 0) continue;
            int end = close(i + 1);
            var args = SourceTokens.arguments(tokens, i + 1, end);
            if (args.isEmpty()) continue;
            Scope scope = scopeOf(i);
            if (checkedPath(scope)) continue;
            if (!java() && at(i, "sendFile") && args.size() > 1 && containsSequence(args.get(1), "root", ":")) continue;
            var pathArgs = java() ? args : List.of(args.get(0));
            Part tainted = null;
            for (var arg : pathArgs) {
                int from = index(arg, true);
                int to = index(arg, false);
                if (!java() && to - from == 1 && identifier(from)) { // переменная: выражение, присвоенное выше
                    for (int[] range : buildRanges(text(from), scope, i)) {
                        tainted = taintedPart(range[0], range[1], scope);
                        if (tainted != null) break;
                    }
                } else {
                    tainted = taintedPart(from, to, scope);
                }
                if (tainted != null) break;
            }
            if (tainted == null) continue;
            String key = "SEC-007:" + scope.start() + ":" + tainted.source().root();
            if (!emitted.add(key)) continue;
            emit("SEC-007", Severity.HIGH, start, end, "Путь к файлу строится из " + tainted.name() + ", полученного из "
                    + "HTTP-запроса (" + tainted.source().description() + "), без проверки, что итоговый путь остаётся внутри "
                    + "базового каталога. Значение вида ../../etc/passwd откроет файл вне каталога.",
                    "Нормализуйте путь и проверьте, что он начинается с базового каталога: base.resolve(name).normalize() и "
                            + "startsWith(base) в Java, path.resolve(base, name) и startsWith(base + path.sep) в Node.js. Храните "
                            + "файлы под серверными идентификаторами, а не под именами из запроса.");
        }
    }

    /** Начало вызова файлового API в позиции имени {@code i} или -1. */
    private int sinkStart(int i) {
        String name = text(i);
        if (java()) {
            if (at(i - 1, "new") && JAVA_FILE_CLASSES.contains(name)) return i - 1;
            if (at(i - 1, ".") && (at(i - 2, "Paths") && name.equals("get") || at(i - 2, "Path") && name.equals("of"))) return i - 2;
            if (at(i - 1, ".") && at(i - 2, "Files")) return i - 2;
            if (at(i - 1, ".") && name.equals("resolve") && !at(i - 2, "path")) return chainStart(i);
            return -1;
        }
        if (at(i - 1, ".") && at(i - 2, "fs") && TS_FS.matcher(name).matches()) return i - 2;
        if (at(i - 1, ".") && at(i - 2, "promises") && at(i - 3, ".") && at(i - 4, "fs")) return i - 4;
        if (at(i - 1, ".") && at(i - 2, "res") && (name.equals("sendFile") || name.equals("download"))) return i - 2;
        return -1;
    }

    /** Часть пути из HTTP-запроса, не очищенная {@code basename}, {@code getName}, {@code getFileName()}. */
    private Part taintedPart(int from, int to, Scope scope) {
        for (Part part : parts(from, to, scope)) {
            if (part.source() == null || sanitized(part.index(), from)) continue;
            return part;
        }
        return null;
    }

    private boolean sanitized(int index, int from) {
        int depth = 0;
        for (int k = index - 1; k >= from; k--) {
            if (at(k, ")")) depth++;
            if (at(k, "(") && depth-- == 0) {
                String call = text(k - 1);
                if (call.equals("basename") || call.equals("getName") && at(k - 2, ".")) return true;
                int close = close(k);
                if (at(close + 1, ".") && at(close + 2, "getFileName")) return true;
                depth = 0;
            }
        }
        return false;
    }

    /** В методе есть «нормализовать и сравнить с базовым каталогом». */
    private boolean checkedPath(Scope scope) {
        boolean normalized = false;
        boolean compared = false;
        for (int k = scope.start(); k <= scope.end() && k < tokens.size(); k++) {
            if (at(k - 1, ".") && Set.of("normalize", "toRealPath", "getCanonicalPath", "resolve").contains(text(k))) {
                normalized |= java() ? !text(k).equals("resolve") : at(k - 2, "path");
            }
            if (at(k - 1, ".") && text(k).equals("startsWith")) compared = true;
        }
        return normalized && compared;
    }

    // SEC-008 ---------------------------------------------------------------------------------------------------

    private static final String DESERIALIZATION_FIX = "Замените встроенную сериализацию на JSON или Protobuf с явным "
            + "целевым типом. Если ObjectInputStream необходим, ограничьте классы через ObjectInputFilter. Для Jackson "
            + "используйте BasicPolymorphicTypeValidator с разрешёнными пакетами, для XStream – allowTypes.";
    private static final Pattern EXTERNAL_NAME = Pattern.compile("(?i).*(request|socket|upload|multipart|message|payload|body).*");

    private void deserialization() {
        var types = declaredTypes();
        boolean xstreamRestricted = containsAny("allowTypes", "allowTypesByWildcard", "allowTypeHierarchy")
                || containsSequence(tokens, "NoTypePermission", ".", "NONE");
        boolean xstreamOpen = containsSequence(tokens, "AnyTypePermission", ".", "ANY");
        for (int i = 1; i + 1 < tokens.size(); i++) {
            if (!at(i + 1, "(")) continue;
            String name = text(i);
            int end = close(i + 1);
            if ((name.equals("readObject") || name.equals("readUnshared")) && at(i - 1, ".")) {
                objectStream(i, end, types);
            } else if (name.equals("enableDefaultTyping") && at(i - 1, ".")) {
                emit("SEC-008", Severity.HIGH, chainStart(i), end, "Включена полиморфная десериализация (enableDefaultTyping) "
                        + "без ограничения допустимых типов: JSON может указать класс, который будет создан.", DESERIALIZATION_FIX);
            } else if (name.equals("activateDefaultTyping") && at(i - 1, ".")) {
                var args = SourceTokens.arguments(tokens, i + 1, end);
                Severity severity = args.isEmpty() ? Severity.HIGH : validatorSeverity(args.get(0));
                if (severity != null) {
                    emit("SEC-008", severity, chainStart(i), end, "Включена полиморфная десериализация (activateDefaultTyping) "
                            + "без ограничения допустимых типов: JSON может указать класс, который будет создан.", DESERIALIZATION_FIX);
                }
            } else if (name.equals("XMLDecoder") && at(i - 1, "new")) {
                emit("SEC-008", Severity.HIGH, i - 1, end, "XML разбирается через XMLDecoder без белого списка типов: "
                        + "документ может создать произвольные объекты.", DESERIALIZATION_FIX);
            } else if (name.equals("fromXML") && at(i - 1, ".") && (!xstreamRestricted || xstreamOpen)) {
                emit("SEC-008", Severity.HIGH, chainStart(i), end, "XML разбирается через XStream.fromXML без белого списка "
                        + "типов: документ может создать произвольные объекты.", DESERIALIZATION_FIX);
            }
        }
    }

    private void objectStream(int i, int end, Map<String, String> types) {
        int constructor = -1;
        String receiver = null;
        if (at(i - 2, ")")) { // new ObjectInputStream(...).readObject()
            int open = openOf(i - 2);
            if (at(open - 1, "ObjectInputStream") && at(open - 2, "new")) constructor = open;
        } else if (identifier(i - 2) && "ObjectInputStream".equals(types.get(text(i - 2)))) {
            receiver = text(i - 2);
            Scope scope = scopeOf(i);
            for (int k = Math.max(0, scope.paramsOpen() >= 0 ? scope.paramsOpen() : 0); k < i; k++) {
                if (at(k, receiver) && at(k + 1, "=") && at(k + 2, "new") && at(k + 3, "ObjectInputStream")) constructor = k + 4;
                if (at(k, receiver) && at(k + 1, ".") && at(k + 2, "setObjectInputFilter")) return;
            }
            for (int k = i; k <= scope.end() && k < tokens.size(); k++) {
                if (at(k, receiver) && at(k + 1, ".") && at(k + 2, "setObjectInputFilter")) return;
            }
        } else {
            return;
        }
        String external = null;
        if (constructor >= 0) {
            int close = close(constructor);
            Scope scope = scopeOf(i);
            var taint = taint(scope);
            for (int k = constructor + 1; k < close && external == null; k++) {
                if (at(k - 1, ".") && Set.of("getInputStream", "getReader", "getBody").contains(text(k))) {
                    external = text(k - 2) + "." + text(k) + "()";
                }
            }
            for (int k = constructor + 1; k < close && external == null; k++) {
                if (identifier(k) && !at(k - 1, ".") && (EXTERNAL_NAME.matcher(text(k)).matches() || taint.containsKey(text(k)))) {
                    external = text(k);
                    break;
                }
            }
        }
        int start = receiver != null ? i - 2 : i;
        if (external != null) {
            emit("SEC-008", Severity.HIGH, start, end, "Объект читается через ObjectInputStream из " + external + " без "
                    + "ObjectInputFilter. Подготовленные данные могут создать объекты произвольных классов и выполнить код "
                    + "при десериализации.", DESERIALIZATION_FIX);
        } else {
            emit("SEC-008", Severity.MEDIUM, start, end, "Объект читается через ObjectInputStream без ObjectInputFilter. "
                    + "Источник потока не определён: если данные могут прийти извне, это уязвимость.", DESERIALIZATION_FIX);
        }
    }

    /** Серьёзность для валидатора {@code activateDefaultTyping}; null — валидатор ограничивает типы. */
    private Severity validatorSeverity(List<Token> argument) {
        if (argument.stream().anyMatch(token -> token.is("LaissezFaireSubtypeValidator"))) return Severity.HIGH;
        int from = index(argument, true);
        int to = index(argument, false);
        if (identifier(from) && to - from == 1) { // переменная: ищем её построение в файле
            for (int k = 0; k + 2 < tokens.size(); k++) {
                if (at(k, text(from)) && at(k + 1, "=") && !at(k - 1, ".")) {
                    int end = statementEnd(k + 2);
                    return builderSeverity(k + 2, end);
                }
            }
            return Severity.MEDIUM;
        }
        return builderSeverity(from, to);
    }

    private Severity builderSeverity(int from, int to) {
        boolean restricted = false;
        for (int k = from; k < to; k++) {
            if (at(k, "LaissezFaireSubtypeValidator")) return Severity.HIGH;
            if ((at(k, "allowIfSubType") || at(k, "allowIfBaseType")) && at(k + 1, "(")) {
                if (at(k + 2, "Object") && at(k + 3, ".") && at(k + 4, "class")) return Severity.HIGH;
                restricted = true;
            }
        }
        return restricted ? null : Severity.MEDIUM;
    }

    // SEC-010 ---------------------------------------------------------------------------------------------------

    /** Одна настройка CORS: где origin (отражение или «*»), где credentials. */
    private static final class Cors {
        int originStart = -1;
        int originEnd = -1;
        boolean reflect;
        boolean star;
        int credentials = -1;
        int credentialsEnd = -1;
        void origin(int start, int end, boolean reflects) {
            if (originStart >= 0 && (this.reflect || !reflects)) return;
            originStart = start;
            originEnd = end;
            reflect = reflects;
            star = !reflects;
        }
    }

    private void cors() {
        var settings = new java.util.LinkedHashMap<String, Cors>();
        for (int i = 0; i + 1 < tokens.size(); i++) {
            if (java()) javaCors(i, settings);
            else tsCors(i, settings);
        }
        for (Cors cors : settings.values()) {
            if (cors.originStart < 0) continue;
            String origin = settingText(cors.originStart, cors.originEnd);
            int end = cors.credentials >= 0 && cors.credentials > cors.originStart ? cors.credentialsEnd : cors.originEnd;
            String fix = "Укажите явный список разрешённых origin. Не включайте credentials, если API не использует cookie "
                    + "или заголовок Authorization из браузера.";
            if (cors.reflect && cors.credentials >= 0) {
                emit("SEC-010", Severity.HIGH, cors.originStart, end, "CORS разрешает запросы с любого сайта (" + origin
                        + ") и передачу cookie (" + settingText(cors.credentials, cors.credentialsEnd) + "). Любая страница в "
                        + "интернете сможет выполнять запросы от имени вошедшего пользователя и читать ответы.", fix);
            } else if (cors.credentials >= 0) {
                emit("SEC-010", Severity.LOW, cors.originStart, end, "CORS сочетает * с credentials. Браузер не передаст "
                        + "cookie, а Spring отклонит такую настройку при запуске. Скорее всего, запросы с авторизацией не "
                        + "работают.", fix);
            } else {
                emit("SEC-010", Severity.LOW, cors.originStart, cors.originEnd, "CORS разрешает запросы с любого origin. "
                        + "Проверьте, что этот API не отдаёт приватные данные.", fix);
            }
        }
    }

    private void javaCors(int i, Map<String, Cors> settings) {
        if (at(i, "@") && at(i + 1, "CrossOrigin")) {
            Cors cors = settings.computeIfAbsent("annotation:" + i, key -> new Cors());
            int end = i + 1;
            if (!at(i + 2, "(")) { cors.origin(i, i + 1, false); return; }
            end = close(i + 2);
            boolean anyOrigin = false;
            for (var attribute : SourceTokens.arguments(tokens, i + 2, end)) {
                if (attribute.size() < 3 || !attribute.get(1).is("=")) continue;
                String name = attribute.get(0).text();
                boolean star = attribute.stream().anyMatch(token -> token.literal() && token.text().equals("*"));
                if ((name.equals("origins") || name.equals("value")) && star) cors.origin(i, end, false);
                if (name.equals("originPatterns") && star) cors.origin(i, end, true);
                if (name.equals("origins") || name.equals("value") || name.equals("originPatterns")) anyOrigin = true;
                if (name.equals("allowCredentials") && attribute.stream().anyMatch(token -> token.literal() && token.text().equals("true"))) {
                    cors.credentials = i;
                    cors.credentialsEnd = end;
                }
            }
            if (!anyOrigin) cors.origin(i, end, false); // без origins разрешены все
            return;
        }
        if (!at(i - 1, ".") || !at(i + 1, "(")) return;
        String method = text(i);
        int end = close(i + 1);
        var args = SourceTokens.arguments(tokens, i + 1, end);
        boolean star = args.size() == 1 && args.get(0).stream().anyMatch(token -> token.literal() && token.text().equals("*"));
        boolean isTrue = args.size() == 1 && args.get(0).size() == 1 && args.get(0).get(0).is("true");
        String key = corsKey(i);
        switch (method) {
            case "allowedOriginPatterns", "addAllowedOriginPattern", "setAllowedOriginPatterns" -> {
                if (star) settings.computeIfAbsent(key, k -> new Cors()).origin(i, end, true);
            }
            case "allowedOrigins", "addAllowedOrigin", "setAllowedOrigins" -> {
                if (star) settings.computeIfAbsent(key, k -> new Cors()).origin(i, end, false);
            }
            case "allowCredentials", "setAllowCredentials" -> {
                if (isTrue) credentials(settings.computeIfAbsent(key, k -> new Cors()), i, end);
            }
            case "setHeader", "addHeader" -> header(i, end, args, settings);
            default -> { }
        }
    }

    private void tsCors(int i, Map<String, Cors> settings) {
        if (at(i, "cors") && at(i + 1, "(") && !at(i - 1, ".")) {
            int end = close(i + 1);
            Cors cors = settings.computeIfAbsent("cors:" + i, key -> new Cors());
            if (end == i + 2) { cors.origin(i, end, false); return; }
            if (!at(i + 2, "{")) return;
            int objectEnd = close(i + 2);
            for (int k = i + 3; k < objectEnd; k++) {
                if (at(k, "{") || at(k, "(") || at(k, "[")) { k = close(k); continue; }
                if (at(k, "origin") && at(k + 1, ":")) {
                    int valueEnd = expressionEnd(k + 2);
                    if (at(k + 2, "true")) cors.origin(k, k + 2, true);
                    else if (tok(k + 2).literal() && text(k + 2).equals("*")) cors.origin(k, k + 2, false);
                    else if (reflectingFunction(k + 2, valueEnd)) cors.origin(k, valueEnd - 1, true);
                }
                if (at(k, "credentials") && at(k + 1, ":") && at(k + 2, "true")) credentials(cors, k, k + 2);
            }
            return;
        }
        if (at(i - 1, ".") && at(i + 1, "(") && (at(i, "setHeader") || at(i, "header") || at(i, "set") || at(i, "append"))) {
            int end = close(i + 1);
            header(i, end, SourceTokens.arguments(tokens, i + 1, end), settings);
        }
    }

    /** {@code origin: (o, cb) => cb(null, true)} или функция, возвращающая переданный origin без проверки. */
    private boolean reflectingFunction(int from, int to) {
        boolean function = false;
        for (int k = from; k < to; k++) if (arrow(k) || at(k, "function")) function = true;
        if (!function) return false;
        for (int k = from; k < to; k++) {
            if (at(k - 1, ".") && Set.of("includes", "indexOf", "has", "test", "some", "match").contains(text(k))) return false;
            if (at(k, "=") && at(k + 1, "=")) return false;
        }
        for (int k = from; k + 2 < to; k++) if (at(k, ",") && at(k + 1, "true") && at(k + 2, ")")) return true;
        return false;
    }

    private void header(int i, int end, List<List<Token>> args, Map<String, Cors> settings) {
        if (args.size() != 2 || args.get(0).size() != 1 || !args.get(0).get(0).literal()) return;
        String name = args.get(0).get(0).text().toLowerCase();
        var value = args.get(1);
        String key = "headers:" + scopeOf(i).start();
        int start = chainStart(i);
        if (name.equals("access-control-allow-origin")) {
            boolean star = value.size() == 1 && value.get(0).literal() && value.get(0).text().equals("*");
            boolean reflect = false;
            for (int k = 0; k < value.size(); k++) {
                Token token = value.get(k);
                if (token.literal() && token.text().equalsIgnoreCase("origin") && k > 0) reflect = true; // getHeader("Origin"), req.get("origin")
                if (token.is("origin") && k > 0 && value.get(k - 1).is(".")) reflect = true; // req.headers.origin
            }
            if (star || reflect) settings.computeIfAbsent(key, k -> new Cors()).origin(start, end, reflect);
        } else if (name.equals("access-control-allow-credentials")
                && value.size() == 1 && (value.get(0).is("true") || value.get(0).literal() && value.get(0).text().equals("true"))) {
            credentials(settings.computeIfAbsent(key, k -> new Cors()), start, end);
        }
    }

    private static void credentials(Cors cors, int start, int end) {
        if (cors.credentials >= 0) return;
        cors.credentials = start;
        cors.credentialsEnd = end;
    }

    /** Ключ настройки Java: цепочка registry (по началу цепочки) или переменная CorsConfiguration в методе. */
    private String corsKey(int i) {
        int start = chainStart(i);
        if (identifier(start) && start + 2 == i) return "variable:" + text(start) + ":" + scopeOf(i).start();
        return "chain:" + start;
    }

    private String settingText(int start, int end) {
        String text = source.substring(tok(start).start(), tok(Math.min(end, tokens.size() - 1)).end());
        text = text.replaceAll("\\s+", " ");
        int dot = text.lastIndexOf(" .");
        if (text.startsWith("registry") && dot > 0) text = text.substring(dot + 2);
        return text.length() > 80 ? text.substring(0, 79) + "…" : text;
    }

    // Общие помощники ------------------------------------------------------------------------------------------

    /** Java: имя переменной, поля или параметра → простое имя типа. */
    private Map<String, String> declaredTypes() {
        var result = new HashMap<String, String>();
        for (int i = 0; i + 1 < tokens.size(); i++) {
            if (!identifier(i) || at(i - 1, ".") || !Character.isUpperCase(text(i).charAt(0))) continue;
            int k = i + 1;
            if (at(k, "<")) k = angleEnd(k) + 1;
            if (identifier(k) && (at(k + 1, "=") || at(k + 1, ";") || at(k + 1, ",") || at(k + 1, ")"))) result.put(text(k), text(i));
        }
        return result;
    }

    private int angleEnd(int open) {
        int depth = 0;
        for (int k = open; k < tokens.size(); k++) {
            if (at(k, "<")) depth++;
            if (at(k, ">") && --depth == 0) return k;
            if (at(k, ";") || at(k, "{") || at(k, "(")) return open;
        }
        return open;
    }

    private boolean chainContains(int i, String name) {
        for (int k = chainStart(i); k < i; k++) if (at(k, name)) return true;
        return false;
    }

    private int chainStart(int i) {
        int k = i;
        while (k > 0 && at(k - 1, ".")) {
            int prev = k - 2;
            while (prev >= 0 && (at(prev, ")") || at(prev, "]"))) prev = openOf(prev) - 1;
            if (prev < 0 || !identifier(prev)) return Math.max(prev + 1, 0);
            k = prev;
        }
        return k;
    }

    private boolean containsAny(String... names) {
        for (Token token : tokens) for (String name : names) if (token.is(name)) return true;
        return false;
    }

    private static boolean containsSequence(List<Token> list, String... values) {
        outer:
        for (int k = 0; k + values.length <= list.size(); k++) {
            for (int v = 0; v < values.length; v++) if (!list.get(k + v).is(values[v])) continue outer;
            return true;
        }
        return false;
    }

    private int index(List<Token> argument, boolean first) {
        return first ? tokens.indexOf(argument.get(0)) : tokens.indexOf(argument.get(argument.size() - 1)) + 1;
    }

    private String lastIdentifier(List<Token> parameter) {
        for (int k = parameter.size() - 1; k >= 0; k--) {
            Token token = parameter.get(k);
            if (!token.string() && IDENTIFIER.matcher(token.text()).matches()) return token.text();
        }
        return null;
    }

    private int statementEnd(int start) {
        int k = start;
        while (k < tokens.size() && !at(k, ";") && !at(k, "}") && !at(k, ")")) {
            if (at(k, "(") || at(k, "[") || at(k, "{")) k = close(k);
            else if (!java() && k > start && lineAt(k) > lineAt(k - 1) && !at(k - 1, "+") && !at(k, "+") && !at(k, ".")
                    && !at(k - 1, ",") && !at(k - 1, "(") && !at(k - 1, "=")) break;
            k++;
        }
        return Math.min(k, tokens.size());
    }

    private int expressionEnd(int start) {
        int k = start;
        while (k < tokens.size() && !at(k, ";") && !at(k, "}") && !at(k, ")") && !at(k, ",")) {
            if (at(k, "(") || at(k, "[") || at(k, "{")) k = close(k);
            k++;
        }
        return Math.min(k, tokens.size());
    }

    private boolean arrow(int k) {
        return (at(k, "=") || at(k, "-")) && at(k + 1, ">") && k + 1 < tokens.size()
                && tok(k).end() == tok(k + 1).start();
    }

    private Token tok(int i) {
        return i >= 0 && i < tokens.size() ? tokens.get(i) : new Token("", source.length(), source.length(), false, false);
    }

    private boolean java() { return platform == Platform.java; }
    private boolean at(int i, String value) { return i >= 0 && i < tokens.size() && tok(i).is(value); }
    private String text(int i) { return i >= 0 && i < tokens.size() ? tok(i).text() : ""; }
    private int close(int open) { return Math.min(SourceTokens.close(tokens, open), tokens.size() - 1); }

    private boolean identifier(int i) {
        return i >= 0 && i < tokens.size() && !tok(i).string() && IDENTIFIER.matcher(tok(i).text()).matches();
    }

    private int openOf(int closing) {
        String close = text(closing);
        String open = switch (close) { case ")" -> "("; case "]" -> "["; case "}" -> "{"; default -> ""; };
        int depth = 0;
        for (int k = closing; k >= 0; k--) {
            if (at(k, close)) depth++;
            if (at(k, open) && --depth == 0) return k;
        }
        return -1;
    }

    private int lineAt(int index) {
        return line(tok(Math.min(index, tokens.size() - 1)).start());
    }

    private int line(int offset) {
        int index = Arrays.binarySearch(lineStarts, offset);
        return index >= 0 ? index + 1 : -index - 1;
    }

    private void emit(String rule, Severity severity, int start, int end, String message, String recommendation) {
        start = Math.max(0, start);
        end = Math.min(tokens.size() - 1, Math.max(start, end));
        int first = lineAt(start);
        int last = line(Math.max(tok(end).start(), tok(end).end() - 1));
        if (!emitted.add(rule + ":" + tok(start).start())) return;
        int begin = lineStarts[first - 1];
        int finish = first < lineStarts.length ? lineStarts[first] - 1 : source.length();
        String snippet = source.substring(begin, finish).stripTrailing();
        if (snippet.length() > 200) snippet = snippet.substring(0, 199) + "…";
        var ignore = Pattern.compile("reviewer-ignore:\\s*" + rule + "\\s+[^\\s*/].*");
        boolean suppressed = comments.stream().anyMatch(comment -> {
            int commentLine = line(comment.start());
            return (commentLine == first || commentLine == first - 1) && ignore.matcher(comment.text()).find();
        });
        findings.add(new SecurityFinding(rule, "Security", severity, 1.0, null, file, first, last,
                snippet, message, recommendation, null, suppressed));
    }
}
