package ru.ssau.autoreview.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.security.*;
import java.time.Instant;
import java.util.*;
import ru.ssau.autoreview.dto.github.PullRequestFiles;
import ru.ssau.autoreview.dto.github.PullRequestFiles.File;
import ru.ssau.autoreview.dto.github.PullRequestSource;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.service.ProjectAccessService.RepositoryAccess;

/** One request-scoped snapshot: no shared tokens or mutable state. */
final class GithubPrSnapshot {
    private static final int MAX_FILE = 1024 * 1024;
    private final GithubPullRequestClient client;
    private final ObjectMapper mapper;
    private String repoPath, token;
    private long deadline;
    private Map<String, JsonNode> tree;
    private final Map<String, Platform> platforms = new HashMap<>();

    GithubPrSnapshot(GithubPullRequestClient client, ObjectMapper mapper) {
        this.client = client; this.mapper = mapper;
    }

    PullRequestFiles preview(RepositoryAccess access, int number, String expectedHead) {
        if (number <= 0) throw new IllegalArgumentException("Номер PR должен быть положительным");
        connect(access);
        var pr = pull(number);
        String head = sha(pr.path("head").path("sha"));
        String base = sha(pr.path("base").path("sha"));
        if (expectedHead != null && !expectedHead.equals(head)) throw GithubException.prChanged();
        int count = integer(pr, "changed_files");
        if (count > 3000) throw GithubException.prTooLarge();
        tree = new HashMap<>();
        var listing = get(repoPath + "/git/trees/" + head + "?recursive=1");
        if (!listing.path("truncated").isBoolean() || listing.path("truncated").asBoolean()
                || !listing.path("tree").isArray()) throw GithubException.unavailable();
        for (var entry : listing.path("tree")) {
            if (Set.of("blob", "commit").contains(entry.path("type").asText()))
                tree.put(text(entry, "path"), entry);
        }
        var files = new ArrayList<File>();
        var paths = new HashSet<String>();
        for (int page = 1; files.size() < count; page++) {
            var rows = client.request("GET", repoPath + "/pulls/" + number + "/files?per_page=100&page=" + page,
                    token, null, deadline, GithubException::prNotFound);
            if (!rows.isArray() || rows.size() == 0 || rows.size() > 100) throw GithubException.unavailable();
            for (var row : rows) {
                String path = text(row, "filename");
                if (!paths.add(path)) throw GithubException.prChanged();
                files.add(file(row));
                if (files.size() > 3000) throw GithubException.prTooLarge();
            }
        }
        if (files.size() != count) throw GithubException.prChanged();
        var after = pull(number);
        if (!head.equals(sha(after.path("head").path("sha")))
                || !base.equals(sha(after.path("base").path("sha")))
                || integer(after, "changed_files") != count) throw GithubException.prChanged();
        var skipped = new TreeMap<String, Integer>();
        int toCheck = 0;
        for (var file : files) {
            if (file.skip_reason() == null) toCheck++;
            else skipped.merge(switch (file.skip_reason()) {
                case "file_too_large" -> "too_large";
                case "removed" -> "removed";
                case "not_java_ts" -> "not_java_ts";
                default -> "service";
            }, 1, Integer::sum);
        }
        try {
            return new PullRequestFiles(access.repoFullName(), number, text(pr, "title"),
                    pr.path("draft").asBoolean() ? "draft" : "open", text(pr.path("head"), "ref"),
                    text(pr.path("base"), "ref"), head, base,
                    pr.path("user").isNull() ? "ghost" : text(pr.path("user"), "login"),
                    Instant.parse(text(pr, "updated_at")),
                    new PullRequestFiles.Totals(count, toCheck, Map.copyOf(skipped)), List.copyOf(files), UUID.randomUUID());
        } catch (java.time.DateTimeException exception) { throw GithubException.unavailable(); }
    }

    PullRequestSource source(RepositoryAccess access, int number, String head, String path) {
        if (head == null || !head.matches("[0-9a-f]{40}") || path == null || path.isBlank())
            throw new IllegalArgumentException("Нужны путь файла и полный head_sha");
        return readSource(preview(access, number, head), path);
    }

    PullRequestSource source(RepositoryAccess access, PullRequestFiles snapshot, String path) {
        connect(access);
        return readSource(snapshot, path);
    }

    private void connect(RepositoryAccess access) {
        deadline = client.deadline();
        token = client.token(access, deadline, true);
        repoPath = "/repos/" + access.repoFullName();
    }

    private PullRequestSource readSource(PullRequestFiles snapshot, String path) {
        var file = snapshot.files().stream().filter(f -> f.path().equals(path)).findFirst()
                .orElseThrow(GithubException::prNotFound);
        if (file.skip_reason() != null) throw new IllegalArgumentException("Файл пропущен: " + file.skip_reason());
        String source = blob(file.blob_sha(), file.size_bytes());
        int lines = source.isEmpty() ? 0 : source.split("\n", -1).length - (source.endsWith("\n") ? 1 : 0);
        if (file.changed_lines().stream().anyMatch(n -> n > lines)) throw GithubException.unavailable();
        return new PullRequestSource(path, snapshot.head_sha(), file.blob_sha(), file.size_bytes(),
                file.platform(), source, file.changed_lines(), snapshot.base_sha());
    }

    private File file(JsonNode row) {
        String path = text(row, "filename");
        String status = text(row, "status");
        if (!Set.of("added", "modified", "removed", "renamed", "copied", "changed", "unchanged").contains(status))
            throw GithubException.unavailable();
        String change = Set.of("copied", "changed", "unchanged").contains(status) ? "modified" : status;
        int additions = integer(row, "additions"), deletions = integer(row, "deletions");
        var entry = tree.get(path);
        Long size = null;
        String blob = null;
        if (!status.equals("removed")) {
            if (entry == null) throw GithubException.prChanged();
            blob = sha(entry.path("sha"));
            if (!blob.equals(sha(row.path("sha")))) throw GithubException.prChanged();
            if ("blob".equals(entry.path("type").asText())) size = nonNegativeLong(entry, "size");
        }
        String skip = null;
        Platform platform = null;
        if (status.equals("removed")) skip = "removed";
        else if (Arrays.stream(path.split("/")).anyMatch(Set.of("node_modules", "dist", "build", "target", ".git")::contains)
                || path.endsWith(".min.js")) skip = "excluded";
        else if (Set.of("package.json", "pom.xml", "build.gradle", "build.gradle.kts", "tsconfig.json")
                .contains(path.substring(path.lastIndexOf('/') + 1))) skip = "service_file";
        else if (path.endsWith(".d.ts")) skip = "declaration_file";
        else if (!(path.endsWith(".java") || path.endsWith(".ts") || path.endsWith(".tsx"))) skip = "not_java_ts";
        else if (!"100644".equals(entry.path("mode").asText()) && !"100755".equals(entry.path("mode").asText())) skip = "service_file";
        else if (size > MAX_FILE) skip = "file_too_large";
        else if (additions == 0 && deletions == 0) skip = "no_changes";
        else platform = path.endsWith(".java") ? Platform.java : path.endsWith(".tsx") ? Platform.react : platform(path);
        List<Integer> changed = skip == null ? ChangedLines.parse(row.hasNonNull("patch") ? row.path("patch").asText() : null,
                additions, deletions) : List.of();
        return new File(path, row.path("previous_filename").isTextual() ? row.path("previous_filename").asText() : null,
                change, additions, deletions, size, platform, skip, blob, changed);
    }

    private Platform platform(String path) {
        String dir = path.contains("/") ? path.substring(0, path.lastIndexOf('/') + 1) : "";
        while (true) {
            String manifest = dir + "package.json";
            if (tree.containsKey(manifest)) {
                if (platforms.containsKey(manifest)) return platforms.get(manifest);
                var entry = tree.get(manifest);
                long size = nonNegativeLong(entry, "size");
                if (size > MAX_FILE) throw GithubException.unavailable();
                try {
                    var json = mapper.readTree(blob(sha(entry.path("sha")), size));
                    if (json == null || !json.isObject()) throw GithubException.unavailable();
                    Platform result = Platform.ts_backend;
                    for (String section : List.of("dependencies", "devDependencies", "peerDependencies")) {
                        if (json.path(section).has("@angular/core")) { result = Platform.angular; break; }
                        if (json.path(section).has("react")) result = Platform.react;
                    }
                    platforms.put(manifest, result);
                    return result;
                } catch (java.io.IOException | IllegalArgumentException exception) { throw GithubException.unavailable(); }
            }
            if (dir.isEmpty()) return Platform.ts_backend;
            String parent = dir.substring(0, dir.length() - 1);
            dir = parent.contains("/") ? parent.substring(0, parent.lastIndexOf('/') + 1) : "";
        }
    }

    private String blob(String sha, long size) {
        var node = get(repoPath + "/git/blobs/" + sha);
        if (!sha.equals(sha(node.path("sha"))) || !"base64".equals(node.path("encoding").asText())
                || integer(node, "size") != size || size > MAX_FILE) throw GithubException.unavailable();
        try {
            if (!node.path("content").isTextual()) throw GithubException.unavailable();
            byte[] bytes;
            try {
                bytes = Base64.getDecoder().decode(node.path("content").asText().replace("\n", "").replace("\r", ""));
            } catch (IllegalArgumentException exception) { throw GithubException.unavailable(); }
            if (bytes.length != size) throw GithubException.unavailable();
            var digest = MessageDigest.getInstance("SHA-1");
            digest.update(("blob " + bytes.length + "\0").getBytes(StandardCharsets.US_ASCII));
            if (!HexFormat.of().formatHex(digest.digest(bytes)).equals(sha)) throw GithubException.unavailable();
            String source = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            if (source.indexOf('\0') >= 0) throw new IllegalArgumentException("Файл содержит бинарные данные");
            return source;
        } catch (CharacterCodingException exception) {
            throw new IllegalArgumentException("Кодировка файла не UTF-8");
        } catch (NoSuchAlgorithmException exception) { throw new IllegalStateException(exception); }
        catch (IllegalArgumentException exception) { throw exception; }
    }

    private JsonNode pull(int number) {
        var pr = client.request("GET", repoPath + "/pulls/" + number, token, null, deadline, GithubException::prNotFound);
        if (!"open".equals(pr.path("state").asText())) throw GithubException.prNotFound();
        return pr;
    }
    private JsonNode get(String path) {
        return client.request("GET", path, token, null, deadline, GithubException::unavailable);
    }
    private static String sha(JsonNode node) {
        if (!node.isTextual() || !node.asText().matches("[0-9a-f]{40}")) throw GithubException.unavailable();
        return node.asText();
    }
    private static String text(JsonNode node, String key) {
        if (!node.path(key).isTextual() || node.path(key).asText().isBlank()) throw GithubException.unavailable();
        return node.path(key).asText();
    }
    private static int integer(JsonNode node, String key) {
        var value = node.path(key);
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.asInt() < 0) throw GithubException.unavailable();
        return value.asInt();
    }
    private static long nonNegativeLong(JsonNode node, String key) {
        var value = node.path(key);
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.asLong() < 0)
            throw GithubException.unavailable();
        return value.asLong();
    }
}
