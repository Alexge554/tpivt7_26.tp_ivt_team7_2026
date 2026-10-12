package ru.ssau.autoreview.security;

import java.security.Principal;
import java.util.UUID;

public record SessionPrincipal(UUID userId) implements Principal {

    @Override
    public String getName() {
        return userId.toString();
    }
}