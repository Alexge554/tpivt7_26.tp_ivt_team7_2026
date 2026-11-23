package ru.ssau.autoreview.dto.github;

import java.util.ArrayList;
import java.util.List;

/** Inclusive coordinates in the new version of a file. */
public record ChangedLineRange(int start, int end) {
    public static List<ChangedLineRange> fromSortedLines(List<Integer> lines) {
        if (lines.isEmpty()) return List.of();
        var ranges = new ArrayList<ChangedLineRange>();
        int start = lines.getFirst();
        int end = start;
        for (int i = 1; i < lines.size(); i++) {
            int line = lines.get(i);
            if (line != end + 1) {
                ranges.add(new ChangedLineRange(start, end));
                start = line;
            }
            end = line;
        }
        ranges.add(new ChangedLineRange(start, end));
        return List.copyOf(ranges);
    }
}
