package ru.ssau.autoreview.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import ru.ssau.autoreview.entity.UserSession;

public interface UserSessionRepository extends JpaRepository<UserSession, UUID>{
    
    Optional<UserSession> findByTokenHash(String tokenHash);
}
