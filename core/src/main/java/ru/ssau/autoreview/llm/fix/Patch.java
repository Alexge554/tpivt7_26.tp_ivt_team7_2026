package ru.ssau.autoreview.llm.fix;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Применение замен, предложенных моделью, к копии файла и построение unified diff (FR-35). Код не исполняется
 * (NFR-20): замены — текстовые операции над строками.
 *
 * <p>Модель видела код после маскировки секретов, поэтому фрагменты ищутся в замаскированном тексте, а заменяются
 * строки оригинала. Число строк при маскировке не меняется. Если в новых строках остался замаскированный
 * секрет, патч отклоняется: иначе в файл попала бы заглушка вместо значения. В diff исходные строки показываются
 * замаскированными, чтобы секрет не попал в отчёт (NFR-22).
 */
public final class Patch {
    static final int CONTEXT = 3;
    private static final Pattern MASK = Pattern.compile("\\*\\*\\*[^*\\n]*симв\\.\\*\\*\\*");

    private Patch() {}

    /** Одна замена: {@code find} встречается во фрагменте ровно один раз. */
    public record Edit(String find, String replace) {}

    /**
     * Результат.
     *
     * @param source новый текст файла (оригинал с заменами), с прежними переводами строк
     * @param diff   unified diff для показа пользователю
     */
    public record Result(String source, String diff) {}

    /** Замены не применились; сообщение для пользователя. */
    public static class Failure extends RuntimeException {
        public Failure(String message) {
            super(message);
        }
    }

    private record Block(int first, int last, List<String> lines) {} // строки first..last (с 0) → lines

    /**
     * @param path      путь файла для заголовков diff
     * @param original  исходный текст файла
     * @param masked    тот же текст после маскировки секретов (как его видела модель)
     * @param firstLine первая строка фрагмента, показанного модели (с 1)
     * @param lastLine  последняя строка фрагмента
     */
    public static Result apply(String path, String original, String masked, int firstLine, int lastLine, List<Edit> edits) {
        boolean crlf = original.contains("\r\n");
        String text = original.replace("\r\n", "\n");
        String shown = masked.replace("\r\n", "\n");
        boolean finalNewline = text.endsWith("\n");
        List<String> lines = split(text);
        List<String> maskedLines = split(shown);
        if (lines.size() != maskedLines.size()) throw new Failure("Не удалось сопоставить строки файла.");
        if (edits.isEmpty()) throw new Failure("Модель не предложила изменений.");
        int first = Math.max(1, firstLine);
        int last = Math.min(maskedLines.size(), lastLine);
        if (first > last) throw new Failure("Фрагмент кода не найден.");
        int[] offsets = offsets(maskedLines);
        int regionStart = offsets[first - 1];
        int regionEnd = offsets[last - 1] + maskedLines.get(last - 1).length();
        String body = String.join("\n", maskedLines);

        // Позиции замен в замаскированном тексте.
        var spans = new ArrayList<int[]>(); // {start, end, номер замены}
        for (int i = 0; i < edits.size(); i++) {
            String find = edits.get(i).find().replace("\r\n", "\n");
            if (find.isEmpty()) throw new Failure("Пустой фрагмент для замены.");
            int at = body.indexOf(find, regionStart);
            if (at < 0 || at + find.length() > regionEnd) throw new Failure("Фрагмент для замены не найден в коде.");
            int again = body.indexOf(find, at + 1);
            if (again >= 0 && again + find.length() <= regionEnd) {
                throw new Failure("Фрагмент для замены встречается в коде несколько раз.");
            }
            spans.add(new int[] {at, at + find.length(), i});
        }
        spans.sort(Comparator.comparingInt(span -> span[0]));
        for (int i = 1; i < spans.size(); i++) {
            if (spans.get(i)[0] < spans.get(i - 1)[1]) throw new Failure("Замены пересекаются.");
        }

        // Замены, задевающие одни и те же строки, объединяются в блок.
        var blocks = new ArrayList<Block>();
        int i = 0;
        while (i < spans.size()) {
            int lineFrom = lineOf(offsets, spans.get(i)[0]);
            int lineTo = lineOf(offsets, Math.max(spans.get(i)[0], spans.get(i)[1] - 1));
            int j = i + 1;
            while (j < spans.size() && lineOf(offsets, spans.get(j)[0]) <= lineTo) {
                lineTo = Math.max(lineTo, lineOf(offsets, Math.max(spans.get(j)[0], spans.get(j)[1] - 1)));
                j++;
            }
            int blockStart = offsets[lineFrom];
            String old = body.substring(blockStart, offsets[lineTo] + maskedLines.get(lineTo).length());
            var replaced = new StringBuilder(old);
            for (int k = j - 1; k >= i; k--) {
                int[] span = spans.get(k);
                String replace = edits.get(span[2]).replace().replace("\r\n", "\n");
                replaced.replace(span[0] - blockStart, span[1] - blockStart, replace);
            }
            String updated = replaced.toString();
            if (MASK.matcher(updated).find()) {
                throw new Failure("Исправление затрагивает замаскированный секрет: замените его чтением из конфигурации.");
            }
            List<String> newLines = updated.isEmpty() ? List.of() : Arrays.asList(updated.split("\n", -1));
            blocks.add(new Block(lineFrom, lineTo, newLines));
            i = j;
        }

        var result = new ArrayList<String>();
        int next = 0;
        boolean changed = false;
        for (var block : blocks) {
            result.addAll(lines.subList(next, block.first()));
            result.addAll(block.lines());
            changed |= !block.lines().equals(maskedLines.subList(block.first(), block.last() + 1));
            next = block.last() + 1;
        }
        result.addAll(lines.subList(next, lines.size()));
        if (!changed) throw new Failure("Модель не предложила изменений.");

        String source = String.join("\n", result) + (finalNewline ? "\n" : "");
        if (crlf) source = source.replace("\n", "\r\n");
        return new Result(source, diff(path, maskedLines, blocks));
    }

    private static List<String> split(String text) {
        var lines = new ArrayList<>(Arrays.asList(text.split("\n", -1)));
        if (text.endsWith("\n")) lines.remove(lines.size() - 1);
        return lines;
    }

    private static int[] offsets(List<String> lines) {
        int[] result = new int[lines.size()];
        int offset = 0;
        for (int i = 0; i < lines.size(); i++) {
            result[i] = offset;
            offset += lines.get(i).length() + 1;
        }
        return result;
    }

    private static int lineOf(int[] offsets, int position) {
        int line = Arrays.binarySearch(offsets, position);
        return line >= 0 ? line : -line - 2;
    }

    /** Unified diff: заголовки a/ и b/, по три строки контекста, близкие изменения в одном фрагменте. */
    static String diff(String path, List<String> old, List<Block> blocks) {
        var out = new StringBuilder("--- a/").append(path).append("\n+++ b/").append(path).append('\n');
        int shift = 0; // разница номеров строк нового и старого файла до текущего фрагмента
        int b = 0;
        while (b < blocks.size()) {
            int e = b;
            while (e + 1 < blocks.size() && blocks.get(e + 1).first() - blocks.get(e).last() - 1 <= 2 * CONTEXT) e++;
            int from = Math.max(0, blocks.get(b).first() - CONTEXT);
            int to = Math.min(old.size() - 1, blocks.get(e).last() + CONTEXT);
            var hunk = new StringBuilder();
            int oldCount = 0;
            int newCount = 0;
            int line = from;
            int hunkShift = shift;
            for (int k = b; k <= e; k++) {
                var block = blocks.get(k);
                for (; line < block.first(); line++, oldCount++, newCount++) hunk.append(' ').append(old.get(line)).append('\n');
                for (; line <= block.last(); line++, oldCount++) hunk.append('-').append(old.get(line)).append('\n');
                for (String added : block.lines()) {
                    hunk.append('+').append(added).append('\n');
                    newCount++;
                }
                shift += block.lines().size() - (block.last() - block.first() + 1);
            }
            for (; line <= to; line++, oldCount++, newCount++) hunk.append(' ').append(old.get(line)).append('\n');
            int oldStart = oldCount == 0 ? from : from + 1;
            int newStart = newCount == 0 ? from + hunkShift : from + hunkShift + 1;
            out.append("@@ -").append(oldStart).append(',').append(oldCount)
                    .append(" +").append(newStart).append(',').append(newCount).append(" @@\n").append(hunk);
            b = e + 1;
        }
        return out.toString();
    }
}
