package ru.ssau.autoreview.service;

import jakarta.persistence.EntityNotFoundException;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ru.ssau.autoreview.repository.UserRepository;

/**
 * Доступ к странице «Качество правил» (#121): GitHub-логины команды из {@code autoreview.quality.team-logins}
 * (через запятую, без учёта регистра). Пустой список закрывает страницу для всех. Остальным — 404, как для
 * несуществующего ресурса: статистика и очередь содержат фрагменты кода всех пользователей.
 */
@Component
public class QualityAccess {
    private final Set<String> logins;
    private final UserRepository users;

    public QualityAccess(@Value("${autoreview.quality.team-logins:}") String logins, UserRepository users) {
        this.logins = Arrays.stream(logins.split(",")).map(String::strip).filter(login -> !login.isEmpty())
                .map(login -> login.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
        this.users = users;
    }

    public boolean allowed(UUID userId) {
        if (logins.isEmpty() || userId == null) return false;
        return users.findById(userId).map(user -> user.getLogin() != null
                && logins.contains(user.getLogin().toLowerCase(Locale.ROOT))).orElse(false);
    }

    public void require(UUID userId) {
        if (!allowed(userId)) throw new EntityNotFoundException();
    }
}
