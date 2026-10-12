package ru.ssau.autoreview.security;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import ru.ssau.autoreview.dto.auth.CreatedSession;

@Service
public class SessionCookieService {

    private static final String COOKIE_NAME = "autoreview_session";

    private final boolean secure;

    public SessionCookieService(
            @Value("${autoreview.security.session-cookie-secure}") boolean secure) {
        this.secure = secure;
    }

    public void write(
            HttpServletResponse response,
            CreatedSession createdSession) {
        long maxAgeSeconds = Math.max(
                0,
                Duration.between(
                        Instant.now(),
                        createdSession.expiresAt()).getSeconds());

        ResponseCookie cookie = cookieBuilder(createdSession.token())
                .maxAge(maxAgeSeconds)
                .build();

        response.addHeader(
                HttpHeaders.SET_COOKIE,
                cookie.toString());
    }

    public Optional<String> readToken(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        
        if (cookies == null) {
            return Optional.empty();
        }

        for (Cookie cookie : cookies) {
            if (COOKIE_NAME.equals(cookie.getName())) {
                return Optional.ofNullable(cookie.getValue());
            }
        }
        return Optional.empty();
    }

    public void clear(HttpServletResponse response) {
        ResponseCookie cookie = cookieBuilder("")
                .maxAge(0)
                .build();
        response.addHeader(
            HttpHeaders.SET_COOKIE,
            cookie.toString());
    }

    private ResponseCookie.ResponseCookieBuilder cookieBuilder(
        String value
    ) {
        return ResponseCookie.from(COOKIE_NAME, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Lax")
                .path("/");
    }
}
