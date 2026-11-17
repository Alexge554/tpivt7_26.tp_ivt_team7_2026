package ru.ssau.autoreview.service;

import java.util.UUID;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import ru.ssau.autoreview.dto.github.RepositoryList;
import ru.ssau.autoreview.entity.User;
import ru.ssau.autoreview.github.GithubRepositoryClient;
import ru.ssau.autoreview.repository.UserRepository;

@Service
@RequiredArgsConstructor
public class GithubRepositoryService {
    private final UserRepository users;
    private final GithubRepositoryClient github;

    public RepositoryList available(UUID userId) {
        // Профиль читаем отдельно: транзакция БД не держится во время запросов к GitHub.
        User user = users.findById(userId).orElseThrow(() -> new EntityNotFoundException("Пользователь не найден"));
        return github.available(user.getLogin(), user.getGithubId());
    }
}
