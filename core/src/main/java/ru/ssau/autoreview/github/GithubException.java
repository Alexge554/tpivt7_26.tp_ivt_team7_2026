package ru.ssau.autoreview.github;

public class GithubException extends RuntimeException {
    private final int status;
    private final String code;

    private GithubException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public int status() { return status; }
    public String code() { return code; }

    public static GithubException snapshotUnavailable() {
        return new GithubException(409, "pull_request_snapshot_unavailable",
                "Снимок Pull Request недоступен. Обновите список файлов.");
    }

    public static GithubException prNotFound() {
        return new GithubException(404, "pull_request_not_found", "Открытый Pull Request не найден.");
    }

    public static GithubException prTooLarge() {
        return new GithubException(413, "pr_too_large", "В Pull Request больше 3000 файлов.");
    }

    public static GithubException prChanged() {
        return new GithubException(409, "pull_request_changed", "Pull Request изменился. Обновите список файлов.");
    }

    public static GithubException unavailable() {
        return new GithubException(502, "github_unavailable",
                "Не удалось получить данные из GitHub. Попробуйте ещё раз через минуту.");
    }

    public static GithubException repositoryUnavailable() {
        return new GithubException(409, "app_not_installed",
                "Репозиторий недоступен или GitHub App авторевьюера отключён. Проверьте доступ и подключение приложения.");
    }
}
