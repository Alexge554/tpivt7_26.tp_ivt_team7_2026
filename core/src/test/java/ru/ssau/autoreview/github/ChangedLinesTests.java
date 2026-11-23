package ru.ssau.autoreview.github;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ChangedLinesTests {
    @Test void selectsAddedLinesAcrossHunksWithoutContextOrRemovedLines() {
        assertEquals(List.of(2, 3, 10), ChangedLines.parse(
                "@@ -1,3 +1,4 @@ method\n context\n-old\n+new\n+extra\n context\n@@ -9 +10 @@\n-old\n+new\n\\ No newline at end of file", 3, 2));
    }
    @Test void handlesCreationDeletionAndEmptyLine() {
        assertEquals(List.of(1, 2), ChangedLines.parse("@@ -0,0 +1,2 @@\n+first\n+\n", 2, 0));
        assertEquals(List.of(), ChangedLines.parse("@@ -1,2 +0,0 @@\n-first\n-second", 0, 2));
    }
    @Test void groupsOnlyConsecutiveNewLinesIntoInclusiveRanges() {
        var ranges = ru.ssau.autoreview.dto.github.ChangedLineRange.fromSortedLines(List.of(2, 3, 10));
        assertEquals(List.of(new ru.ssau.autoreview.dto.github.ChangedLineRange(2, 3),
                new ru.ssau.autoreview.dto.github.ChangedLineRange(10, 10)), ranges);
    }
    @Test void rejectsMissingTruncatedOverlappingOrInvalidPatch() {
        for (String patch : new String[]{null, "", "@@ -1 +1 @@\n-old", "@@ -1 +1 @@\n+new",
                "@@ -0,0 +1 @@\n+x\n@@ -0,0 +1 @@\n+y"}) {
            assertThrows(GithubException.class, () -> ChangedLines.parse(patch, 1, 1));
        }
    }
}
