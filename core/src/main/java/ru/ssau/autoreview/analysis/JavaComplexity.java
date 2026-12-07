package ru.ssau.autoreview.analysis;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.treesitter.TSNode;
import org.treesitter.TSTree;
import org.treesitter.TreeSitterJava;

final class JavaComplexity {
    private static final TreeSitterJava LANGUAGE = new TreeSitterJava();
    private static final Pattern CONSTANT_NAME = Pattern.compile("[A-Z][A-Z0-9_]*");
    private static final Set<String> METHODS = Set.of(
        "method_declaration", "constructor_declaration", "compact_constructor_declaration");
    private static final Set<String> TYPES = Set.of("class_declaration", "interface_declaration",
        "record_declaration", "enum_declaration", "annotation_type_declaration");
    private static final Set<String> NUMBER_LITERALS = Set.of("binary_integer_literal", "octal_integer_literal",
        "decimal_integer_literal", "hex_integer_literal", "decimal_floating_point_literal", "hex_floating_point_literal");

    private final ComplexitySource source;

    private JavaComplexity(ComplexitySource source) {
        this.source = source;
    }

    static List<ComplexityUnit> analyze(ComplexitySource source) {
        try (TSTree tree = source.parse(LANGUAGE)) {
            return new JavaComplexity(source).collect(tree.getRootNode());
        }
    }

    private List<ComplexityUnit> collect(TSNode root) {
        List<ComplexityUnit> units = new ArrayList<>();
        Deque<TSNode> remaining = new ArrayDeque<>();
        remaining.push(root);
        while (!remaining.isEmpty()) {
            TSNode node = remaining.pop();
            String type = node.getType();
            if (isGenerated(node)) {
                continue;
            }
            if (METHODS.contains(type)) {
                TSNode name = node.getChildByFieldName("name");
                addUnit(units, node, name, node.getChildByFieldName("body"));
            } else if (type.equals("static_initializer")) {
                addUnit(units, node, node.getStartByte(), "<static init>", onlyChild(node));
            } else if (type.equals("block") && isInitializer(node)) {
                addUnit(units, node, node.getStartByte(), "<init>", node);
            } else if (type.equals("field_declaration") || type.equals("constant_declaration")) {
                addFieldLambdas(units, node);
            } else {
                pushChildren(remaining, node);
            }
        }
        return units;
    }

    private static boolean isInitializer(TSNode node) {
        String parentType = node.getParent().getType();
        return parentType.equals("class_body") || parentType.equals("enum_body_declarations");
    }

    private void addFieldLambdas(List<ComplexityUnit> units, TSNode field) {
        for (TSNode declarator : children(field)) {
            if (!is(declarator, "variable_declarator")) {
                continue;
            }
            TSNode value = unwrapParentheses(declarator.getChildByFieldName("value"));
            while (is(value, "cast_expression")) {
                value = unwrapParentheses(value.getChildByFieldName("value"));
            }
            if (is(value, "lambda_expression")) {
                addUnit(units, field, declarator.getChildByFieldName("name"), value.getChildByFieldName("body"));
            }
        }
    }

    private void addUnit(List<ComplexityUnit> units, TSNode declaration, TSNode name, TSNode body) {
        if (present(name)) {
            addUnit(units, declaration, name.getStartByte(), source.text(name), body);
        }
    }

    private void addUnit(List<ComplexityUnit> units, TSNode declaration, int nameStart, String name, TSNode body) {
        if (present(body)) {
            units.add(new ComplexityUnit(name, declaration.getStartByte(), nameStart, body.getEndByte(),
                false, isLookupSwitch(body), countBranches(body)));
        }
    }

    private boolean isGenerated(TSNode node) {
        if (!TYPES.contains(node.getType()) && !METHODS.contains(node.getType())) {
            return false;
        }
        return children(node).stream().filter(child -> is(child, "modifiers"))
            .flatMap(modifiers -> children(modifiers).stream())
            .filter(annotation -> is(annotation, "annotation") || is(annotation, "marker_annotation"))
            .map(annotation -> annotation.getChildByFieldName("name"))
            .map(name -> is(name, "scoped_identifier") ? name.getChildByFieldName("name") : name)
            .anyMatch(name -> present(name) && source.text(name).equals("Generated"));
    }

    private Map<String, Integer> countBranches(TSNode body) {
        Map<String, Integer> counts = new HashMap<>();
        Deque<TSNode> remaining = new ArrayDeque<>();
        remaining.push(body);
        while (!remaining.isEmpty()) {
            TSNode node = remaining.pop();
            if (isGenerated(node)) {
                continue;
            }
            String label = switch (node.getType()) {
                case "if_statement" -> "if";
                case "for_statement", "enhanced_for_statement" -> "for";
                case "while_statement" -> "while";
                case "do_statement" -> "do-while";
                case "switch_label" -> isCase(node) ? "case" : null;
                case "catch_clause" -> "catch";
                case "ternary_expression" -> "?:";
                case "binary_expression" -> isLogical(node) ? "&& и ||" : null;
                default -> null;
            };
            if (label != null) {
                counts.merge(label, 1, Integer::sum);
            }
            pushChildren(remaining, node);
        }
        return counts;
    }

    private static boolean isCase(TSNode label) {
        return is(label.getChild(0), "case");
    }

    private static boolean isLogical(TSNode node) {
        TSNode operator = node.getChildByFieldName("operator");
        return is(operator, "&&") || is(operator, "||");
    }

    private boolean isLookupSwitch(TSNode body) {
        TSNode statement = is(body, "block") || is(body, "constructor_body") ? onlyChild(body) : body;
        if (is(statement, "return_statement")) {
            statement = unwrapParentheses(onlyChild(statement));
        }
        if (!is(statement, "switch_expression")) {
            return false;
        }
        TSNode switchBody = statement.getChildByFieldName("body");
        if (!present(switchBody)) {
            return false;
        }

        boolean hasDefault = false;
        boolean hasCase = false;
        boolean pendingCase = false;
        boolean pendingDefault = false;
        for (TSNode group : children(switchBody)) {
            List<TSNode> parts = children(group);
            List<TSNode> labels = parts.stream().takeWhile(part -> is(part, "switch_label")).toList();
            if (labels.isEmpty() || parts.size() > labels.size() + 1 || labels.stream().anyMatch(this::isGuarded)) {
                return false;
            }
            pendingCase |= labels.stream().anyMatch(JavaComplexity::isCase);
            pendingDefault |= labels.stream().anyMatch(label -> !isCase(label));
            if (parts.size() == labels.size()) {
                if (is(group, "switch_rule")) {
                    return false;
                }
                continue;
            }
            TSNode action = parts.getLast();
            if (is(action, "block")) {
                action = onlyChild(action);
            }
            if (!isLookupAction(action, pendingCase, is(group, "switch_rule"), body)) {
                return false;
            }
            hasCase |= pendingCase;
            hasDefault |= pendingDefault;
            pendingCase = false;
            pendingDefault = false;
        }
        return hasDefault && hasCase && !pendingCase && !pendingDefault;
    }

    private boolean isGuarded(TSNode label) {
        return children(label).stream().anyMatch(child -> is(child, "guard"));
    }

    private boolean isLookupAction(TSNode action, boolean caseAction, boolean arrowRule, TSNode body) {
        if (is(action, "throw_statement")) {
            return !caseAction;
        }
        if (is(action, "return_statement") || is(action, "yield_statement")
            || (arrowRule && is(action, "expression_statement"))) {
            TSNode value = unwrapParentheses(onlyChild(action));
            return present(value) && (!caseAction || isConstant(value, body));
        }
        return false;
    }

    private boolean isConstant(TSNode node, TSNode body) {
        String type = node.getType();
        if (NUMBER_LITERALS.contains(type)) {
            return true;
        }
        return switch (type) {
            case "string_literal" -> children(node).stream().noneMatch(child -> is(child, "string_interpolation"));
            case "character_literal", "true", "false", "null_literal" -> true;
            case "unary_expression" -> isSignedNumber(node);
            case "identifier" -> isConstantReference(node, body, null);
            case "field_access" -> isConstantReference(node.getChildByFieldName("field"), body,
                node.getChildByFieldName("object"));
            default -> false;
        };
    }

    private boolean isConstantReference(TSNode identifier, TSNode body, TSNode qualifier) {
        if (!is(identifier, "identifier")) return false;
        String name = source.text(identifier);
        if (qualifier == null && isParameter(body.getParent(), name)) return false;

        for (TSNode scope = body.getParent(); present(scope); scope = scope.getParent()) {
            if (!is(scope, "class_body") && !is(scope, "interface_body") && !is(scope, "enum_body")) continue;
            TSNode owner = scope.getParent().getChildByFieldName("name");
            if (qualifier != null && !is(qualifier, "this")
                    && !(present(owner) && source.text(owner).equals(source.text(qualifier)))) continue;
            Boolean local = fieldConstant(scope, name);
            if (local != null) return local;
            if (is(qualifier, "this")) return false;
        }
        return isConstantName(identifier) && (qualifier == null || isQualifiedName(qualifier));
    }

    private boolean isParameter(TSNode declaration, String name) {
        TSNode parameters = declaration.getChildByFieldName("parameters");
        if (!present(parameters)) return false;
        if (is(parameters, "identifier")) return source.text(parameters).equals(name);
        return children(parameters).stream().anyMatch(parameter -> {
            TSNode parameterName = parameter.getChildByFieldName("name");
            if (!present(parameterName) && is(parameter, "spread_parameter")) {
                parameterName = children(parameter).stream().filter(child -> is(child, "variable_declarator"))
                    .findFirst().map(child -> child.getChildByFieldName("name")).orElse(null);
            }
            TSNode identifier = is(parameter, "identifier") ? parameter : parameterName;
            return present(identifier) && source.text(identifier).equals(name);
        });
    }

    private Boolean fieldConstant(TSNode scope, String name) {
        for (TSNode member : children(scope)) {
            if (is(member, "enum_body_declarations")) {
                Boolean local = fieldConstant(member, name);
                if (local != null) return local;
            }
            if (is(member, "enum_constant") && hasName(member, name)) {
                return true;
            }
            if (!is(member, "field_declaration") && !is(member, "constant_declaration")) continue;
            for (TSNode declarator : children(member)) {
                if (!is(declarator, "variable_declarator") || !hasName(declarator, name)) continue;
                return is(member, "constant_declaration") || children(member).stream()
                    .filter(child -> is(child, "modifiers"))
                    .anyMatch(modifiers -> hasModifier(modifiers, "static") && hasModifier(modifiers, "final"));
            }
        }
        return null;
    }

    private boolean hasName(TSNode declaration, String name) {
        TSNode identifier = declaration.getChildByFieldName("name");
        return present(identifier) && source.text(identifier).equals(name);
    }

    private static boolean hasModifier(TSNode modifiers, String expected) {
        for (int index = 0; index < modifiers.getChildCount(); index++) {
            if (is(modifiers.getChild(index), expected)) return true;
        }
        return false;
    }

    private static boolean isSignedNumber(TSNode node) {
        TSNode operator = node.getChildByFieldName("operator");
        TSNode operand = node.getChildByFieldName("operand");
        return (is(operator, "+") || is(operator, "-")) && present(operand) && NUMBER_LITERALS.contains(operand.getType());
    }

    private boolean isConstantName(TSNode node) {
        return is(node, "identifier") && CONSTANT_NAME.matcher(source.text(node)).matches();
    }

    private static boolean isQualifiedName(TSNode node) {
        while (is(node, "field_access")) {
            node = node.getChildByFieldName("object");
        }
        return is(node, "identifier");
    }

    private TSNode unwrapParentheses(TSNode node) {
        while (is(node, "parenthesized_expression")) {
            node = onlyChild(node);
        }
        return node;
    }

    private void pushChildren(Deque<TSNode> remaining, TSNode node) {
        List<TSNode> children = children(node);
        for (int i = children.size() - 1; i >= 0; i--) {
            remaining.push(children.get(i));
        }
    }

    private TSNode onlyChild(TSNode node) {
        List<TSNode> children = children(node);
        return children.size() == 1 ? children.getFirst() : null;
    }

    private List<TSNode> children(TSNode node) {
        return source.namedChildren(node).stream()
            .filter(child -> !is(child, "line_comment") && !is(child, "block_comment"))
            .toList();
    }

    private static boolean is(TSNode node, String type) {
        return present(node) && node.getType().equals(type);
    }

    private static boolean present(TSNode node) {
        return node != null && !node.isNull() && !node.isMissing();
    }
}
