package ru.ssau.autoreview.analysis;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.treesitter.TSNode;
import org.treesitter.TreeSitterTsx;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.entity.enums.RuleCategory;
import ru.ssau.autoreview.entity.enums.Severity;

/** Evaluates intrinsic JSX elements using the source of a single React file. */
public final class AccessibilityAnalyzer {
    private static final TreeSitterTsx TSX = new TreeSitterTsx();
    public static final Set<String> SUPPORTED_RULES = Set.of(
            "A11Y-001", "A11Y-002", "A11Y-003", "A11Y-004", "A11Y-005", "A11Y-006");
    private static final Set<String> NON_INTERACTIVE = Set.of("div", "span", "li", "p", "section", "article",
            "header", "footer", "main", "td", "tr", "img", "label", "ul");
    private static final Set<String> INTERACTIVE_ROLES = Set.of("button", "link", "checkbox", "menuitem",
            "menuitemcheckbox", "menuitemradio", "option", "radio", "switch", "tab", "treeitem",
            "combobox", "slider", "spinbutton", "textbox");
    private static final Set<String> EXEMPT_INPUTS = Set.of("hidden", "submit", "button", "reset", "image");
    private static final Set<String> TEST_DIRS = Set.of("__tests__", "test", "tests", "fixtures");
    private static final Pattern HTML_NAME = Pattern.compile("[a-z][a-z0-9]*");
    private static final Pattern IGNORE = Pattern.compile("reviewer-ignore:[ \\t]*(A11Y-00[1-6])[ \\t]+(?=[^\\s*/])");
    private static final Attribute MISSING = new Attribute(null, "", false, false);

    private final ComplexitySource source;
    private final String[] lines;
    private final String path;
    private final Set<String> enabled;
    private final Set<String> labelledIds = new HashSet<>();
    private final Map<Integer, Set<String>> ignored = new HashMap<>();
    private final List<Match> findings = new ArrayList<>();
    private boolean dynamicLabel;

    private AccessibilityAnalyzer(String path, String text, Set<String> enabled) {
        this.path = path;
        this.source = new ComplexitySource(text);
        this.lines = text.split("\\r?\\n", -1);
        this.enabled = enabled;
    }

    public static boolean supports(String path) {
        var parts = path.toLowerCase(Locale.ROOT).replace('\\', '/').split("/");
        if (parts.length == 0) return false;
        String file = parts[parts.length - 1];
        if (!file.endsWith(".tsx") || file.endsWith(".spec.tsx") || file.endsWith(".test.tsx")
                || file.endsWith(".stories.tsx")) return false;
        for (int i = 0; i < parts.length - 1; i++) {
            if (TEST_DIRS.contains(parts[i])) return false;
        }
        return true;
    }

    public static List<SecurityFinding> analyze(String path, String text, Set<String> enabled) {
        return analyzeWithRanges(path, text, enabled).stream().map(Match::finding).toList();
    }

    /** Для A11Y-004 учитываем изменения внутри элемента, но в отчёте выделяем только открывающий тег. */
    public record Match(SecurityFinding finding, int scopeEndLine) {}

    public static List<Match> analyzeWithRanges(String path, String text, Set<String> enabled) {
        if (enabled.isEmpty() || !supports(path)) return List.of();
        return new AccessibilityAnalyzer(path, text, enabled).analyze();
    }

    private List<Match> analyze() {
        try (var tree = source.parse(TSX)) {
            var tags = new ArrayList<Tag>();
            var pending = new ArrayDeque<TSNode>();
            pending.push(tree.getRootNode());
            while (!pending.isEmpty()) {
                var node = pending.pop();
                if (isOpening(node)) {
                    var tag = tag(node);
                    if (tag != null) {
                        tags.add(tag);
                        if ("label".equals(tag.name())) {
                            var target = tag.attr("htmlFor");
                            if (target.expression()) dynamicLabel = true;
                            else if (target.named()) labelledIds.add(target.value());
                        }
                    }
                } else if ("comment".equals(node.getType())) {
                    String[] commentLines = source.text(node).split("\\r?\\n");
                    int line = source.line(node.getStartByte());
                    for (String comment : commentLines) {
                        var matcher = IGNORE.matcher(comment);
                        while (matcher.find()) ignored.computeIfAbsent(line, key -> new HashSet<>()).add(matcher.group(1));
                        line++;
                    }
                }
                for (int i = node.getNamedChildCount() - 1; i >= 0; i--) {
                    pending.push(node.getNamedChild(i));
                }
            }
            tags.forEach(this::check);
        }
        return List.copyOf(findings);
    }

    private void check(Tag tag) {
        boolean checkName = !tag.hidden() && !tag.spread();
        boolean ariaName = tag.attr("aria-label").named() || tag.attr("aria-labelledby").named();
        boolean hasName = ariaName || tag.attr("title").named();
        boolean onClick = tag.attr("onClick").present();
        boolean keyboard = tag.attr("onKeyDown").present() || tag.attr("onKeyUp").present()
                || tag.attr("onKeyPress").present();
        String role = tag.attr("role").value();
        boolean presentation = role.equals("presentation") || role.equals("none");
        var href = tag.attr("href");
        var tabIndex = tag.attr("tabIndex");
        if (tabIndex.node() == null) tabIndex = tag.attr("tabindex");

        switch (tag.name()) {
            case "img", "area", "input" -> {
                if (checkName && !presentation && !ariaName && !tag.attr("alt").present()
                        && (!tag.name().equals("input") || tag.attr("type").value().equals("image"))) {
                    emit("A11Y-001", tag, Severity.MEDIUM, "У изображения нет текстовой альтернативы.",
                            "Добавьте описательный alt. Для декоративного изображения задайте alt=\"\".");
                }
            }
        }
        if (NON_INTERACTIVE.contains(tag.name()) && onClick && !(tag.hidden() && presentation)) {
            boolean interactiveRole = INTERACTIVE_ROLES.contains(role);
            if (!interactiveRole || !keyboard) {
                String missing = interactiveRole ? " не обрабатывает клавиатуру."
                        : keyboard ? " обрабатывает клавиатуру, но не имеет интерактивной роли."
                        : " реагирует на клик, но не имеет интерактивной роли и обработки клавиатуры.";
                emit("A11Y-002", tag, Severity.MEDIUM, "Элемент <" + tag.name() + ">" + missing,
                        "Используйте кнопку или ссылку. Для пользовательского элемента добавьте роль, фокус и обработку Enter и пробела.");
            }
        }
        if (checkName && !hasName && isFormField(tag) && !labelled(tag)) {
            String placeholder = tag.attr("placeholder").present() ? " Placeholder не заменяет подпись." : "";
            emit("A11Y-003", tag, Severity.MEDIUM, "У поля <" + tag.name() + "> нет подписи." + placeholder,
                    "Свяжите поле с видимым label или задайте aria-label.");
        }
        if (checkName && !hasName && (tag.name().equals("button") || tag.name().equals("a") && href.present())
                && enabled.contains("A11Y-004") && !hasText(tag)) {
            emit("A11Y-004", tag, Severity.MEDIUM, tag.name().equals("button")
                    ? "У кнопки нет доступного имени." : "У ссылки нет доступного имени.",
                    "Добавьте видимый текст, aria-label или отдельный текст для экранного диктора.");
        }
        if (tag.name().equals("a") && onClick && invalidHref(href)
                && !(role.equals("button") && tabIndex.present() && keyboard)) {
            emit("A11Y-005", tag, Severity.LOW, "Ссылка без адреса выполняет действие по клику.",
                    "Используйте кнопку для действия, а ссылку — для перехода по реальному адресу.");
        }
        if (positive(tabIndex)) {
            emit("A11Y-006", tag, tabIndex.node(), tabIndex.node(), Severity.LOW,
                    "Положительный tabIndex меняет естественный порядок перехода по Tab.",
                    "Расположите элементы в нужном порядке. Для включения элемента в порядок фокуса используйте tabIndex={0}.");
        }
    }

    private Tag tag(TSNode opening) {
        TSNode name = opening.getChildByFieldName("name");
        if (name.isNull() || !"identifier".equals(name.getType()) || opening.hasError()) return null;
        String element = source.text(name);
        if (!HTML_NAME.matcher(element).matches()) return null;
        var attributes = new HashMap<String, Attribute>();
        boolean spread = false;
        for (TSNode child : source.namedChildren(opening)) {
            if ("jsx_attribute".equals(child.getType())) {
                attributes.put(source.text(child.getNamedChild(0)), attribute(child));
            } else if ("jsx_expression".equals(child.getType())) {
                spread |= source.namedChildren(child).stream().anyMatch(n -> "spread_element".equals(n.getType()));
            }
        }
        return new Tag(element, name, opening, attributes, spread);
    }

    private Attribute attribute(TSNode node) {
        if (node.getNamedChildCount() < 2) return new Attribute(node, "", true, false);
        TSNode value = node.getNamedChild(1);
        if ("string".equals(value.getType())) {
            String literal = source.text(value);
            return new Attribute(node, literal.length() >= 2 ? literal.substring(1, literal.length() - 1) : "", true, false);
        }
        if (!"jsx_expression".equals(value.getType())) return new Attribute(node, "", true, true);
        for (TSNode expression : source.namedChildren(value)) {
            switch (expression.getType()) {
                case "comment" -> { }
                case "null", "undefined" -> { return new Attribute(node, "", false, false); }
                case "string" -> {
                    String literal = source.text(expression);
                    return new Attribute(node, literal.length() >= 2 ? literal.substring(1, literal.length() - 1) : "", true, false);
                }
                case "true", "false", "number", "unary_expression" ->
                        { return new Attribute(node, source.text(expression), true, false); }
                default -> { return new Attribute(node, "", !source.text(expression).equals("undefined"), true); }
            }
        }
        return new Attribute(node, "", false, false);
    }

    private boolean labelled(Tag tag) {
        var id = tag.attr("id");
        if (id.expression() && dynamicLabel || id.named() && labelledIds.contains(id.value())) return true;
        for (var ancestor = tag.opening().getParent(); !ancestor.isNull(); ancestor = ancestor.getParent()) {
            if ("jsx_element".equals(ancestor.getType())) {
                var opening = ancestor.getChildByFieldName("open_tag");
                if (opening.isNull()) continue;
                TSNode name = opening.getChildByFieldName("name");
                if (!name.isNull() && "label".equals(source.text(name))) return true;
            }
        }
        return false;
    }

    private boolean hasText(Tag tag) {
        if ("jsx_self_closing_element".equals(tag.opening().getType())) return false;
        var pending = new ArrayDeque<>(source.namedChildren(tag.opening().getParent()));
        while (!pending.isEmpty()) {
            TSNode node = pending.pop();
            switch (node.getType()) {
                case "jsx_text", "html_character_reference" -> { if (!source.text(node).isBlank()) return true; }
                case "jsx_expression" -> {
                    if (source.namedChildren(node).stream().anyMatch(n -> !"comment".equals(n.getType()))) return true;
                }
                case "jsx_element", "jsx_self_closing_element" -> {
                    TSNode opening = "jsx_element".equals(node.getType()) ? node.getChildByFieldName("open_tag") : node;
                    if (opening.isNull()) continue;
                    Tag child = tag(opening);
                    if (child != null && child.hidden()) continue;
                    if (child != null && child.name().equals("img") && child.attr("alt").named()) return true;
                    if ("jsx_element".equals(node.getType())) pending.addAll(source.namedChildren(node));
                }
            }
        }
        return false;
    }

    private static boolean isOpening(TSNode node) {
        String type = node.getType();
        return "jsx_opening_element".equals(type) || "jsx_self_closing_element".equals(type);
    }

    private static boolean isFormField(Tag tag) {
        return tag.name().equals("select") || tag.name().equals("textarea")
                || tag.name().equals("input") && !EXEMPT_INPUTS.contains(tag.attr("type").value());
    }

    private static boolean invalidHref(Attribute href) {
        if (!href.present()) return true;
        if (href.expression()) return false;
        String value = href.value().strip().toLowerCase(Locale.ROOT);
        return value.isEmpty() || value.equals("#") || value.startsWith("javascript:");
    }

    private static boolean positive(Attribute tabIndex) {
        if (!tabIndex.present() || tabIndex.expression()) return false;
        try {
            return new BigDecimal(tabIndex.value().strip()).signum() > 0;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    private void emit(String id, Tag tag, Severity severity, String message, String recommendation) {
        emit(id, tag, tag.position(), tag.opening(), severity, message, recommendation);
    }

    private void emit(String id, Tag tag, TSNode start, TSNode end, Severity severity, String message, String recommendation) {
        if (!enabled.contains(id)) return;
        int line = source.line(start.getStartByte());
        int tagLine = source.line(tag.position().getStartByte());
        boolean suppressed = ignored.getOrDefault(tagLine, Set.of()).contains(id)
                || ignored.getOrDefault(tagLine - 1, Set.of()).contains(id);
        String snippet = lines[line - 1].strip();
        if (snippet.codePointCount(0, snippet.length()) > 200) snippet = snippet.substring(0, snippet.offsetByCodePoints(0, 200));
        int endLine = source.line(end.getEndByte() - 1);
        int scopeEndLine = endLine;
        if ("A11Y-004".equals(id) && "jsx_opening_element".equals(tag.opening().getType())) {
            scopeEndLine = source.line(tag.opening().getParent().getEndByte() - 1);
        }
        var finding = new SecurityFinding(id, RuleCategory.Accessibility.name(), severity, 1, null, path, line,
                endLine, snippet, message, recommendation, null, suppressed, null, source.column(start.getStartByte()));
        findings.add(new Match(finding, scopeEndLine));
    }

    private record Attribute(TSNode node, String value, boolean present, boolean expression) {
        boolean named() { return present && (expression || !value.isBlank()); }
    }

    private record Tag(String name, TSNode position, TSNode opening, Map<String, Attribute> attributes, boolean spread) {
        Attribute attr(String name) { return attributes.getOrDefault(name, MISSING); }
        boolean hidden() { return attr("aria-hidden").value().equals("true"); }
    }
}
