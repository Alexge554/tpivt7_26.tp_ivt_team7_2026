package ru.ssau.autoreview.service;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import ru.ssau.autoreview.dto.auth.GithubProfile;
import ru.ssau.autoreview.entity.User;
import ru.ssau.autoreview.repository.UserRepository;

@Service
@RequiredArgsConstructor
public class GithubUserService {

        private final UserRepository userRepository;

        @Transactional
        public User registerOrUpdate(GithubProfile profile) {
                userRepository.upsertFromGithub(
                                UUID.randomUUID(),
                                profile.githubId(),
                                profile.login(),
                                profile.name(),
                                profile.avatarUrl(),
                                Instant.now());

                return userRepository.findByGithubId(profile.githubId())
                                .orElseThrow(() -> new IllegalStateException(
                                                "Пользователь отсутствует после сохранения профиля"));
        }
}
