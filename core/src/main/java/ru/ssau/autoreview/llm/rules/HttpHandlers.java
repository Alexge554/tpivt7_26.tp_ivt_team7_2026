package ru.ssau.autoreview.llm.rules;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.llm.prompt.CodeContext;

/**
 * Лексический поиск обработчиков HTTP для LLM-правил SEC-003 и REL-002: Spring-методы с аннотациями
 * {@code @GetMapping … @RequestMapping} и маршруты Express {@code app.post("/x", …)}. Синтаксического дерева нет,
 * поэтому поиск рассчитан на обычное оформление: аннотации и вызов маршрута на отдельных строках.
 */
public final class HttpHandlers {
    /**
     * Обработчик.
     *
     * @param method        GET, POST, PUT, PATCH, DELETE или ANY
     * @param path          путь маршрута (с префиксом @RequestMapping класса), может быть пустым
     * @param name          имя метода Java или «POST /path» для Express
     * @param line          строка объявления метода или вызова маршрута (с 1) — позиция замечания
     * @param bodyLine      строка, где открывается тело
     * @param endLine       строка закрывающей скобки тела
     * @param externalInput есть данные запроса, которые не ограничены типом (REL-002)
     * @param context       связанные строки файла: аннотации класса, middleware, настройка безопасности, схемы
     */
    public record Handler(String method, String path, String name, int line, int bodyLine, int endLine,
            boolean externalInput, String context) {
        public boolean mutating() {
            return Set.of("POST", "PUT", "PATCH", "DELETE").contains(method);
        }
    }

    private static final Pattern MAPPING = Pattern.compile("^\\s*@(Get|Post|Put|Patch|Delete|Request)Mapping\\b(.*)$");
    private static final Pattern STRING = Pattern.compile("\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern REQUEST_METHOD = Pattern.compile("RequestMethod\\.(GET|POST|PUT|PATCH|DELETE)");
    private static final Pattern METHOD_NAME = Pattern.compile("([\\w$]+)\\s*\\(");
    private static final Pattern SAFE_PARAM = Pattern.compile(
            "@(RequestParam|PathVariable|RequestHeader|CookieValue)(?:\\([^)]*\\))?\\s+(?:final\\s+)?([\\w.<>\\[\\]]+)\\s+[\\w$]+");
    private static final Set<String> SAFE_TYPES = Set.of("long", "Long", "int", "Integer", "short", "Short", "boolean",
            "Boolean", "UUID", "java.util.UUID", "double", "Double", "float", "Float");
    private static final Pattern JAVA_SECURITY = Pattern.compile(
            "@(PreAuthorize|PostAuthorize|Secured|RolesAllowed|PermitAll|DenyAll)\\b|SecurityFilterChain|authorizeHttpRequests"
                    + "|requestMatchers|permitAll\\(|authenticated\\(|hasRole\\(|hasAuthority\\(|@AuthenticationPrincipal");
    private static final Pattern ROUTE = Pattern.compile(
            "\\b([\\w$]*(?:app|router|Router|server|api))\\.(get|post|put|patch|delete|all)\\s*\\(\\s*(['\"`])([^'\"`]*)\\3",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern TS_CONTEXT = Pattern.compile(
            "\\b[\\w$]*(?:app|router|Router)\\.use\\s*\\(|z\\.object\\(|Joi\\.object\\(|checkSchema\\(|\\bbody\\(['\"]|validate\\w*\\(");
    private static final Pattern TS_INPUT = Pattern.compile("\\b(req|request)\\.(body|query|params)\\b|\\{[^}]*\\}\\s*=\\s*(req|request)\\.(body|query|params)");

    private HttpHandlers() {}

    public static List<Handler> find(String source, Platform platform) {
        String[] lines = source.split("\n", -1);
        if (platform == Platform.java) return java(lines);
        if (platform == Platform.ts_backend) return express(lines);
        return List.of();
    }

    private static List<Handler> java(String[] lines) {
        var result = new ArrayList<Handler>();
        var classContext = new ArrayList<String>();
        String classPrefix = "";
        var security = new ArrayList<String>();
        for (int i = 0; i < lines.length; i++) {
            String trimmed = lines[i].strip();
            if (JAVA_SECURITY.matcher(lines[i]).find() && security.size() < 20) security.add(trimmed);
            if (trimmed.matches("(?:public\\s+|final\\s+|abstract\\s+)*class\\s+\\w+.*")) {
                for (int k = i - 1; k >= 0 && lines[k].strip().startsWith("@"); k--) {
                    classContext.add(0, lines[k].strip());
                    var mapping = MAPPING.matcher(lines[k]);
                    if (mapping.find() && mapping.group(1).equals("Request")) classPrefix = firstString(mapping.group(2));
                }
            }
        }
        for (int i = 0; i < lines.length; i++) {
            var mapping = MAPPING.matcher(lines[i]);
            if (!mapping.find()) continue;
            if (i > 0 && isClassAnnotation(lines, i)) continue;
            String kind = mapping.group(1);
            String annotation = mapping.group(2);
            String method = kind.equals("Request") ? requestMethod(annotation) : kind.toUpperCase(Locale.ROOT);
            int start = i;
            while (start > 0 && lines[start - 1].strip().startsWith("@")) start--;
            int decl = i + 1;
            while (decl < lines.length && lines[decl].strip().startsWith("@")) decl++;
            if (decl >= lines.length) continue;
            var signature = new StringBuilder();
            int body = decl;
            while (body < lines.length && lines[body].indexOf('{') < 0 && !lines[body].contains(";")) {
                signature.append(lines[body]).append(' ');
                body++;
            }
            if (body >= lines.length || lines[body].indexOf('{') < 0) continue; // объявление без тела
            signature.append(lines[body]);
            int end = CodeContext.blockEnd(lines, body + 1);
            if (end < 0) continue;
            String sig = signature.toString();
            String name = methodName(sig);
            String params = sig.contains("(") ? sig.substring(sig.indexOf('('), Math.max(sig.indexOf('('), sig.lastIndexOf(')')) + 1) : "";
            var context = new ArrayList<>(classContext);
            for (int k = start; k < decl; k++) context.add(lines[k].strip());
            security.stream().filter(line -> !context.contains(line)).forEach(context::add);
            result.add(new Handler(method, join(classPrefix, firstString(annotation)), name, decl + 1, body + 1, end,
                    javaExternalInput(params), String.join("\n", context)));
        }
        return result;
    }

    /** Аннотация над объявлением класса, а не метода. */
    private static boolean isClassAnnotation(String[] lines, int i) {
        int k = i + 1;
        while (k < lines.length && lines[k].strip().startsWith("@")) k++;
        return k < lines.length && lines[k].strip().matches("(?:public\\s+|final\\s+|abstract\\s+)*class\\s+\\w+.*");
    }

    private static boolean javaExternalInput(String params) {
        if (params.contains("@RequestBody") || params.contains("@ModelAttribute")) return true;
        Matcher matcher = SAFE_PARAM.matcher(params);
        while (matcher.find()) {
            if (!SAFE_TYPES.contains(matcher.group(2))) return true;
        }
        return false;
    }

    private static List<Handler> express(String[] lines) {
        var result = new ArrayList<Handler>();
        var shared = new ArrayList<String>();
        for (String line : lines) {
            if (TS_CONTEXT.matcher(line).find() && shared.size() < 30) shared.add(line.strip());
        }
        for (int i = 0; i < lines.length; i++) {
            var route = ROUTE.matcher(lines[i]);
            if (!route.find()) continue;
            String method = route.group(2).toUpperCase(Locale.ROOT);
            if (method.equals("ALL")) method = "ANY";
            String path = route.group(4);
            int body = i;
            while (body < lines.length && body < i + 5 && lines[body].indexOf('{') < 0) body++;
            if (body >= lines.length || lines[body].indexOf('{') < 0) continue;
            int end = CodeContext.blockEnd(lines, body + 1);
            if (end < 0) continue;
            var text = new StringBuilder();
            for (int k = i; k < end; k++) text.append(lines[k]).append('\n');
            var context = new ArrayList<String>();
            for (int k = i; k <= body; k++) context.add(lines[k].strip()); // строка маршрута с middleware
            shared.stream().filter(line -> !context.contains(line)).forEach(context::add);
            result.add(new Handler(method, path, method + " " + path, i + 1, body + 1, end,
                    TS_INPUT.matcher(text).find(), String.join("\n", context)));
        }
        return result;
    }

    private static String requestMethod(String annotation) {
        Matcher matcher = REQUEST_METHOD.matcher(annotation);
        return matcher.find() ? matcher.group(1) : "ANY";
    }

    private static String firstString(String text) {
        Matcher matcher = STRING.matcher(text == null ? "" : text);
        return matcher.find() ? matcher.group(1) : "";
    }

    private static String methodName(String signature) {
        Matcher matcher = METHOD_NAME.matcher(signature.replaceAll("@\\w+(\\([^)]*\\))?", " "));
        return matcher.find() ? matcher.group(1) : "handler";
    }

    private static String join(String prefix, String path) {
        if (prefix.isEmpty()) return path;
        if (path.isEmpty()) return prefix;
        return (prefix.endsWith("/") ? prefix.substring(0, prefix.length() - 1) : prefix) + (path.startsWith("/") ? path : "/" + path);
    }
}
