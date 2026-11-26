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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** GitHub подменён локальным HTTP-сервером: сеть и настоящие ключи не нужны. */
class GithubRepositoryClientTests {
    private static final long USER_ID = 42;
    private static final String LOGIN = "developer";
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final Map<String, Reply> replies = new ConcurrentHashMap<>();
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<String> tokenBodies = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private ExecutorService executor;
    private GithubRepositoryClient client;

    private record Reply(int status, String body) {}

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(executor);
        server.createContext("/", exchange -> {
            String target = exchange.getRequestURI().toString();
            requests.add(exchange.getRequestMethod() + " " + target + " " + exchange.getRequestHeaders().getFirst("Authorization"));
            if (target.endsWith("access_tokens")) {
                tokenBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            }
            Reply reply = replies.getOrDefault(target, new Reply(404, "{}"));
            byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
            if (reply.status() == 204) exchange.sendResponseHeaders(204, -1);
            else {
                exchange.sendResponseHeaders(reply.status(), bytes.length);
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.start();
        reply("/app", 200, "{\"html_url\":\"https://github.com/apps/autoreview-team7\"}");
        reply("/app/installations?per_page=100&page=1", 200, "[{\"id\":7,\"suspended_at\":null}]");
        reply("/app/installations/7/access_tokens", 201, "{\"token\":\"installation-secret\"}");
        var properties = new GithubProperties("123", "", "",
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), Duration.ofSeconds(1), Duration.ofSeconds(10));
        var auth = mock(GithubAppAuthentication.class);
        when(auth.jwt()).thenReturn("app-jwt");
        client = new GithubRepositoryClient(new GithubHttp(properties, mapper), auth);
    }

    @AfterEach
    void stop() {
        server.stop(0);
        executor.shutdownNow();
    }

    private void reply(String target, int status, String body) {
        replies.put(target, new Reply(status, body));
    }

    private void repositories(Object... repos) throws Exception {
        reply("/installation/repositories?per_page=100&page=1", 200,
                mapper.writeValueAsString(Map.of("total_count", repos.length, "repositories", List.of(repos))));
    }

    private static Map<String, Object> repo(String fullName, boolean isPrivate, long ownerId) {
        return Map.of("full_name", fullName, "private", isPrivate, "owner", Map.of("id", ownerId, "login", fullName.split("/")[0]));
    }

    /** Пользователь — участник репозитория: GitHub подтверждает collaborator (204) и отдаёт его право. */
    private void permission(String fullName, String permission, long userId) {
        reply("/repos/" + fullName + "/collaborators/" + LOGIN, 204, "");
        onlyPermission(fullName, permission, userId);
    }

    /** Только право без участия: так GitHub отвечает постороннему пользователю для публичного репозитория. */
    private void onlyPermission(String fullName, String permission, long userId) {
        reply("/repos/" + fullName + "/collaborators/" + LOGIN + "/permission", 200,
                "{\"permission\":\"" + permission + "\",\"user\":{\"id\":" + userId + "}}");
    }

    @Test
    void listsOwnAndCollaboratorRepositoriesSortedWithInstallUrl() throws Exception {
        repositories(repo("zeta/own", true, USER_ID), repo("acme/Shop-Backend", true, 1), repo("acme/secret", true, 1));
        permission("acme/Shop-Backend", "write", USER_ID);
        // acme/secret: GitHub отвечает 404 — пользователя нет в репозитории.

        var result = client.available(LOGIN, USER_ID);

        assertEquals(List.of("acme/Shop-Backend", "zeta/own"), result.items().stream().map(item -> item.fullName()).toList());
        assertTrue(result.items().getFirst().privateRepository());
        assertEquals("https://github.com/apps/autoreview-team7/installations/new", result.installUrl());
        assertEquals("read", mapper.readTree(tokenBodies.getFirst()).path("permissions").path("metadata").asText());
        assertTrue(requests.stream().noneMatch(request -> request.contains("zeta/own/collaborators")),
                "владельцу проверка прав не нужна");
        assertTrue(requests.stream().filter(request -> request.startsWith("GET /installation/"))
                .allMatch(request -> request.endsWith("Bearer installation-secret")));
    }

    @Test
    void permissionOfAnotherGithubAccountIsRejected() throws Exception {
        repositories(repo("acme/repo", false, 1));
        permission("acme/repo", "admin", 999);
        assertTrue(client.available(LOGIN, USER_ID).items().isEmpty());
        permission("acme/repo", "none", USER_ID);
        assertTrue(client.available(LOGIN, USER_ID).items().isEmpty());
    }

    @Test
    void suspendedInstallationIsSkippedAndNoInstallationsIsEmptyList() {
        reply("/app/installations?per_page=100&page=1", 200, "[{\"id\":7,\"suspended_at\":\"2026-11-01T00:00:00Z\"}]");
        var result = client.available(LOGIN, USER_ID);
        assertTrue(result.items().isEmpty());
        assertTrue(requests.stream().noneMatch(request -> request.contains("access_tokens")));
        reply("/app/installations?per_page=100&page=1", 200, "[]");
        assertTrue(client.available(LOGIN, USER_ID).items().isEmpty());
    }

    @Test
    void readsNextPageOfRepositories() throws Exception {
        List<Object> first = new ArrayList<>();
        for (int i = 0; i < 100; i++) first.add(repo("acme/r" + i, true, 1));
        reply("/installation/repositories?per_page=100&page=1", 200,
                mapper.writeValueAsString(Map.of("repositories", first)));
        reply("/installation/repositories?per_page=100&page=2", 200,
                mapper.writeValueAsString(Map.of("repositories", List.of(repo("zeta/own", false, USER_ID)))));
        assertEquals(List.of("zeta/own"), client.available(LOGIN, USER_ID).items().stream().map(item -> item.fullName()).toList());
    }

    @Test
    void githubFailureIs502() {
        reply("/app/installations?per_page=100&page=1", 500, "{}");
        assertEquals("github_unavailable", assertThrows(GithubException.class, () -> client.available(LOGIN, USER_ID)).code());
        reply("/app", 200, "{\"html_url\":\"https://evil.example/apps/x\"}");
        assertEquals("github_unavailable", assertThrows(GithubException.class, () -> client.available(LOGIN, USER_ID)).code());
    }

    @Test
    void verifyReturnsCanonicalNameAndScopesTokenToRepository() throws Exception {
        reply("/repos/acme/shop-backend/installation", 200, "{\"id\":7,\"suspended_at\":null}");
        reply("/repos/acme/shop-backend", 200, mapper.writeValueAsString(repo("acme/Shop-Backend", true, 1)));
        permission("acme/Shop-Backend", "read", USER_ID);

        var item = client.verify("acme/shop-backend", LOGIN, USER_ID);

        assertEquals("acme/Shop-Backend", item.fullName());
        var body = mapper.readTree(tokenBodies.getFirst());
        assertEquals("shop-backend", body.path("repository_names").get(0).asText());
    }

    @Test
    void verifyRejectsMissingAppSuspendedAppAndForeignRepository() throws Exception {
        assertEquals("app_not_installed",
                assertThrows(GithubException.class, () -> client.verify("acme/none", LOGIN, USER_ID)).code());

        reply("/repos/acme/repo/installation", 200, "{\"id\":7,\"suspended_at\":\"2026-11-01T00:00:00Z\"}");
        assertEquals("app_not_installed",
                assertThrows(GithubException.class, () -> client.verify("acme/repo", LOGIN, USER_ID)).code());

        reply("/repos/acme/repo/installation", 200, "{\"id\":7,\"suspended_at\":null}");
        reply("/repos/acme/repo", 200, mapper.writeValueAsString(repo("acme/repo", true, 1)));
        assertEquals("app_not_installed",
                assertThrows(GithubException.class, () -> client.verify("acme/repo", LOGIN, USER_ID)).code());

        requests.clear();
        assertEquals("app_not_installed",
                assertThrows(GithubException.class, () -> client.verify("../etc/passwd", LOGIN, USER_ID)).code());
        assertTrue(requests.isEmpty(), "некорректное имя не уходит в GitHub");
    }

    @Test
    void foreignPublicRepositoryIsHiddenWithoutParticipation() throws Exception {
        repositories(repo("stranger/pet-project", false, 7), repo("zeta/own-public", false, USER_ID));
        onlyPermission("stranger/pet-project", "read", USER_ID); // GitHub даёт read всем для публичного репозитория

        var result = client.available(LOGIN, USER_ID);

        assertEquals(List.of("zeta/own-public"), result.items().stream().map(item -> item.fullName()).toList());
        assertTrue(requests.stream().noneMatch(request -> request.contains("stranger/pet-project/collaborators/developer/permission")),
                "без подтверждённого участия право read не проверяется и не учитывается");
    }

    @Test
    void sharedTeamRepositoryIsVisibleToEveryParticipant() throws Exception {
        repositories(repo("team7/autoreview", true, 1), repo("team7/site", false, 1));
        permission("team7/autoreview", "write", USER_ID);
        permission("team7/site", "read", USER_ID);

        assertEquals(List.of("team7/autoreview", "team7/site"),
                client.available(LOGIN, USER_ID).items().stream().map(item -> item.fullName()).toList());
    }

    @Test
    void verifyRejectsForeignPublicRepositoryByDirectName() throws Exception {
        reply("/repos/stranger/pet-project/installation", 200, "{\"id\":7,\"suspended_at\":null}");
        reply("/repos/stranger/pet-project", 200, mapper.writeValueAsString(repo("stranger/pet-project", false, 7)));
        onlyPermission("stranger/pet-project", "read", USER_ID);

        assertEquals("app_not_installed", assertThrows(GithubException.class,
                () -> client.verify("stranger/pet-project", LOGIN, USER_ID)).code());
    }

    @Test
    void participationCheckFailureIsDistinguishableFromNoAccess() throws Exception {
        repositories(repo("acme/repo", true, 1));
        reply("/repos/acme/repo/collaborators/" + LOGIN, 500, "{}");
        var listError = assertThrows(GithubException.class, () -> client.available(LOGIN, USER_ID));
        assertEquals(502, listError.status());
        assertEquals("github_unavailable", listError.code());

        reply("/repos/acme/repo/installation", 200, "{\"id\":7,\"suspended_at\":null}");
        reply("/repos/acme/repo", 200, mapper.writeValueAsString(repo("acme/repo", true, 1)));
        assertEquals("github_unavailable", assertThrows(GithubException.class,
                () -> client.verify("acme/repo", LOGIN, USER_ID)).code());

        reply("/repos/acme/repo/collaborators/" + LOGIN, 404, "{}");
        assertEquals("app_not_installed", assertThrows(GithubException.class,
                () -> client.verify("acme/repo", LOGIN, USER_ID)).code());
    }
}
