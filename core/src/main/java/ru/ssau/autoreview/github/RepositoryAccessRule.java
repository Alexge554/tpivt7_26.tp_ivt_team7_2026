package ru.ssau.autoreview.github;

import java.util.Set;
import java.util.regex.Pattern;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Единое правило доступа пользователя к репозиторию. Применяется к списку репозиториев, созданию проекта
 * и чтению PR, файлов и исходников.
 *
 * <p>Доступ есть, если пользователь владелец репозитория (совпадает числовой GitHub ID владельца) или участник:
 * GitHub подтверждает его как collaborator ({@code GET /repos/{repo}/collaborators/{login}} → 204) и право
 * {@code read} и выше с совпадением числового ID пользователя. Право {@code read}, которое GitHub возвращает
 * любому пользователю для публичного репозитория, участием не считается.
 *
 * <p>Нет доступа — {@code false}. Ошибка или таймаут GitHub — исключение {@code github_unavailable} (502),
 * данные репозитория в этом случае не выдаются.
 */
public final class RepositoryAccessRule {
    private static final Pattern LOGIN = Pattern.compile("[A-Za-z0-9-]+");
    private static final Pattern REPO = Pattern.compile("[A-Za-z0-9-]+/[A-Za-z0-9._-]+");
    private static final Set<String> PERMISSIONS = Set.of("read", "triage", "write", "maintain", "admin");

    private final GithubHttp http;

    public RepositoryAccessRule(GithubHttp http) {
        this.http = http;
    }

    /**
     * @param repo     ответ {@code GET /repos/{repo}}, полученный токеном установки GitHub App
     * @param fullName имя репозитория в формате {@code owner/name}
     * @param token    токен установки с правом {@code metadata: read}
     */
    public boolean allows(JsonNode repo, String fullName, String login, long githubId, String token, long deadline) {
        if (fullName == null || !REPO.matcher(fullName).matches()) return false;
        JsonNode ownerId = repo.path("owner").path("id");
        if (sameId(ownerId, githubId)) return true;
        if (login == null || !LOGIN.matcher(login).matches()) return false;

        String collaborator = "/repos/" + fullName + "/collaborators/" + login;
        if (!http.exists(collaborator, token, deadline)) return false;
        JsonNode permission;
        try {
            permission = http.get(collaborator + "/permission", token, deadline);
        } catch (GithubException exception) {
            if ("app_not_installed".equals(exception.code())) return false; // 404: доступ отозван между запросами
            throw exception;
        }
        return PERMISSIONS.contains(permission.path("permission").asText())
                && sameId(permission.path("user").path("id"), githubId);
    }

    /** То же правило, но отсутствие доступа — 409 {@code app_not_installed}. */
    public void require(JsonNode repo, String fullName, String login, long githubId, String token, long deadline) {
        if (!allows(repo, fullName, login, githubId, token, deadline)) throw GithubException.repositoryUnavailable();
    }

    private static boolean sameId(JsonNode id, long githubId) {
        return id.isIntegralNumber() && id.canConvertToLong() && id.asLong() == githubId;
    }
}
