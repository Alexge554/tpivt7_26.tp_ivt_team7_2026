package ru.ssau.autoreview.github;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import ru.ssau.autoreview.dto.github.RepositoryItem;
import ru.ssau.autoreview.dto.github.RepositoryList;

/**
 * Репозитории, к которым подключён GitHub App авторевьюера и к которым у пользователя есть доступ.
 * Используется списком «Репозиторий GitHub» в форме нового проекта и проверкой при создании проекта.
 */
@Component
public class GithubRepositoryClient {
    /** Максимум репозиториев в ответе списка. */
    static final int LIMIT = 100;
    /** Сколько страниц установок и репозиториев одной установки читаем, не больше. */
    private static final int MAX_PAGES = 10;
    private static final Pattern REPO = Pattern.compile("[A-Za-z0-9-]+/[A-Za-z0-9._-]+");
    private static final Pattern LOGIN = Pattern.compile("[A-Za-z0-9-]+");
    private static final Pattern APP_URL = Pattern.compile("https://github\\.com/apps/[A-Za-z0-9-]+");
    private static final Set<String> PERMISSIONS = Set.of("read", "triage", "write", "maintain", "admin");

    private final GithubHttp http;
    private final GithubAppAuthentication authentication;

    public GithubRepositoryClient(GithubHttp http, GithubAppAuthentication authentication) {
        this.http = http;
        this.authentication = authentication;
    }

    /** {@code GET /github/repositories}: все установки App → их репозитории → фильтр по доступу пользователя. */
    public RepositoryList available(String login, long githubId) {
        requireLogin(login);
        long deadline = http.deadline();
        String jwt = authentication.jwt();
        String installUrl = installUrl(http.get("/app", jwt, deadline));

        List<RepositoryItem> items = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int page = 1; page <= MAX_PAGES; page++) {
            JsonNode installations = http.get("/app/installations?per_page=100&page=" + page, jwt, deadline);
            if (!installations.isArray()) throw GithubException.unavailable();
            for (JsonNode installation : installations) {
                if (installation.hasNonNull("suspended_at")) continue;
                long id = GithubHttp.positiveId(installation, "id");
                String token = installationToken(id, null, jwt, deadline);
                collect(token, login, githubId, deadline, items, seen);
                if (items.size() >= LIMIT) break;
            }
            if (items.size() >= LIMIT || installations.size() < 100) break;
        }
        items.sort(Comparator.comparing(item -> item.fullName().toLowerCase(Locale.ROOT)));
        return new RepositoryList(items.size() > LIMIT ? items.subList(0, LIMIT) : items, installUrl);
    }

    /**
     * Проверка репозитория при создании проекта. Возвращает каноническое {@code full_name} из GitHub
     * (с регистром букв как на GitHub). Нет App, App приостановлен, нет доступа — {@code app_not_installed}.
     */
    public RepositoryItem verify(String repoFullName, String login, long githubId) {
        if (repoFullName == null || !REPO.matcher(repoFullName).matches()) throw GithubException.repositoryUnavailable();
        requireLogin(login);
        long deadline = http.deadline();
        String jwt = authentication.jwt();
        String repoPath = "/repos/" + repoFullName;
        JsonNode installation = http.get(repoPath + "/installation", jwt, deadline);
        if (installation.hasNonNull("suspended_at")) throw GithubException.repositoryUnavailable();
        long id = GithubHttp.positiveId(installation, "id");
        String token = installationToken(id, repoFullName.split("/", 2)[1], jwt, deadline);
        JsonNode repo = http.get(repoPath, token, deadline);
        RepositoryItem item = item(repo);
        if (!hasAccess(repo, item.fullName(), login, githubId, token, deadline)) {
            throw GithubException.repositoryUnavailable();
        }
        return item;
    }

    private void collect(String token, String login, long githubId, long deadline,
            List<RepositoryItem> items, Set<String> seen) {
        for (int page = 1; page <= MAX_PAGES; page++) {
            JsonNode body = http.get("/installation/repositories?per_page=100&page=" + page, token, deadline);
            JsonNode repositories = body.path("repositories");
            if (!repositories.isArray()) throw GithubException.unavailable();
            for (JsonNode repo : repositories) {
                RepositoryItem item = item(repo);
                if (!seen.add(item.fullName().toLowerCase(Locale.ROOT))) continue;
                if (hasAccess(repo, item.fullName(), login, githubId, token, deadline)) items.add(item);
                if (items.size() >= LIMIT) return;
            }
            if (repositories.size() < 100) return;
        }
    }

    /** Владелец репозитория — сам пользователь, либо GitHub подтверждает его право на чтение. */
    private boolean hasAccess(JsonNode repo, String fullName, String login, long githubId, String token, long deadline) {
        JsonNode ownerId = repo.path("owner").path("id");
        if (ownerId.isIntegralNumber() && ownerId.canConvertToLong() && ownerId.asLong() == githubId) return true;
        JsonNode permission;
        try {
            permission = http.get("/repos/" + fullName + "/collaborators/" + login + "/permission", token, deadline);
        } catch (GithubException exception) {
            if ("app_not_installed".equals(exception.code())) return false; // 404: пользователя нет в репозитории
            throw exception;
        }
        JsonNode userId = permission.path("user").path("id");
        return PERMISSIONS.contains(permission.path("permission").asText())
                && userId.isIntegralNumber() && userId.canConvertToLong() && userId.asLong() == githubId;
    }

    private String installationToken(long installationId, String repositoryName, String jwt, long deadline) {
        Map<String, Object> body = repositoryName == null
                ? Map.of("permissions", Map.of("metadata", "read"))
                : Map.of("repository_names", List.of(repositoryName), "permissions", Map.of("metadata", "read"));
        return GithubHttp.text(http.post("/app/installations/" + installationId + "/access_tokens", jwt, body, deadline),
                "token");
    }

    private static RepositoryItem item(JsonNode repo) {
        String fullName = GithubHttp.text(repo, "full_name");
        if (!REPO.matcher(fullName).matches() || !repo.path("private").isBoolean()) throw GithubException.unavailable();
        return new RepositoryItem(fullName, repo.path("private").booleanValue());
    }

    private static String installUrl(JsonNode app) {
        String url = GithubHttp.text(app, "html_url").replaceAll("/+$", "");
        if (!APP_URL.matcher(url).matches()) throw GithubException.unavailable();
        return url + "/installations/new";
    }

    private static void requireLogin(String login) {
        if (login == null || !LOGIN.matcher(login).matches()) throw GithubException.repositoryUnavailable();
    }
}
