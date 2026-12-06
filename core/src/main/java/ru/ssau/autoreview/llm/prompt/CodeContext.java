package ru.ssau.autoreview.llm.prompt;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Фрагмент кода для модели в пределах бюджета токенов (NFR-13). Берётся наименьший охватывающий блок в фигурных
 * скобках (обычно метод), который помещается в бюджет; если не помещается даже он — строки вокруг замечания.
 * Сигнатуры методов файла добавляются в контекст, пока хватает бюджета.
 */
public final class CodeContext {
    /** Грубая оценка: 1 токен ≈ 3 символа для кода и русского текста. Завышение безопасно. */
    public static int tokens(String text) {
        return (text.length() + 2) / 3;
    }

    private static final Pattern SIGNATURE = Pattern.compile(
            "^\\s*(?:@\\w+(?:\\([^)]*\\))?\\s+)*(?:(?:public|private|protected|static|final|abstract|synchronized|async|export|default|override|readonly)\\s+)*"
                    + "(?:function\\s+[\\w$]+|[\\w$<>\\[\\],.? ]+\\s+[\\w$]+|[\\w$]+)\\s*\\([^;]*\\)\\s*(?::\\s*[^{;=]+)?(?:throws [\\w., ]+)?\\s*\\{\\s*$");
    private static final java.util.Set<String> NOT_METHODS = java.util.Set.of("if", "for", "while", "switch", "catch", "synchronized", "return", "else", "do", "try");

    /**
     * @param text      код фрагмента
     * @param firstLine номер первой строки фрагмента в файле (с 1)
     * @param lastLine  номер последней строки
     * @param truncated фрагмент обрезан до строк вокруг замечания
     * @param signatures сигнатуры других методов файла
     */
    public record Fragment(String text, int firstLine, int lastLine, boolean truncated, List<String> signatures) {}

    public Fragment extract(String source, int lineStart, int lineEnd, int maxTokens) {
        String[] lines = source.split("\n", -1);
        int n = lines.length;
        int from = clamp(lineStart, n);
        int to = Math.max(from, clamp(lineEnd, n));
        int[] block = enclosing(lines, from, to, maxTokens);
        boolean truncated = block == null;
        if (truncated) block = around(lines, from, to, maxTokens);
        else {
            // Аннотации и декораторы над объявлением (@GetMapping, @Component) важны для вывода модели.
            while (block[0] > 1 && lines[block[0] - 2].strip().startsWith("@")
                    && tokens(join(lines, block[0] - 1, block[1])) <= maxTokens) block[0]--;
        }
        String text = join(lines, block[0], block[1]);
        var signatures = new ArrayList<String>();
        int budget = maxTokens - tokens(text);
        for (int i = 1; i <= n; i++) {
            if (i >= block[0] && i <= block[1]) continue;
            String line = lines[i - 1];
            if (!SIGNATURE.matcher(line).matches()) continue;
            String first = line.trim().split("[\\s(]")[0];
            if (NOT_METHODS.contains(first)) continue;
            String signature = line.strip().replaceAll("\\s*\\{$", "");
            if (tokens(signature) + 1 > budget) break;
            budget -= tokens(signature) + 1;
            signatures.add(signature);
        }
        return new Fragment(text, block[0], block[1], truncated, List.copyOf(signatures));
    }

    /**
     * Наименьший блок {…}, вмещающий строки замечания и бюджет. Предпочтение — блоку, который начинается строкой
     * объявления метода или функции; иначе наименьший подходящий блок (например, тело if).
     */
    private static int[] enclosing(String[] lines, int from, int to, int maxTokens) {
        int[] best = null;
        for (int start = from; start >= 1; start--) {
            if (stripStrings(lines[start - 1]).indexOf('{') < 0) continue;
            int end = close(lines, start);
            if (end < to) continue; // блок закрывается раньше замечания: не охватывает его
            if (tokens(join(lines, start, end)) > maxTokens) break; // охватывающие блоки выше только больше
            if (best == null) best = new int[] {start, end};
            if (looksLikeDeclaration(lines[start - 1])) return new int[] {start, end};
        }
        return best;
    }

    private static boolean looksLikeDeclaration(String line) {
        if (!SIGNATURE.matcher(line).matches()) return false;
        return !NOT_METHODS.contains(line.trim().split("[\\s(]")[0]);
    }

    /** Строка (с 1), на которой закрывается блок, открытый последней { строки start; -1, если не закрывается. */
    public static int blockEnd(String[] lines, int start) {
        return close(lines, start);
    }

    private static int close(String[] lines, int start) {
        int depth = 0;
        boolean opened = false;
        for (int i = start; i <= lines.length; i++) {
            String code = stripStrings(lines[i - 1]);
            // Блок открывает последняя { строки: «} else {», «function A({ c }) {» — скобки до неё не считаются.
            if (i == start) code = code.substring(code.lastIndexOf('{'));
            for (char c : code.toCharArray()) {
                if (c == '{') { depth++; opened = true; }
                if (c == '}') depth--;
                if (opened && depth == 0) return i;
            }
        }
        return -1;
    }

    private static String stripStrings(String line) {
        String code = line.replaceAll("\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|`(?:\\\\.|[^`\\\\])*`", "\"\"");
        int comment = code.indexOf("//");
        return comment >= 0 ? code.substring(0, comment) : code;
    }

    private static int[] around(String[] lines, int from, int to, int maxTokens) {
        int start = from;
        int end = to;
        // Если сами строки замечания не помещаются, обрезаем их конец.
        while (end > start && tokens(join(lines, start, end)) > maxTokens) end--;
        boolean grew = true;
        while (grew) {
            grew = false;
            if (start > 1 && tokens(join(lines, start - 1, end)) <= maxTokens) { start--; grew = true; }
            if (end < lines.length && tokens(join(lines, start, end + 1)) <= maxTokens) { end++; grew = true; }
        }
        return new int[] {start, end};
    }

    private static String join(String[] lines, int from, int to) {
        return String.join("\n", java.util.Arrays.copyOfRange(lines, from - 1, to));
    }

    private static int clamp(int line, int n) {
        return Math.max(1, Math.min(line, n));
    }
}
