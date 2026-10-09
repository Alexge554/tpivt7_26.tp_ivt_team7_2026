package ru.ssau.autoreview.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.ssau.autoreview.entity.User;

import java.util.Optional;
import java.util.UUID;
public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByGithubId (Long githubId);
}
