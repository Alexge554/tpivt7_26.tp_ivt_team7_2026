package ru.ssau.autoreview.analysis;

import java.util.ArrayList;
import java.util.List;

/** Small lexical scanner, not a language parser. Offsets always refer to the original text. */
final class SourceTokens {
    record Token(String text, int start, int end, boolean string, boolean template) {
        boolean is(String value) { return !string && text.equals(value); }
        boolean literal() { return string && !template; }
    }
    record Comment(String text, int start) {}
    final List<Token> tokens = new ArrayList<>();
    final List<Comment> comments = new ArrayList<>();

    SourceTokens(String source) {
        int i = 0;
        while (i < source.length()) {
            char ch = source.charAt(i);
            if (Character.isWhitespace(ch)) { i++; continue; }
            int start = i;
            if (source.startsWith("//", i) || source.startsWith("/*", i)) {
                boolean block = source.startsWith("/*", i);
                int end = source.indexOf(block ? "*/" : "\n", i + 2);
                i = end < 0 ? source.length() : end + (block ? 2 : 0);
                comments.add(new Comment(source.substring(start, i), start));
            } else if (ch == '\"' || ch == '\'' || ch == '`') {
                boolean textBlock = source.startsWith("\"\"\"", i);
                int width = textBlock ? 3 : 1;
                String close = textBlock ? "\"\"\"" : String.valueOf(ch);
                i += width;
                StringBuilder value = new StringBuilder();
                boolean template = false;
                while (i < source.length() && !source.startsWith(close, i)) {
                    if (source.charAt(i) == '\\' && i + 1 < source.length()) {
                        char escaped = source.charAt(i + 1);
                        value.append(switch (escaped) { case 'n' -> '\n'; case 'r' -> '\r'; case 't' -> '\t'; default -> escaped; });
                        i += 2;
                    } else {
                        if (ch == '`' && source.startsWith("${", i)) template = true;
                        value.append(source.charAt(i++));
                    }
                }
                boolean terminated = i < source.length();
                i = Math.min(source.length(), i + width);
                if (terminated) tokens.add(new Token(value.toString(), start, i, true, template));
            } else if (Character.isJavaIdentifierStart(ch)) {
                while (++i < source.length() && Character.isJavaIdentifierPart(source.charAt(i))) { }
                tokens.add(new Token(source.substring(start, i), start, i, false, false));
            } else {
                tokens.add(new Token(String.valueOf(ch), i, ++i, false, false));
            }
        }
    }

    static int close(List<Token> tokens, int open) {
        String opening = tokens.get(open).text();
        String closing = switch (opening) { case "(" -> ")"; case "[" -> "]"; case "{" -> "}"; default -> ""; };
        int depth = 0;
        for (int i = open; i < tokens.size(); i++) {
            if (tokens.get(i).is(opening)) depth++;
            if (tokens.get(i).is(closing) && --depth == 0) return i;
        }
        return tokens.size();
    }

    static List<List<Token>> arguments(List<Token> tokens, int open, int end) {
        List<List<Token>> result = new ArrayList<>();
        int start = open + 1;
        for (int i = start; i < end; i++) {
            if (tokens.get(i).is("(") || tokens.get(i).is("[") || tokens.get(i).is("{")) {
                i = close(tokens, i);
            } else if (tokens.get(i).is(",")) {
                result.add(tokens.subList(start, i));
                start = i + 1;
            }
        }
        if (start < end) result.add(tokens.subList(start, end));
        return result;
    }
}
