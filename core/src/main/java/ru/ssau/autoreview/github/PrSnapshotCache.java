package ru.ssau.autoreview.github;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.UUID;
import ru.ssau.autoreview.dto.github.PullRequestFiles;
import ru.ssau.autoreview.service.ProjectAccessService.RepositoryAccess;

/** Stores recent preview metadata only. All source reads still authorize against GitHub. */
final class PrSnapshotCache {
    private static final long TTL_NANOS = Duration.ofMinutes(15).toNanos();
    private static final int MAX_ENTRIES = 128;
    private static final long MAX_WEIGHT = 500_000;

    private record Entry(String repository, long githubId, PullRequestFiles files, long created, long weight) {}

    private final LinkedHashMap<UUID, Entry> entries = new LinkedHashMap<>();
    private long weight;

    synchronized void put(RepositoryAccess access, PullRequestFiles files) {
        long now = System.nanoTime();
        purgeExpired(now);
        long added = files.files().stream().mapToLong(file -> 16L + file.changed_lines().size()).sum();
        var entry = new Entry(access.repoFullName(), access.githubId(), files, now, added);
        entries.put(files.snapshot_id(), entry);
        weight += added;
        while (entries.size() > MAX_ENTRIES || (entries.size() > 1 && weight > MAX_WEIGHT)) {
            weight -= entries.pollFirstEntry().getValue().weight();
        }
    }

    synchronized PullRequestFiles get(RepositoryAccess access, int number, String head, UUID id) {
        purgeExpired(System.nanoTime());
        var entry = entries.get(id);
        if (entry == null || entry.githubId() != access.githubId()
                || !entry.repository().equals(access.repoFullName()) || entry.files().number() != number
                || !entry.files().head_sha().equals(head)) throw GithubException.snapshotUnavailable();
        return entry.files();
    }

    private void purgeExpired(long now) {
        while (!entries.isEmpty() && now - entries.firstEntry().getValue().created() >= TTL_NANOS) {
            weight -= entries.pollFirstEntry().getValue().weight();
        }
    }
}
