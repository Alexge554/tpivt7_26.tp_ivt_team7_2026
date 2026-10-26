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
            byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
            try {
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
        reply("/repos/acme/repo", 200, "{\"private\":false}");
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
}
