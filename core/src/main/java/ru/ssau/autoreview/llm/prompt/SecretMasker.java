package ru.ssau.autoreview.llm.prompt;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Маскирует секреты перед отправкой кода модели (NFR-22): модель получает тип, первые 4 символа и длину,
 * но не сам секрет. Замена однострочная и не меняет число строк, поэтому номера строк фрагмента сохраняются.
 */
public final class SecretMasker {
    private record Rule(String type, Pattern pattern, int group) {}

    private static final List<Rule> RULES = List.of(
            new Rule("закрытый ключ", Pattern.compile(
                    "-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z ]*PRIVATE KEY-----"), 0),
            new Rule("AWS access key", Pattern.compile("\\b(AKIA[0-9A-Z]{16})\\b"), 1),
            new Rule("GitHub token", Pattern.compile("\\b((?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})"), 1),
            new Rule("Stripe key", Pattern.compile("\\b((?:sk|rk)_(?:live|test)_[A-Za-z0-9]{10,})"), 1),
            new Rule("Slack token", Pattern.compile("\\b(xox[abprs]-[A-Za-z0-9-]{10,})"), 1),
            new Rule("Google API key", Pattern.compile("\\b(AIza[0-9A-Za-z_-]{30,})"), 1),
            new Rule("API key", Pattern.compile("\\b(sk-[A-Za-z0-9_-]{16,})"), 1),
            new Rule("JWT", Pattern.compile("\\b(eyJ[A-Za-z0-9_-]{8,}\\.eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,})"), 1),
            // Присваивание строкового литерала переменной или полю с «секретным» именем: password = "…", apiKey: '…'.
            new Rule("секрет", Pattern.compile(
                    "(?i)\\b[\\w$]*(?:password|passwd|pwd|secret|api[_-]?key|token|private[_-]?key|credential)[\\w$]*"
                            + "\\s*(?:=|:)\\s*[\"'`]([^\"'`\\s]{8,})[\"'`]"), 1));

    /** Результат: текст для модели и число замаскированных значений. */
    public record Masked(String text, int count) {}

    public Masked mask(String source) {
        String text = source;
        int count = 0;
        for (Rule rule : RULES) {
            Matcher matcher = rule.pattern().matcher(text);
            var spans = new ArrayList<int[]>();
            while (matcher.find()) {
                int start = matcher.start(rule.group());
                int end = matcher.end(rule.group());
                if (!text.substring(start, end).startsWith("***")) spans.add(new int[] {start, end});
            }
            if (spans.isEmpty()) continue;
            var result = new StringBuilder(text);
            for (int i = spans.size() - 1; i >= 0; i--) {
                int[] span = spans.get(i);
                result.replace(span[0], span[1], placeholder(rule.type(), text.substring(span[0], span[1])));
            }
            count += spans.size();
            text = result.toString();
        }
        return new Masked(text, count);
    }

    /** Многострочный ключ заменяется с сохранением переводов строк, чтобы не сдвинуть нумерацию. */
    private static String placeholder(String type, String secret) {
        String prefix = secret.length() > 8 ? secret.substring(0, 4) : "";
        String mark = "***" + type + ", " + prefix + (prefix.isEmpty() ? "" : "…, ") + secret.length() + " симв.***";
        long lines = secret.chars().filter(c -> c == '\n').count();
        return lines == 0 ? mark : mark + "\n".repeat((int) lines);
    }
}
