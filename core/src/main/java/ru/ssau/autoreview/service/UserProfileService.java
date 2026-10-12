package ru.ssau.autoreview.service;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import ru.ssau.autoreview.dto.auth.CurrentUserResponse;
import ru.ssau.autoreview.entity.User;
import ru.ssau.autoreview.repository.UserRepository;

@Service
@RequiredArgsConstructor
public class UserProfileService {

    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public CurrentUserResponse getByUserId(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalStateException(
                        "Пользователь действующей сессии не найден"
                ));

        return new CurrentUserResponse(
                user.getId(),
                user.getLogin(),
                user.getName(),
                user.getAvatarUrl()
        );
    }
}

