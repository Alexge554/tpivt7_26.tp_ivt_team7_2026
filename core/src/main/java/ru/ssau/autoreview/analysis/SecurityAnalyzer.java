package ru.ssau.autoreview.analysis;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import ru.ssau.autoreview.analysis.SourceTokens.Token;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.entity.enums.Severity;

/** Per-file, lexical security checks. Does not execute source or contact external services. */
public final class SecurityAnalyzer {
    public static final Set<String> SUPPORTED_RULES = Set.of("SEC-001", "SEC-002", "SEC-004", "SEC-005", "SEC-006",
            "SEC-007", "SEC-008", "SEC-009", "SEC-010");
    private static final Pattern SECRET_NAME = Pattern.compile("password|passwd|pwd|secret|api[_-]?key|token|private[_-]?key|credential", Pattern.CASE_INSENSITIVE);
    private static final Pattern STOP_NAME = Pattern.compile("(?i)(?:.*(?:label|type|field|name|hint|placeholder|url|header|length|pattern"
            + "|param|parameter|property|prop|attribute|attr|claim|column|storage_?key)$|^(?:cache|storage|sort).*)");
    /** Значение — ключ настройки ({@code app.jwt.secret}) или плейсхолдер ({@code ${DB_PASSWORD}}), а не сам секрет. */
    private static final Pattern REFERENCE = Pattern.compile("[a-z][a-z_-]*[0-9]?(\\.[a-z][a-z_-]*[0-9]?)+|.*\\$\\{[^}]+}.*|\\{\\{[^}]+}}");
    private static final Pattern KNOWN_KEY = Pattern.compile("sk_live_\\S+|AKIA[A-Z0-9]{16}|ghp_\\S+|(?s).*-----BEGIN.*PRIVATE KEY-----.*|eyJ[\\w-]+\\.eyJ[\\w-]+\\.[\\w-]+");
    private static final Pattern TOKEN_NAME = Pattern.compile("token|jwt|access|refresh|auth|session|bearer", Pattern.CASE_INSENSITIVE);
    private final String file;
    private final String source;
    private final Platform platform;
    private final Set<String> enabled;
    private final SourceTokens scanned;
    private final List<Token> tokens;
    private final List<SecurityFinding> findings = new ArrayList<>();
    private final Set<String> emitted = new HashSet<>();
    private final int[] lineStarts;

    public SecurityAnalyzer(String file, String source, Platform platform, Set<String> enabledRules) {
        if (file == null || file.isBlank()) throw new IllegalArgumentException("Путь файла обязателен");
        this.file = file;
        this.source = Objects.requireNonNull(source, "Исходный код обязателен");
        this.platform = Objects.requireNonNull(platform, "Платформа обязательна");
        this.enabled = Set.copyOf(Objects.requireNonNull(enabledRules, "Список правил обязателен"));
        if (!SUPPORTED_RULES.containsAll(enabled)) throw new IllegalArgumentException("Передано неподдерживаемое правило безопасности");
        scanned = new SourceTokens(source);
        tokens = scanned.tokens;
        var starts = new ArrayList<Integer>();
        starts.add(0);
        for (int i = 0; i < source.length(); i++) if (source.charAt(i) == '\n') starts.add(i + 1);
        lineStarts = starts.stream().mapToInt(Integer::intValue).toArray();
    }

    public List<SecurityFinding> analyze() {
        String path = file.replace('\\', '/');
        if (Pattern.compile("(^|/)(node_modules|dist|build|target|\\.git)(/|$)").matcher(path).find()
                || path.endsWith(".min.js") || path.endsWith(".d.ts")) return List.of();
        for (int i = 0; i < tokens.size(); i++) {
            Token token = tokens.get(i);
            if (enabled.contains("SEC-001")) secret(i);
            if (enabled.contains("SEC-004") && frontend()) htmlAssignment(i);
            if (i + 1 < tokens.size() && tokens.get(i + 1).is("(") && !token.string()) {
                int end = SourceTokens.close(tokens, i + 1);
                if (end == tokens.size()) continue;
                var args = SourceTokens.arguments(tokens, i + 1, end);
                if (enabled.contains("SEC-001") && frontend()) storage(i, end, args);
                if (enabled.contains("SEC-004") && frontend()) htmlCall(i, end, args);
                if (enabled.contains("SEC-005") && (platform == Platform.java || platform == Platform.ts_backend)) crypto(i, end, args);
                if (enabled.contains("SEC-009") && platform != Platform.java) evaluation(i, end, args);
            }
        }
        var server = new HashSet<>(enabled);
        server.retainAll(ServerSecurityAnalyzer.RULES);
        if (!server.isEmpty()) {
            findings.addAll(new ServerSecurityAnalyzer(file, source, platform, server, scanned, lineStarts).analyze());
        }
        findings.sort(Comparator.comparingInt(SecurityFinding::lineStart).thenComparing(SecurityFinding::ruleId));
        return List.copyOf(findings);
    }

    private boolean frontend() { return platform == Platform.react || platform == Platform.angular; }
    private boolean at(int i, String text) { return i >= 0 && i < tokens.size() && tokens.get(i).is(text); }
    private String receiver(int i) { return at(i - 1, ".") && i >= 2 ? tokens.get(i - 2).text() : ""; }
    private boolean testFile() {
        return Pattern.compile("(^|/)(__tests__|test|tests|fixtures)(/|$)|Test\\.java$|\\.(spec|test)\\.tsx?$")
                .matcher(file.replace('\\', '/')).find();
    }

    private void secret(int i) {
        Token token = tokens.get(i);
        if (token.literal()) {
            String value = token.text();
            boolean known = KNOWN_KEY.matcher(value).matches();
            String name = i >= 2 && (at(i - 1, "=") || at(i - 1, ":")) ? tokens.get(i - 2).text() : "";
            boolean named = SECRET_NAME.matcher(name).find() && !STOP_NAME.matcher(name).matches()
                    && value.length() >= 8 && value.chars().noneMatch(Character::isWhitespace)
                    && !(value.matches("(?i)^(http|/|\\./).*" ) && !value.contains("@"))
                    && !value.startsWith("pk_") && !REFERENCE.matcher(value).matches();
            if (known || named) emit("SEC-001", testFile() ? Severity.INFO : Severity.HIGH, i, i,
                    "В исходном коде обнаружен возможный секрет.",
                    "Вынести секрет в окружение или менеджер секретов; опубликованный секрет перевыпустить.");
        }
        if (frontend() && !token.string() && at(i - 1, ".")
                && token.text().matches("(?i).*(SECRET|PRIVATE|PASSWORD).*")) {
            boolean vite = receiver(i).equals("env") && i >= 6 && at(i - 4, "meta") && at(i - 6, "import")
                    && token.text().startsWith("VITE_");
            boolean cra = receiver(i).equals("env") && i >= 4 && at(i - 4, "process")
                    && token.text().startsWith("REACT_APP_");
            if (vite || cra) emit("SEC-001", testFile() ? Severity.INFO : Severity.HIGH, i, i,
                    "Секрет из окружения попадает в публичный браузерный бандл.", "Использовать секрет только на сервере.");
        }
        if (frontend() && Set.of("localStorage", "sessionStorage").contains(token.text()) && at(i + 1, "[")
                && i + 4 < tokens.size() && tokens.get(i + 2).literal() && at(i + 3, "]") && at(i + 4, "=")
                && TOKEN_NAME.matcher(tokens.get(i + 2).text()).find()) tokenStorage(i, i + 4);
    }

    private void storage(int i, int end, List<List<Token>> args) {
        if (at(i, "setItem") && Set.of("localStorage", "sessionStorage").contains(receiver(i))
                && args.size() >= 2 && literal(args.getFirst())
                && TOKEN_NAME.matcher(args.getFirst().getFirst().text()).find()) tokenStorage(i, end);
    }

    private void tokenStorage(int start, int end) {
        emit("SEC-001", testFile() ? Severity.INFO : Severity.MEDIUM, start, end,
                "Токен в браузерном хранилище доступен скриптам страницы при XSS.",
                "Хранить сессию в cookie с HttpOnly, Secure и SameSite либо access-токен в памяти.");
    }

    private static boolean literal(List<Token> expression) {
        return expression.size() == 1 && expression.getFirst().literal();
    }

    private static boolean sanitized(List<Token> expression) {
        // Only the complete sanitizer result is trusted, never a sanitizer elsewhere in an expression.
        int open = -1;
        if (expression.size() > 2 && expression.get(0).is("sanitizeHtml") && expression.get(1).is("(")) open = 1;
        if (expression.size() > 4 && expression.get(0).is("DOMPurify") && expression.get(1).is(".")
                && expression.get(2).is("sanitize") && expression.get(3).is("(")) open = 3;
        return open >= 0 && SourceTokens.close(expression, open) == expression.size() - 1;
    }

    private int expressionEnd(int start) {
        int end = start;
        while (end < tokens.size() && !at(end, ";") && !at(end, ",") && !at(end, "}")) {
            if (at(end, "(") || at(end, "[") || at(end, "{")) {
                int close = SourceTokens.close(tokens, end);
                if (close == tokens.size()) break;
                end = close;
            }
            end++;
        }
        return end;
    }

    private void htmlAssignment(int i) {
        boolean property = (at(i, "innerHTML") || at(i, "outerHTML")) && at(i - 1, ".");
        boolean jsx = platform == Platform.react && at(i, "__html") && at(i + 1, ":");
        if ((!property || !at(i + 1, "=")) && !jsx) return;
        if (property && (at(i + 2, "=") || at(i + 2, ">"))) return;
        // __html must belong to the React sink, not an arbitrary object with that key.
        if (jsx && !(i >= 4 && at(i - 1, "{") && at(i - 2, "{") && at(i - 3, "=")
                && at(i - 4, "dangerouslySetInnerHTML"))) return;
        int end = expressionEnd(i + 2);
        if (end > i + 2) html(i, end - 1, tokens.subList(i + 2, end));
    }

    private void htmlCall(int i, int end, List<List<Token>> args) {
        if (args.isEmpty()) return;
        String name = tokens.get(i).text();
        if (platform == Platform.angular && Set.of("bypassSecurityTrustHtml", "bypassSecurityTrustScript",
                "bypassSecurityTrustStyle", "bypassSecurityTrustUrl", "bypassSecurityTrustResourceUrl").contains(name)) {
            html(i, end, args.getFirst());
        } else if (platform == Platform.react && ((name.equals("write") && receiver(i).equals("document"))
                || name.equals("insertAdjacentHTML"))) {
            int index = name.equals("insertAdjacentHTML") ? 1 : 0;
            if (args.size() > index) html(i, end, args.get(index));
        }
    }

    private void html(int start, int end, List<Token> expression) {
        if (!literal(expression) && !sanitized(expression)) emit("SEC-004", Severity.HIGH, start, end,
                "Динамические данные выводятся как HTML в обход экранирования: возможна XSS.",
                "Выводить данные как текст; необходимый HTML очищать DOMPurify.sanitize или sanitizeHtml.");
    }

    private void crypto(int i, int end, List<List<Token>> args) {
        if (args.isEmpty() || !literal(args.getFirst())) return;
        String name = tokens.get(i).text();
        String algorithm = args.getFirst().getFirst().text().toUpperCase(Locale.ROOT);
        String owner = receiver(i);
        boolean digest = platform == Platform.java && owner.equals("MessageDigest") && name.equals("getInstance");
        boolean cipher = platform == Platform.java && owner.equals("Cipher") && name.equals("getInstance");
        boolean nodeHash = platform == Platform.ts_backend && owner.equals("crypto") && Set.of("createHash", "createHmac").contains(name);
        boolean nodeCipher = platform == Platform.ts_backend && owner.equals("crypto") && name.equals("createCipheriv");
        if (!digest && !cipher && !nodeHash && !nodeCipher) return;
        boolean password = passwordInStatement(i, end);
        boolean weak = ((digest || nodeHash) && Set.of("MD5", "SHA1", "SHA-1").contains(algorithm))
                || (cipher && (Set.of("DES", "DESEDE", "RC4", "AES").contains(algorithm)
                    || algorithm.startsWith("DES/") || algorithm.startsWith("DESEDE/") || algorithm.contains("/ECB/")))
                || (nodeCipher && (algorithm.contains("DES") || algorithm.contains("RC4") || algorithm.contains("ECB")));
        boolean fastPassword = password && (digest || nodeHash) && Set.of("SHA256", "SHA512", "SHA-256", "SHA-512").contains(algorithm);
        if (weak || fastPassword) emit("SEC-005", password ? Severity.HIGH : Severity.MEDIUM, i, end,
                fastPassword ? "Быстрая хеш-функция используется для пароля." : "Используется слабый алгоритм хеширования или шифрования.",
                "Для паролей использовать Argon2, bcrypt или scrypt; для шифрования — AES-GCM, для обычных хешей — SHA-256 или SHA-512.");
    }

    private boolean passwordInStatement(int start, int end) {
        int left = start;
        while (left > 0 && !at(left - 1, ";") && !at(left - 1, "{" ) && !at(left - 1, "}")) left--;
        int right = expressionEnd(end + 1);
        for (int j = left; j < right; j++) {
            if (!tokens.get(j).string() && tokens.get(j).text().matches("(?i).*(password|passwd|pwd).*")) return true;
        }
        return false;
    }

    private void evaluation(int i, int end, List<List<Token>> args) {
        if (args.isEmpty()) return;
        String name = tokens.get(i).text();
        boolean global = !at(i - 1, ".") || Set.of("window", "globalThis").contains(receiver(i));
        boolean eval = name.equals("eval") && global;
        boolean function = name.equals("Function") && at(i - 1, "new");
        boolean timer = Set.of("setTimeout", "setInterval").contains(name) && global;
        if (!eval && !function && !timer) return;
        // A callback identifier may be a function; report timers only for explicit string expressions.
        if (timer && !args.getFirst().getFirst().string()) return;
        boolean constant = function ? args.stream().allMatch(SecurityAnalyzer::literal) : literal(args.getFirst());
        emit("SEC-009", constant ? Severity.INFO : Severity.HIGH, i, end,
                "Строка исполняется как код: возможна инъекция.",
                "Использовать JSON.parse для данных и функции обратного вызова для таймеров; не исполнять строки.");
    }

    private int line(int offset) {
        int index = java.util.Arrays.binarySearch(lineStarts, offset);
        return index >= 0 ? index + 1 : -index - 1;
    }

    private void emit(String rule, Severity severity, int start, int end, String message, String recommendation) {
        int first = line(tokens.get(start).start());
        int last = line(Math.max(tokens.get(end).start(), tokens.get(end).end() - 1));
        if (!emitted.add(rule + ":" + tokens.get(start).start() + ":" + tokens.get(end).end())) return;
        int begin = lineStarts[first - 1];
        int finish = first < lineStarts.length ? lineStarts[first] - 1 : source.length();
        String snippet = source.substring(begin, finish).stripTrailing();
        if (snippet.length() > 200) snippet = snippet.substring(0, 199) + "…";
        boolean suppressed = scanned.comments.stream().anyMatch(comment -> {
            int commentLine = line(comment.start());
            return (commentLine == first || commentLine == first - 1)
                    && Pattern.compile("reviewer-ignore:\\s*" + rule + "\\s+[^\\s*/].*").matcher(comment.text()).find();
        });
        findings.add(new SecurityFinding(rule, "Security", severity, 1.0, null, file, first, last,
                snippet, message, recommendation, null, suppressed));
    }
}
