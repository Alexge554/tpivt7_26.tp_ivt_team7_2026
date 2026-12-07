package ru.ssau.autoreview.analysis;

import org.treesitter.TSNode;
import org.treesitter.TSTree;
import org.treesitter.TreeSitterTsx;
import org.treesitter.TreeSitterTypescript;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

final class TypeScriptComplexity {

    private static final TreeSitterTypescript TYPESCRIPT = new TreeSitterTypescript();
    private static final TreeSitterTsx TSX = new TreeSitterTsx();
    private static final Set<String> EXPRESSION_FUNCTIONS = Set.of(
            "arrow_function", "function_expression", "generator_function");
    private static final Set<String> EXPRESSION_WRAPPERS = Set.of(
            "parenthesized_expression", "as_expression", "satisfies_expression");
    private static final Set<String> NON_MODULE_EXPRESSIONS = Set.of("arrow_function", "function_expression",
            "generator_function", "method_definition", "class_body");
    private static final Set<String> REACT_WRAPPERS = Set.of("memo", "forwardRef");
    private static final Set<String> JSX_PREDECESSORS = Set.of("return", "(", "=>", "?", ":", "&&", "||");
    private static final Pattern CONSTANT_NAME = Pattern.compile("[A-Z][A-Z0-9_]*");

    private final ComplexitySource source;
    private final boolean tsx;
    private final List<ComplexityUnit> units = new ArrayList<>();
    private final Set<String> constantNames = new HashSet<>();
    private final Set<String> enumNames = new HashSet<>();
    private final Set<String> mutableNames = new HashSet<>();

    private TypeScriptComplexity(ComplexitySource source, boolean tsx) {
        this.source = source;
        this.tsx = tsx;
    }

    static List<ComplexityUnit> analyze(ComplexitySource source, boolean tsx) {
        TypeScriptComplexity analysis = new TypeScriptComplexity(source, tsx);
        try (TSTree tree = source.parse(tsx ? TSX : TYPESCRIPT)) {
            TSNode root = tree.getRootNode();
            analysis.collectModuleBindings(root);
            analysis.scanStatements(root, true);
        }
        return analysis.units;
    }

    private void collectModuleBindings(TSNode root) {
        for (TSNode node : childrenWithoutComments(root)) {
            TSNode declaration = type(node).equals("export_statement")
                    ? node.getChildByFieldName("declaration") : node;
            switch (type(declaration)) {
                case "lexical_declaration", "variable_declaration" -> {
                    boolean constant = type(declaration.getChild(0)).equals("const");
                    Set<String> bindings = constant ? constantNames : mutableNames;
                    for (TSNode variable : childrenWithoutComments(declaration)) {
                        addIdentifierBinding(variable.getChildByFieldName("name"), bindings);
                    }
                }
                case "enum_declaration" -> addIdentifierBinding(declaration.getChildByFieldName("name"), enumNames);
                default -> {
                }
            }
        }
    }

    private void scanStatements(TSNode container, boolean moduleScope) {
        for (TSNode statement : source.namedChildren(container)) {
            scanStatement(statement, statement.getStartByte(), moduleScope);
        }
    }

    private void scanStatement(TSNode node, int start, boolean moduleScope) {
        switch (type(node)) {
            case "export_statement" -> {
                TSNode declaration = node.getChildByFieldName("declaration");
                if (declaration.isNull()) {
                    TSNode value = unwrap(node.getChildByFieldName("value"));
                    if (type(value).equals("function_expression") || type(value).equals("generator_function")) {
                        TSNode name = value.getChildByFieldName("name");
                        if (name.isNull()) {
                            addUnit(value, "<анонимная функция>", start, value.getStartByte(), false);
                        } else {
                            addNamed(value, name, start, "", moduleScope);
                        }
                    } else {
                        scanExpression(value, moduleScope);
                    }
                } else {
                    scanStatement(declaration, start, moduleScope);
                }
            }
            case "function_declaration", "generator_function_declaration" ->
                    addNamed(node, node.getChildByFieldName("name"), start, "", moduleScope);
            case "class_declaration", "abstract_class_declaration" -> scanClass(node);
            case "lexical_declaration", "variable_declaration" -> {
                if (moduleScope) {
                    scanVariables(node, start);
                }
            }
            case "internal_module", "module" -> {
                TSNode body = node.getChildByFieldName("body");
                if (!body.isNull()) {
                    scanStatements(body, false);
                }
            }
            case "expression_statement" -> {
                for (TSNode expression : childrenWithoutComments(node)) {
                    scanExpression(expression, moduleScope);
                }
            }
            default -> {
            }
        }
    }

    private void scanVariables(TSNode declaration, int start) {
        boolean first = true;
        for (TSNode variable : childrenWithoutComments(declaration)) {
            if (!type(variable).equals("variable_declarator")) {
                continue;
            }
            TSNode name = variable.getChildByFieldName("name");
            TSNode value = unwrap(variable.getChildByFieldName("value"));
            TSNode fn = unwrapReactFunction(value);
            if (isExpressionFunction(fn) && type(name).equals("identifier")) {
                addNamed(fn, name, first ? start : variable.getStartByte(), "", true);
            } else if (type(value).equals("object") && type(name).equals("identifier")) {
                scanObject(value, source.text(name));
            } else {
                scanExpression(value, true);
            }
            first = false;
        }
    }

    private void scanClass(TSNode cls) {
        TSNode body = cls.getChildByFieldName("body");
        if (body.isNull()) {
            return;
        }
        int decoratorStart = -1;
        for (TSNode member : childrenWithoutComments(body)) {
            if (type(member).equals("decorator")) {
                if (decoratorStart < 0) {
                    decoratorStart = member.getStartByte();
                }
                continue;
            }
            int start = decoratorStart >= 0 ? decoratorStart : member.getStartByte();
            switch (type(member)) {
                case "method_definition" -> addNamed(member, member.getChildByFieldName("name"), start, "", false);
                case "public_field_definition" -> addFunctionProperty(member, start, "", "name");
                default -> {
                }
            }
            decoratorStart = -1;
        }
    }

    private void scanObject(TSNode object, String name) {
        String prefix = name + ".";
        for (TSNode property : childrenWithoutComments(object)) {
            switch (type(property)) {
                case "method_definition" ->
                        addNamed(property, property.getChildByFieldName("name"), property.getStartByte(), prefix, false);
                case "pair" -> addFunctionProperty(property, property.getStartByte(), prefix, "key");
                default -> {
                }
            }
        }
    }

    private void addFunctionProperty(TSNode property, int start, String prefix, String nameField) {
        TSNode value = unwrap(property.getChildByFieldName("value"));
        if (isExpressionFunction(value)) {
            addNamed(value, property.getChildByFieldName(nameField), start, prefix, false);
        }
    }

    private void scanExpression(TSNode expression, boolean moduleScope) {
        TSNode node = unwrap(expression);
        switch (type(node)) {
            case "class" -> scanClass(node);
            case "call_expression", "await_expression", "member_expression", "subscript_expression" -> {
                if (moduleScope) {
                    scanCalls(node);
                }
            }
            default -> {
            }
        }
    }

    private void scanCalls(TSNode expression) {
        ArrayDeque<TSNode> pending = new ArrayDeque<>();
        pending.push(expression);
        while (!pending.isEmpty()) {
            TSNode node = pending.pop();
            if (type(node).equals("call_expression")) {
                scanCall(node);
            }
            for (TSNode child : childrenWithoutComments(node)) {
                if (!NON_MODULE_EXPRESSIONS.contains(type(child))) {
                    pending.push(child);
                }
            }
        }
    }

    private void scanCall(TSNode call) {
        TSNode callee = call.getChildByFieldName("function");
        TSNode arguments = call.getChildByFieldName("arguments");
        if (callee.isNull() || arguments.isNull()) {
            return;
        }
        List<TSNode> args = childrenWithoutComments(arguments);
        String name = args.stream().filter(arg -> type(arg).equals("string")).findFirst()
                .map(arg -> source.text(callee) + "(" + source.text(arg) + ")")
                .orElse("<анонимная функция>");
        for (TSNode arg : args) {
            TSNode fn = unwrap(arg);
            if (isExpressionFunction(fn) && fn.getChildByFieldName("name").isNull()) {
                addUnit(fn, name, fn.getStartByte(), fn.getStartByte(), false);
            }
        }
    }

    private TSNode unwrapReactFunction(TSNode expression) {
        TSNode node = expression;
        while (type(node).equals("call_expression")) {
            TSNode callee = node.getChildByFieldName("function");
            if (callee.isNull() || (!REACT_WRAPPERS.contains(source.text(callee)) && !isReactMember(callee))) {
                break;
            }
            TSNode arguments = node.getChildByFieldName("arguments");
            List<TSNode> args = childrenWithoutComments(arguments);
            if (args.isEmpty()) {
                break;
            }
            node = unwrap(args.get(0));
        }
        return node;
    }

    private boolean isReactMember(TSNode node) {
        if (!type(node).equals("member_expression")) {
            return false;
        }
        TSNode object = node.getChildByFieldName("object");
        TSNode property = node.getChildByFieldName("property");
        return !object.isNull() && !property.isNull() && source.text(object).equals("React")
                && REACT_WRAPPERS.contains(source.text(property));
    }

    private void addNamed(TSNode fn, TSNode nameNode, int start, String prefix, boolean componentCandidate) {
        if (!nameNode.isNull() && !nameNode.isMissing()) {
            String name = source.text(nameNode);
            addUnit(fn, prefix + name, start, nameNode.getStartByte(), tsx && componentCandidate && startsUppercase(name));
        }
    }

    private void addUnit(TSNode fn, String name, int start, int nameStart, boolean componentCandidate) {
        TSNode body = fn.getChildByFieldName("body");
        if (body.isNull() || body.isMissing()) {
            return;
        }
        Map<String, Integer> branches = new LinkedHashMap<>();
        boolean component = false;
        ArrayDeque<TSNode> pending = new ArrayDeque<>();
        pending.push(body);
        while (!pending.isEmpty()) {
            TSNode node = pending.pop();
            String branch = switch (type(node)) {
                case "if_statement" -> "if";
                case "for_statement", "for_in_statement" -> "for";
                case "while_statement" -> "while";
                case "do_statement" -> "do-while";
                case "switch_case" -> "case";
                case "catch_clause" -> "catch";
                case "ternary_expression" -> "?:";
                case "binary_expression", "augmented_assignment_expression" -> logicalBranch(node);
                default -> null;
            };
            if (branch != null) {
                branches.merge(branch, 1, Integer::sum);
            }
            if (componentCandidate && !component && isJsxAfterExpressionStart(node)) {
                component = true;
            }
            for (int i = node.getNamedChildCount() - 1; i >= 0; i--) {
                pending.push(node.getNamedChild(i));
            }
        }
        units.add(new ComplexityUnit(name, start, nameStart, body.getEndByte(), component,
                isLookupSwitch(fn, body), branches));
    }

    private static String logicalBranch(TSNode node) {
        return switch (type(node.getChildByFieldName("operator"))) {
            case "&&", "||", "&&=", "||=" -> "&& и ||";
            case "??", "??=" -> "??";
            default -> null;
        };
    }

    private static boolean isJsxAfterExpressionStart(TSNode node) {
        TSNode tag = switch (type(node)) {
            case "jsx_element" -> node.getChildByFieldName("open_tag");
            case "jsx_self_closing_element" -> node;
            default -> null;
        };
        if (tag == null || tag.isNull() || tag.getChildByFieldName("name").isNull()) {
            return false;
        }
        TSNode previous = node.getPrevSibling();
        while (type(previous).equals("comment")) {
            previous = previous.getPrevSibling();
        }
        return JSX_PREDECESSORS.contains(type(previous));
    }

    private boolean isLookupSwitch(TSNode fn, TSNode body) {
        if (!type(body).equals("statement_block")) {
            return false;
        }
        List<TSNode> statements = childrenWithoutComments(body);
        if (statements.size() != 1 || !type(statements.get(0)).equals("switch_statement")) {
            return false;
        }
        TSNode switchBody = statements.get(0).getChildByFieldName("body");
        List<TSNode> cases = childrenWithoutComments(switchBody);
        Set<String> parameters = parameterNames(fn);
        boolean hasDefault = false;
        boolean hasCase = false;
        boolean returnsConstant = false;
        for (int i = cases.size() - 1; i >= 0; i--) {
            TSNode branch = cases.get(i);
            List<TSNode> children = childrenWithoutComments(branch);
            if (type(branch).equals("switch_default")) {
                TSNode statement = singleStatement(children);
                TSNode value = returnValue(statement);
                if (!type(statement).equals("throw_statement") && value == null) {
                    return false;
                }
                hasDefault = true;
                returnsConstant = isConstant(value, parameters);
                continue;
            }
            if (!type(branch).equals("switch_case") || children.isEmpty()) {
                return false;
            }
            hasCase = true;
            List<TSNode> branchStatements = children.subList(1, children.size());
            if (!branchStatements.isEmpty()) {
                returnsConstant = isConstant(returnValue(singleStatement(branchStatements)), parameters);
            }
            if (!returnsConstant) {
                return false;
            }
        }
        return hasDefault && hasCase;
    }

    private Set<String> parameterNames(TSNode fn) {
        Set<String> names = new HashSet<>();
        addIdentifierBinding(fn.getChildByFieldName("parameter"), names);
        for (TSNode parameter : childrenWithoutComments(fn.getChildByFieldName("parameters"))) {
            addIdentifierBinding(parameter.getChildByFieldName("pattern"), names);
        }
        return names;
    }

    private void addIdentifierBinding(TSNode node, Set<String> bindings) {
        if (type(node).equals("identifier")) {
            bindings.add(source.text(node));
        }
    }

    private TSNode singleStatement(List<TSNode> statements) {
        List<TSNode> children = statements;
        while (children.size() == 1 && type(children.get(0)).equals("statement_block")) {
            children = childrenWithoutComments(children.get(0));
        }
        return children.size() == 1 ? children.get(0) : null;
    }

    private TSNode returnValue(TSNode statement) {
        if (type(statement).equals("return_statement")) {
            List<TSNode> values = childrenWithoutComments(statement);
            if (values.size() == 1) {
                return unwrap(values.get(0));
            }
        }
        return null;
    }

    private boolean isConstant(TSNode node, Set<String> parameters) {
        return switch (type(node)) {
            case "number", "string", "true", "false", "null", "undefined", "regex" -> true;
            case "identifier" -> {
                String name = source.text(node);
                yield !parameters.contains(name) && !mutableNames.contains(name)
                        && (constantNames.contains(name) || CONSTANT_NAME.matcher(name).matches());
            }
            case "template_string" -> childrenWithoutComments(node).stream()
                    .noneMatch(child -> type(child).equals("template_substitution"));
            case "member_expression" -> isConstantAccess(node, parameters);
            case "unary_expression" -> {
                String operator = type(node.getChildByFieldName("operator"));
                yield (operator.equals("-") || operator.equals("+"))
                        && type(unwrap(node.getChildByFieldName("argument"))).equals("number");
            }
            default -> false;
        };
    }

    private boolean isConstantAccess(TSNode expression, Set<String> parameters) {
        TSNode node = expression;
        while (type(node).equals("member_expression")) {
            if (!node.getChildByFieldName("optional_chain").isNull()) {
                return false;
            }
            node = node.getChildByFieldName("object");
        }
        if (!type(node).equals("identifier")) {
            return false;
        }
        String name = source.text(node);
        return !parameters.contains(name) && !mutableNames.contains(name)
                && (enumNames.contains(name) || (!constantNames.contains(name) && startsUppercase(name)));
    }

    private static boolean startsUppercase(String name) {
        return !name.isEmpty() && Character.isUpperCase(name.codePointAt(0));
    }

    private TSNode unwrap(TSNode expression) {
        TSNode node = expression;
        while (EXPRESSION_WRAPPERS.contains(type(node))) {
            List<TSNode> children = childrenWithoutComments(node);
            if (children.isEmpty()) {
                break;
            }
            node = children.get(0);
        }
        return node;
    }

    private List<TSNode> childrenWithoutComments(TSNode node) {
        return node == null || node.isNull() ? List.of() : source.namedChildren(node).stream()
                .filter(child -> !type(child).equals("comment"))
                .toList();
    }

    private static boolean isExpressionFunction(TSNode node) {
        return EXPRESSION_FUNCTIONS.contains(type(node));
    }

    private static String type(TSNode node) {
        return node == null || node.isNull() ? "" : node.getType();
    }
}
