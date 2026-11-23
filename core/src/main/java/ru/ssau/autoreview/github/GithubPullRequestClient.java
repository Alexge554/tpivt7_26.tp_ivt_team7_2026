package ru.ssau.autoreview.github;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.DateTimeException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import ru.ssau.autoreview.dto.github.PullRequestItem;
import ru.ssau.autoreview.dto.github.PullRequestList;
import ru.ssau.autoreview.service.ProjectAccessService.RepositoryAccess;

@Component
public class GithubPullRequestClient {
    private static final int LIMIT = 100;
    private static final int MAX_RESPONSE_BYTES = 16 * 1024 * 1024;
    private final GithubProperties properties;
    private final GithubAppAuthentication authentication;
    private final ObjectMapper mapper;
    private final HttpClient http;
    private final PrSnapshotCache snapshots = new PrSnapshotCache();

    public GithubPullRequestClient(GithubProperties properties,
            GithubAppAuthentication authentication, ObjectMapper mapper) {
        this.properties = properties;
        this.authentication = authentication;
        this.mapper = mapper;
        this.http = HttpClient.newBuilder().connectTimeout(properties.requestTimeout())
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    public PullRequestList list(RepositoryAccess access, String query) {
        if (!access.repoFullName().matches("[A-Za-z0-9-]+/[A-Za-z0-9._-]+")) {
            throw GithubException.repositoryUnavailable();
        }
        long deadline = deadline();
        String repoPath = "/repos/" + access.repoFullName();
        String token = token(access, deadline, false);

        String needle = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        String numberNeedle = needle.startsWith("#") ? needle.substring(1) : needle;
        boolean searchByNumber = numberNeedle.matches("[0-9]+");
        List<PullRequestItem> matches = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (int page = 1; ; page++) {
            JsonNode pulls = request("GET", repoPath + "/pulls?state=open&sort=updated&direction=desc"
                    + "&per_page=100&page=" + page, token, null, deadline);
            if (!pulls.isArray() || pulls.size() > LIMIT) throw GithubException.unavailable();
            for (JsonNode pull : pulls) {
                if (!"open".equals(pull.path("state").asText())) continue;
                PullRequestItem item = item(pull);
                if (!seen.add(item.number())) continue;
                if (needle.isEmpty() || item.title().toLowerCase(Locale.ROOT).contains(needle)
                        || (searchByNumber && Integer.toString(item.number()).contains(numberNeedle))) {
                    matches.add(item);
                    if (matches.size() == LIMIT) break;
                }
            }
            if (matches.size() == LIMIT || needle.isEmpty() || pulls.size() < LIMIT) break;
        }
        matches.sort(Comparator.comparing(PullRequestItem::updatedAt).reversed()
                .thenComparing(Comparator.comparingInt(PullRequestItem::number).reversed()));
        return new PullRequestList(matches);
    }

    public ru.ssau.autoreview.dto.github.PullRequestFiles files(RepositoryAccess access, int number) {
        var files = new GithubPrSnapshot(this, mapper).preview(access, number, null);
        snapshots.put(access, files);
        return files;
    }

    public ru.ssau.autoreview.dto.github.PullRequestSource source(RepositoryAccess access, int number,
            String headSha, String path) {
        return new GithubPrSnapshot(this, mapper).source(access, number, headSha, path);
    }

    public ru.ssau.autoreview.dto.github.PullRequestSource source(RepositoryAccess access, int number,
            String headSha, String path, UUID snapshotId) {
        var snapshot = snapshots.get(access, number, headSha, snapshotId);
        return new GithubPrSnapshot(this, mapper).source(access, snapshot, path);
    }

    long deadline() { return System.nanoTime() + properties.operationTimeout().toNanos(); }

    String token(RepositoryAccess access, long deadline, boolean contents) {
        if (!access.repoFullName().matches("[A-Za-z0-9-]+/[A-Za-z0-9._-]+"))
            throw GithubException.repositoryUnavailable();
        String repoPath = "/repos/" + access.repoFullName();
        String jwt = authentication.jwt();
        JsonNode installation = request("GET", repoPath + "/installation", jwt, null, deadline);
        if (!installation.path("id").isIntegralNumber() || !installation.path("id").canConvertToLong()
                || installation.path("id").asLong() <= 0) {
            throw GithubException.unavailable();
        }
        if (installation.hasNonNull("suspended_at")) throw GithubException.repositoryUnavailable();
        String repoName = access.repoFullName().split("/", 2)[1];
        JsonNode credentials = request("POST", "/app/installations/" + installation.path("id").asLong()
                + "/access_tokens", jwt, mapper.valueToTree(Map.of("repository_names", List.of(repoName),
                "permissions", contents ? Map.of("pull_requests", "read", "metadata", "read", "contents", "read")
                        : Map.of("pull_requests", "read", "metadata", "read"))), deadline);
        String token = text(credentials, "token");
        verifyRepositoryAccess(access, repoPath, token, deadline);

        return token;
    }

    private void verifyRepositoryAccess(RepositoryAccess access, String repoPath, String token, long deadline) {
        JsonNode repo = request("GET", repoPath, token, null, deadline);
        if (!repo.path("private").isBoolean()) throw GithubException.unavailable();
        if (!repo.path("private").booleanValue()) return;
        if (access.login() == null || !access.login().matches("[A-Za-z0-9-]+")) {
            throw GithubException.repositoryUnavailable();
        }
        JsonNode permission = request("GET", repoPath + "/collaborators/" + access.login()
                + "/permission", token, null, deadline);
        if (!Set.of("read", "write", "admin", "triage", "maintain").contains(permission.path("permission").asText())
                || !permission.path("user").path("id").isIntegralNumber()
                || !permission.path("user").path("id").canConvertToLong()
                || permission.path("user").path("id").asLong() != access.githubId()) {
            throw GithubException.repositoryUnavailable();
        }
    }

    private PullRequestItem item(JsonNode pull) {
        if (!pull.path("number").isIntegralNumber() || !pull.path("number").canConvertToInt() || pull.path("number").asInt() <= 0
                || !pull.path("draft").isBoolean()) throw GithubException.unavailable();
        try {
            String author = pull.path("user").isNull() ? "ghost" : text(pull.path("user"), "login");
            return new PullRequestItem(pull.path("number").asInt(), text(pull, "title"),
                    pull.path("draft").booleanValue() ? "draft" : "open",
                    text(pull.path("head"), "ref"), text(pull.path("base"), "ref"), author,
                    Instant.parse(text(pull, "updated_at")));
        } catch (DateTimeException exception) { throw GithubException.unavailable(); }
    }

    JsonNode request(String method, String path, String token, JsonNode body, long deadline) {
        return request(method, path, token, body, deadline, GithubException::repositoryUnavailable);
    }

    JsonNode request(String method, String path, String token, JsonNode body, long deadline,
            Supplier<GithubException> notFound) {
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) throw GithubException.unavailable();
        Duration timeout = Duration.ofNanos(Math.min(remaining, properties.requestTimeout().toNanos()));
        String base = properties.apiBaseUrl().toString().replaceAll("/+$", "");
        CompletableFuture<HttpResponse<byte[]>> pending = null;
        try {
            var builder = HttpRequest.newBuilder(URI.create(base + path)).timeout(timeout)
                    .header("Accept", "application/vnd.github+json")
                    .header("Authorization", "Bearer " + token)
                    .header("X-GitHub-Api-Version", "2026-03-10")
                    .header("User-Agent", "autoreview");
            if (body == null) builder.GET();
            else builder.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofByteArray(mapper.writeValueAsBytes(body)));
            pending = http.sendAsync(builder.build(), info -> new LimitedResponseBody(MAX_RESPONSE_BYTES));
            HttpResponse<byte[]> response = pending.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
            if (response.statusCode() == 404) throw notFound.get();
            if (response.statusCode() != 200 && response.statusCode() != 201) throw GithubException.unavailable();
            if (System.nanoTime() > deadline) throw GithubException.unavailable();
            JsonNode parsed = mapper.readTree(response.body());
            if (parsed == null) throw GithubException.unavailable();
            return parsed;
        } catch (InterruptedException exception) {
            if (pending != null) pending.cancel(true);
            Thread.currentThread().interrupt();
            throw GithubException.unavailable();
        } catch (TimeoutException | ExecutionException exception) {
            if (pending != null) pending.cancel(true);
            throw GithubException.unavailable();
        } catch (IOException | IllegalArgumentException exception) {
            throw GithubException.unavailable();
        }
    }

    private static String text(JsonNode object, String field) {
        JsonNode value = object.path(field);
        if (!value.isTextual() || value.textValue().isBlank()) throw GithubException.unavailable();
        return value.textValue();
    }
}
