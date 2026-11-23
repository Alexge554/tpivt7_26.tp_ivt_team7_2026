package ru.ssau.autoreview.dto.github;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.fasterxml.jackson.annotation.JsonProperty;
import ru.ssau.autoreview.entity.enums.Platform;

public record PullRequestFiles(String repo, int number, String title, String state,
        String head_ref, String base_ref, String head_sha, String base_sha, String author,
        Instant updated_at, Totals totals, List<File> files, UUID snapshot_id) {
    public record Totals(int changed, int to_check, Map<String, Integer> skipped) {}
    public record File(String path, String previous_path, String change, int additions, int deletions,
            Long size_bytes, Platform platform, String skip_reason, String blob_sha, List<Integer> changed_lines) {
        @JsonProperty("changed_ranges")
        public List<ChangedLineRange> changedRanges() {
            return ChangedLineRange.fromSortedLines(changed_lines);
        }
    }
}
