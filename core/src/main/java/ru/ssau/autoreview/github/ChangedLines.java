package ru.ssau.autoreview.github;

import java.util.*;
import java.util.regex.Pattern;

/** Parses and validates unified diff coordinates on the new side. */
final class ChangedLines {
    private static final Pattern HUNK = Pattern.compile("^@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@.*$");

    static List<Integer> parse(String patch, int additions, int deletions) {
        if (patch == null) throw GithubException.unavailable();
        var result = new ArrayList<Integer>();
        int oldLeft = 0, newLeft = 0, line = 0, added = 0, deleted = 0, lastEnd = 0;
        boolean started = false;
        try {
            String[] rows = patch.split("\n", -1);
            for (int i = 0; i < rows.length; i++) {
                String row = rows[i];
                if (i == rows.length - 1 && row.isEmpty()) break;
                var hunk = HUNK.matcher(row);
                if (hunk.matches()) {
                    if (oldLeft != 0 || newLeft != 0) throw GithubException.unavailable();
                    oldLeft = hunk.group(2) == null ? 1 : Integer.parseInt(hunk.group(2));
                    line = Integer.parseInt(hunk.group(3));
                    newLeft = hunk.group(4) == null ? 1 : Integer.parseInt(hunk.group(4));
                    if (newLeft > 0 && (line < 1 || line < lastEnd)) throw GithubException.unavailable();
                    lastEnd = Math.addExact(line, newLeft);
                    started = true;
                } else if (row.equals("\\ No newline at end of file")) {
                    if (!started) throw GithubException.unavailable();
                } else {
                    if (!started || row.isEmpty()) throw GithubException.unavailable();
                    switch (row.charAt(0)) {
                        case '+' -> { if (--newLeft < 0) throw GithubException.unavailable(); result.add(line++); added++; }
                        case '-' -> { if (--oldLeft < 0) throw GithubException.unavailable(); deleted++; }
                        case ' ' -> {
                            if (--oldLeft < 0 || --newLeft < 0) throw GithubException.unavailable();
                            line++;
                        }
                        default -> throw GithubException.unavailable();
                    }
                }
            }
            if (oldLeft != 0 || newLeft != 0 || added != additions || deleted != deletions)
                throw GithubException.unavailable();
            return List.copyOf(result);
        } catch (NumberFormatException | ArithmeticException exception) { throw GithubException.unavailable(); }
    }
}
