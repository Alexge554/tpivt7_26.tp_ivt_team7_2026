package ru.ssau.autoreview.github;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ru.ssau.autoreview.service.ProjectAccessService.RepositoryAccess;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GithubPullRequestClientTests {
    private static final RepositoryAccess ACCESS = new RepositoryAccess("acme/repo", 42, "developer");
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final Map<String, Reply> replies = new ConcurrentHashMap<>();
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<String> authorizations = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private java.util.concurrent.ExecutorService executor;
    private GithubPullRequestClient client;
    private String tokenRequest;
    private String prAfterTree;

    private static final String HEAD = "a".repeat(40), BASE = "b".repeat(40);

    private String snapshot(String source) throws Exception {
        byte[] bytes = source.getBytes(StandardCharsets.UTF_8);
        var digest = java.security.MessageDigest.getInstance("SHA-1");
        digest.update(("blob " + bytes.length + "\0").getBytes(StandardCharsets.US_ASCII));
        String sha = java.util.HexFormat.of().formatHex(digest.digest(bytes));
        reply("/repos/acme/repo/pulls/7", 200, mapper.writeValueAsString(Map.of(
                "state", "open", "draft", true, "title", "Preview", "changed_files", 1,
                "head", Map.of("sha", HEAD, "ref", "feature"), "base", Map.of("sha", BASE, "ref", "main"),
                "user", Map.of("login", "developer"), "updated_at", "2026-11-16T00:00:00Z")));
        reply("/repos/acme/repo/git/trees/" + HEAD + "?recursive=1", 200, mapper.writeValueAsString(Map.of(
                "truncated", false, "tree", List.of(Map.of("path", "src/Main.java", "type", "blob",
                        "mode", "100644", "size", bytes.length, "sha", sha)))));
        reply("/repos/acme/repo/pulls/7/files?per_page=100&page=1", 200, mapper.writeValueAsString(List.of(Map.of(
                "filename", "src/Main.java", "status", "modified", "sha", sha,
                "additions", 1, "deletions", 1, "patch", "@@ -1 +1 @@\n-old\n+" + source.strip()))));
        reply("/repos/acme/repo/git/blobs/" + sha, 200, mapper.writeValueAsString(Map.of(
                "sha", sha, "encoding", "base64", "size", bytes.length,
                "content", java.util.Base64.getEncoder().encodeToString(bytes))));
        return sha;
    }

    @Test void previewsPinnedShaAndLoadsVerifiedSourceWithoutRawUrls() throws Exception {
        String sha = snapshot("class Main {}\r\n");
        var preview = client.files(ACCESS, 7);
        assertEquals(HEAD, preview.head_sha());
        assertEquals(BASE, preview.base_sha());
        assertEquals(1, preview.totals().to_check());
        assertEquals(List.of(1), preview.files().getFirst().changed_lines());
        assertEquals(sha, preview.files().getFirst().blob_sha());
        assertEquals("read", mapper.readTree(tokenRequest).path("permissions").path("contents").asText());
        var source = client.source(ACCESS, 7, HEAD, "src/Main.java");
        assertEquals("class Main {}\r\n", source.source());
        assertEquals(sha, source.blob_sha());
        assertTrue(requests.stream().noneMatch(p -> p.contains("raw.githubusercontent")));
    }

    @Test void rejectsStaleHeadClosedMissingAndOversizedPullRequests() throws Exception {
        snapshot("new\n");
        assertEquals("pull_request_changed", assertThrows(GithubException.class,
                () -> client.source(ACCESS, 7, BASE, "src/Main.java")).code());
        reply("/repos/acme/repo/pulls/7", 200, "{\"state\":\"closed\"}");
        assertEquals(404, assertThrows(GithubException.class, () -> client.files(ACCESS, 7)).status());
        reply("/repos/acme/repo/pulls/7", 404, "{}");
        assertEquals("pull_request_not_found", assertThrows(GithubException.class, () -> client.files(ACCESS, 7)).code());
        reply("/repos/acme/repo/pulls/7", 200, "{\"state\":\"open\",\"head\":{\"sha\":\"" + HEAD
                + "\"},\"base\":{\"sha\":\"" + BASE + "\"},\"changed_files\":3001}");
        assertEquals(413, assertThrows(GithubException.class, () -> client.files(ACCESS, 7)).status());
    }

    @Test void rejectsTruncatedTreeMissingPatchAndBlobTampering() throws Exception {
        String sha = snapshot("new\n");
        reply("/repos/acme/repo/git/blobs/" + sha, 200, mapper.writeValueAsString(Map.of(
                "sha", sha, "encoding", "base64", "size", 4, "content", "YmFkCg==")));
        assertEquals(502, assertThrows(GithubException.class,
                () -> client.source(ACCESS, 7, HEAD, "src/Main.java")).status());
        reply("/repos/acme/repo/pulls/7/files?per_page=100&page=1", 200, mapper.writeValueAsString(List.of(Map.of(
                "filename", "src/Main.java", "status", "modified", "sha", sha, "additions", 1, "deletions", 1))));
        assertEquals(502, assertThrows(GithubException.class, () -> client.files(ACCESS, 7)).status());
        reply("/repos/acme/repo/git/trees/" + HEAD + "?recursive=1", 200, "{\"truncated\":true,\"tree\":[]}");
        assertEquals(502, assertThrows(GithubException.class, () -> client.files(ACCESS, 7)).status());
    }

    @Test void skipsRemovedDeclarationsServiceFilesPureRenamesAndLargeFiles() throws Exception {
        String sha = snapshot("new\n");
        var paths = List.of("old.java", "src/types.d.ts", "package.json", "node_modules/A.java", "Large.java", "Renamed.java", "readme.md");
        var tree = new ArrayList<Object>();
        var rows = new ArrayList<Object>();
        for (String path : paths) {
            tree.add(Map.of("path", path, "type", "blob", "mode", "100644", "size", path.equals("Large.java") ? 1048577 : 4, "sha", sha));
            rows.add(Map.of("filename", path, "status", path.equals("old.java") ? "removed" : path.equals("Renamed.java") ? "renamed" : "modified",
                    "sha", sha, "additions", path.equals("Renamed.java") ? 0 : 1, "deletions", 0));
        }
        var pr = mapper.readTree(replies.get("/repos/acme/repo/pulls/7").body());
        ((com.fasterxml.jackson.databind.node.ObjectNode) pr).put("changed_files", paths.size());
        reply("/repos/acme/repo/pulls/7", 200, mapper.writeValueAsString(pr));
        reply("/repos/acme/repo/git/trees/" + HEAD + "?recursive=1", 200, mapper.writeValueAsString(Map.of("truncated", false, "tree", tree)));
        reply("/repos/acme/repo/pulls/7/files?per_page=100&page=1", 200, mapper.writeValueAsString(rows));
        var result = client.files(ACCESS, 7);
        assertEquals(0, result.totals().to_check());
        assertEquals(List.of("removed", "declaration_file", "service_file", "excluded", "file_too_large", "no_changes", "not_java_ts"),
                result.files().stream().map(f -> f.skip_reason()).toList());
    }

    @Test void detectsHeadMovementWhileReadingFiles() throws Exception {
        snapshot("new\n");
        var updated = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(replies.get("/repos/acme/repo/pulls/7").body());
        ((com.fasterxml.jackson.databind.node.ObjectNode) updated.path("head")).put("sha", "c".repeat(40));
        prAfterTree = mapper.writeValueAsString(updated);
        assertEquals("pull_request_changed", assertThrows(GithubException.class, () -> client.files(ACCESS, 7)).code());
    }

    @Test void readsAllPagesAndAcceptsExactlyOneMegabyte() throws Exception {
        String sha = snapshot("new\n");
        var entries = new ArrayList<Object>();
        var first = new ArrayList<Object>();
        Object last = null;
        for (int i = 0; i < 101; i++) {
            String path = "src/File" + i + ".java";
            entries.add(Map.of("path", path, "type", "blob", "mode", "100644", "size", 1048576, "sha", sha));
            Object row = Map.of("filename", path, "status", "modified", "sha", sha,
                    "additions", 1, "deletions", 1, "patch", "@@ -1 +1 @@\n-old\n+new");
            if (i < 100) first.add(row); else last = row;
        }
        var pr = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(replies.get("/repos/acme/repo/pulls/7").body());
        pr.put("changed_files", 101);
        reply("/repos/acme/repo/pulls/7", 200, mapper.writeValueAsString(pr));
        reply("/repos/acme/repo/git/trees/" + HEAD + "?recursive=1", 200, mapper.writeValueAsString(Map.of("truncated", false, "tree", entries)));
        reply("/repos/acme/repo/pulls/7/files?per_page=100&page=1", 200, mapper.writeValueAsString(first));
        reply("/repos/acme/repo/pulls/7/files?per_page=100&page=2", 200, mapper.writeValueAsString(List.of(last)));
        assertEquals(101, client.files(ACCESS, 7).totals().to_check());
        assertTrue(requests.contains("GET /repos/acme/repo/pulls/7/files?per_page=100&page=2"));
    }

    @Test void sourceRejectsUnsupportedEncodingAndPathOutsidePullRequest() throws Exception {
        String sha = snapshot("new\n");
        assertEquals(404, assertThrows(GithubException.class,
                () -> client.source(ACCESS, 7, HEAD, "../secret.java")).status());
        byte[] invalid = {(byte) 0xff, 0, 0, 0};
        var digest = java.security.MessageDigest.getInstance("SHA-1");
        digest.update("blob 4\0".getBytes(StandardCharsets.US_ASCII));
        String badSha = java.util.HexFormat.of().formatHex(digest.digest(invalid));
        for (String path : List.of("/repos/acme/repo/git/trees/" + HEAD + "?recursive=1", "/repos/acme/repo/pulls/7/files?per_page=100&page=1")) {
            reply(path, 200, replies.get(path).body().replace(sha, badSha));
        }
        reply("/repos/acme/repo/git/blobs/" + badSha, 200, mapper.writeValueAsString(Map.of("sha", badSha,
                "encoding", "base64", "size", 4, "content", java.util.Base64.getEncoder().encodeToString(invalid))));
        assertThrows(IllegalArgumentException.class, () -> client.source(ACCESS, 7, HEAD, "src/Main.java"));
    }

    @Test void typescriptUsesNearestPackageManifestFromPinnedTree() throws Exception {
        snapshot("new\n");
        String treePath = "/repos/acme/repo/git/trees/" + HEAD + "?recursive=1";
        var treeNode = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(replies.get(treePath).body()
                .replace("src/Main.java", "web/src/main.ts"));
        var entries = (com.fasterxml.jackson.databind.node.ArrayNode) treeNode.path("tree");
        for (var manifest : Map.of("package.json", "{\"dependencies\":{\"react\":\"1\"}}",
                "web/package.json", "{\"dependencies\":{\"@angular/core\":\"1\"}}").entrySet()) {
            byte[] bytes = manifest.getValue().getBytes(StandardCharsets.UTF_8);
            var digest = java.security.MessageDigest.getInstance("SHA-1");
            digest.update(("blob " + bytes.length + "\0").getBytes(StandardCharsets.US_ASCII));
            String sha = java.util.HexFormat.of().formatHex(digest.digest(bytes));
            entries.add(mapper.valueToTree(Map.of("path", manifest.getKey(), "type", "blob", "mode", "100644", "size", bytes.length, "sha", sha)));
            reply("/repos/acme/repo/git/blobs/" + sha, 200, mapper.writeValueAsString(Map.of("sha", sha,
                    "size", bytes.length, "encoding", "base64", "content", java.util.Base64.getEncoder().encodeToString(bytes))));
        }
        reply(treePath, 200, mapper.writeValueAsString(treeNode));
        String page = "/repos/acme/repo/pulls/7/files?per_page=100&page=1";
        reply(page, 200, replies.get(page).body().replace("src/Main.java", "web/src/main.ts"));
        assertEquals(ru.ssau.autoreview.entity.enums.Platform.angular, client.files(ACCESS, 7).files().getFirst().platform());
    }

    @Test void savedSnapshotUsesOriginalDiffWhenHeadAndBaseMove() throws Exception {
        String sha = snapshot("new\n");
        var original = client.files(ACCESS, 7);
        assertEquals(List.of(new ru.ssau.autoreview.dto.github.ChangedLineRange(1, 1)),
                original.files().getFirst().changedRanges());
        String pull = "/repos/acme/repo/pulls/7";
        reply(pull, 200, replies.get(pull).body().replace(HEAD, "c".repeat(40)).replace(BASE, "d".repeat(40)));
        requests.clear();
        var source = client.source(ACCESS, 7, HEAD, "src/Main.java", original.snapshot_id());
        assertEquals(HEAD, source.head_sha());
        assertEquals(BASE, source.base_sha());
        assertEquals("new\n", source.source());
        assertEquals(List.of(1), source.changed_lines());
        assertTrue(requests.contains("GET /repos/acme/repo/git/blobs/" + sha));
        assertTrue(requests.stream().noneMatch(r -> r.contains("/pulls/7")));

        var foreign = new RepositoryAccess(ACCESS.repoFullName(), 99, "other");
        assertEquals("pull_request_snapshot_unavailable", assertThrows(GithubException.class,
                () -> client.source(foreign, 7, HEAD, "src/Main.java", original.snapshot_id())).code());
        reply("/repos/acme/repo/installation", 404, "{}");
        assertEquals("app_not_installed", assertThrows(GithubException.class,
                () -> client.source(ACCESS, 7, HEAD, "src/Main.java", original.snapshot_id())).code());
    }

    @Test void distinguishesMissingPrFilesFromMissingGitObjects() throws Exception {
        String sha = snapshot("new\n");
        var preview = client.files(ACCESS, 7);
        reply("/repos/acme/repo/git/blobs/" + sha, 404, "{}");
        assertEquals("github_unavailable", assertThrows(GithubException.class,
                () -> client.source(ACCESS, 7, HEAD, "src/Main.java", preview.snapshot_id())).code());
        reply("/repos/acme/repo/pulls/7/files?per_page=100&page=1", 404, "{}");
        assertEquals("pull_request_not_found",
                assertThrows(GithubException.class, () -> client.files(ACCESS, 7)).code());
    }

    private record Reply(int status, String body, boolean slow) {}

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(executor);
        server.createContext("/", exchange -> {
            String target = exchange.getRequestURI().toString();
            requests.add(exchange.getRequestMethod() + " " + target);
            authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
            if (target.endsWith("access_tokens")) {
                tokenRequest = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            }
            Reply reply = replies.getOrDefault(target, new Reply(404, "{}", false));
            if (target.contains("/git/trees/") && prAfterTree != null) {
                replies.put("/repos/acme/repo/pulls/7", new Reply(200, prAfterTree, false));
            }
            byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
            try {
                if (reply.status() == 204) { exchange.sendResponseHeaders(204, -1); return; }
                exchange.sendResponseHeaders(reply.status(), bytes.length);
                if (reply.slow()) {
                    exchange.getResponseBody().write(bytes, 0, 1);
                    exchange.getResponseBody().flush();
                    Thread.sleep(2500);
                    exchange.getResponseBody().write(bytes, 1, bytes.length - 1);
                } else exchange.getResponseBody().write(bytes);
            } catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
            finally { exchange.close(); }
        });
        server.start();
        reply("/repos/acme/repo/installation", 200, "{\"id\":55,\"suspended_at\":null}");
        reply("/app/installations/55/access_tokens", 201, "{\"token\":\"installation-secret\"}");
        // По умолчанию пользователь — владелец публичного репозитория: доступ подтверждается без лишних запросов.
        reply("/repos/acme/repo", 200, "{\"private\":false,\"owner\":{\"id\":42}}");
        reply(page(1), 200, "[]");
        client = client(Duration.ofSeconds(1));
    }

    @AfterEach
    void stop() {
        server.stop(0);
        executor.shutdownNow();
    }

    private GithubPullRequestClient client(Duration timeout) {
        var properties = new GithubProperties("123", "", "", URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                timeout, Duration.ofSeconds(10));
        var auth = mock(GithubAppAuthentication.class);
        when(auth.jwt()).thenReturn("app-jwt");
        return new GithubPullRequestClient(properties, auth, mapper);
    }

    @Test
    void returnsOpenAndDraftSortedByUpdateAndScopesInstallationToken() throws Exception {
        reply(page(1), 200, mapper.writeValueAsString(List.of(
                pull(1, "Старый", false, "open", "2026-10-20T00:00:00Z"),
                pull(2, "Черновик", true, "open", "2026-10-22T00:00:00Z"),
                pull(3, "Закрытый", false, "closed", "2026-10-23T00:00:00Z"))));
        var result = client.list(ACCESS, "");
        assertEquals(List.of(2, 1), result.items().stream().map(item -> item.number()).toList());
        assertEquals("draft", result.items().getFirst().state());
        assertEquals("feature/test", result.items().getFirst().headRef());
        assertEquals(2, result.total());
        assertEquals(List.of("Bearer app-jwt", "Bearer app-jwt", "Bearer installation-secret", "Bearer installation-secret"), authorizations);
        assertEquals("repo", mapper.readTree(tokenRequest).path("repository_names").get(0).asText());
        assertEquals("read", mapper.readTree(tokenRequest).path("permissions").path("pull_requests").asText());
    }

    @Test
    void emptyRepositoryIsSuccessful() {
        assertEquals(0, client.list(ACCESS, "").total());
    }

    @Test
    void searchesTitleBeyondFirstPageIgnoringCase() throws Exception {
        List<Object> first = new ArrayList<>();
        for (int i = 1; i <= 100; i++) first.add(pull(i, "Без совпадения", false, "open", "2026-10-22T00:00:00Z"));
        reply(page(1), 200, mapper.writeValueAsString(first));
        reply(page(2), 200, mapper.writeValueAsString(List.of(pull(128, "Оплата заказа", true, "open", "2026-10-20T00:00:00Z"))));
        assertEquals(128, client.list(ACCESS, "  ОПЛАТА  ").items().getFirst().number());
        assertTrue(requests.contains("GET " + page(2)));
    }

    @Test
    void searchesNumberWithOptionalHashAndCapsDefaultList() throws Exception {
        List<Object> pulls = new ArrayList<>();
        for (int i = 1; i <= 100; i++) pulls.add(pull(i, "Test", false, "open", "2026-10-22T00:00:00Z"));
        reply(page(1), 200, mapper.writeValueAsString(pulls));
        reply(page(2), 200, "[]");
        assertEquals(100, client.list(ACCESS, "").total());
        assertFalse(requests.contains("GET " + page(2)));
        assertEquals(12, client.list(ACCESS, "#12").items().getFirst().number());
    }

    @Test
    void privateRepositoryRequiresMatchingGithubAccount() {
        reply("/repos/acme/repo", 200, "{\"private\":true}");
        reply(COLLABORATOR, 204, "");
        reply("/repos/acme/repo/collaborators/developer/permission", 200,
                "{\"permission\":\"read\",\"user\":{\"id\":42}}");
        assertEquals(0, client.list(ACCESS, "").total());
        reply("/repos/acme/repo/collaborators/developer/permission", 200,
                "{\"permission\":\"admin\",\"user\":{\"id\":99}}");
        requests.clear();
        assertEquals("app_not_installed", assertThrows(GithubException.class, () -> client.list(ACCESS, "")).code());
        assertFalse(requests.contains("GET " + page(1)));
    }

    @Test
    void privateRepositoryRevokedPermissionDoesNotLeakPullRequests() {
        reply("/repos/acme/repo", 200, "{\"private\":true}");
        reply("/repos/acme/repo/collaborators/developer/permission", 200,
                "{\"permission\":\"none\",\"user\":{\"id\":42}}");
        assertEquals(409, assertThrows(GithubException.class, () -> client.list(ACCESS, "")).status());
        assertFalse(requests.contains("GET " + page(1)));
    }

    @Test
    void missingOrSuspendedInstallationIsConflict() {
        reply("/repos/acme/repo/installation", 404, "{}");
        assertEquals(409, assertThrows(GithubException.class, () -> client.list(ACCESS, "")).status());
        reply("/repos/acme/repo/installation", 200, "{\"id\":55,\"suspended_at\":\"2026-10-01T00:00:00Z\"}");
        assertEquals(409, assertThrows(GithubException.class, () -> client.list(ACCESS, "")).status());
    }

    @Test
    void githubRateLimitAndMalformedResponsesBecomeBadGateway() {
        reply(page(1), 403, "{\"message\":\"secret upstream error\"}");
        var error = assertThrows(GithubException.class, () -> client.list(ACCESS, ""));
        assertEquals(502, error.status());
        assertFalse(error.getMessage().contains("secret"));
        reply(page(1), 200, "not json");
        assertEquals("github_unavailable", assertThrows(GithubException.class, () -> client.list(ACCESS, "")).code());
    }

    @Test
    void timeoutIncludesSlowResponseBody() {
        replies.put(page(1), new Reply(200, "[]", true));
        long start = System.nanoTime();
        assertEquals(502, assertThrows(GithubException.class, () -> client.list(ACCESS, "")).status());
        assertTrue(Duration.ofNanos(System.nanoTime() - start).compareTo(Duration.ofSeconds(3)) < 0);
    }

    private void reply(String target, int status, String body) { replies.put(target, new Reply(status, body, false)); }
    private static String page(int page) {
        return "/repos/acme/repo/pulls?state=open&sort=updated&direction=desc&per_page=100&page=" + page;
    }
    private static Map<String, Object> pull(int number, String title, boolean draft, String state, String updated) {
        return Map.of("number", number, "title", title, "draft", draft, "state", state,
                "head", Map.of("ref", "feature/test"), "base", Map.of("ref", "main"),
                "user", Map.of("login", "developer"), "updated_at", updated);
    }

    private static final String COLLABORATOR = "/repos/acme/repo/collaborators/developer";

    private void teamMember() {
        reply("/repos/acme/repo", 200, "{\"private\":true,\"owner\":{\"id\":7}}");
        reply(COLLABORATOR, 204, "");
        reply(COLLABORATOR + "/permission", 200, "{\"permission\":\"write\",\"user\":{\"id\":42}}");
    }

    @Test
    void foreignPublicRepositoryDoesNotLeakPullRequestsFilesOrSources() throws Exception {
        snapshot("class Main {}\n");
        reply("/repos/acme/repo", 200, "{\"private\":false,\"owner\":{\"id\":7}}");
        // Для публичного репозитория GitHub отдаёт read любому пользователю, но участником он не является.
        reply(COLLABORATOR + "/permission", 200, "{\"permission\":\"read\",\"user\":{\"id\":42}}");
        requests.clear();
        assertEquals("app_not_installed", assertThrows(GithubException.class, () -> client.list(ACCESS, "")).code());
        assertEquals("app_not_installed", assertThrows(GithubException.class, () -> client.files(ACCESS, 7)).code());
        assertEquals("app_not_installed", assertThrows(GithubException.class,
                () -> client.source(ACCESS, 7, HEAD, "src/Main.java")).code());
        assertTrue(requests.stream().noneMatch(r -> r.contains("/pulls") || r.contains("/git/")),
                "данные репозитория не запрашиваются без доступа");
    }

    @Test
    void teamMemberReadsSharedPrivateRepository() throws Exception {
        snapshot("class Main {}\n");
        teamMember();
        assertEquals(1, client.files(ACCESS, 7).totals().to_check());
        assertEquals(0, client.list(ACCESS, "").total());
    }

    @Test
    void revokedAccessOrRemovedAppBlocksPreviouslyCreatedSnapshot() throws Exception {
        snapshot("class Main {}\n");
        teamMember();
        var preview = client.files(ACCESS, 7);

        reply(COLLABORATOR, 404, "{}"); // пользователя убрали из репозитория
        assertEquals("app_not_installed", assertThrows(GithubException.class,
                () -> client.source(ACCESS, 7, HEAD, "src/Main.java", preview.snapshot_id())).code());
        assertEquals("app_not_installed", assertThrows(GithubException.class, () -> client.list(ACCESS, "")).code());

        teamMember();
        reply("/repos/acme/repo/installation", 404, "{}"); // GitHub App удалили из репозитория
        assertEquals("app_not_installed", assertThrows(GithubException.class,
                () -> client.source(ACCESS, 7, HEAD, "src/Main.java", preview.snapshot_id())).code());
    }

    @Test
    void githubFailureDuringAccessCheckIsBadGatewayAndReturnsNoData() {
        reply("/repos/acme/repo", 200, "{\"private\":true,\"owner\":{\"id\":7}}");
        reply(COLLABORATOR, 503, "{}");
        requests.clear();
        var error = assertThrows(GithubException.class, () -> client.list(ACCESS, ""));
        assertEquals(502, error.status());
        assertEquals("github_unavailable", error.code());
        assertFalse(requests.contains("GET " + page(1)));
    }
}
