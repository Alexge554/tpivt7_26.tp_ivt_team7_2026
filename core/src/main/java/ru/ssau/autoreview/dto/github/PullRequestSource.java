package ru.ssau.autoreview.dto.github;

import java.util.List;
import ru.ssau.autoreview.entity.enums.Platform;

public record PullRequestSource(String path, String head_sha, String blob_sha, long size_bytes,
        Platform platform, String source, List<Integer> changed_lines) {}
