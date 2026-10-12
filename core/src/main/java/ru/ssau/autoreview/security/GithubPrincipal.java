package ru.ssau.autoreview.security;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.user.OAuth2User;

public record GithubPrincipal(
        UUID userId,
        OAuth2User githubUser) implements OAuth2User {

            @Override
            public Map<String, Object> getAttributes() {
                return githubUser.getAttributes();
            }

            @Override
            public Collection<? extends GrantedAuthority> getAuthorities() {
                return githubUser.getAuthorities();
            }

            @Override
            public String getName() {
                return githubUser.getName();
            }
}
