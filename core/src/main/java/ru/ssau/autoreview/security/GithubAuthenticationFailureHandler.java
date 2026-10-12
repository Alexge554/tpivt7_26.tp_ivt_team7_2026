package ru.ssau.autoreview.security;

import java.io.IOException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

@Component
public class GithubAuthenticationFailureHandler implements AuthenticationFailureHandler {

    private final String loginFailureUrl;

    public GithubAuthenticationFailureHandler(
            @Value("${autoreview.security.login-failure-url}") String loginFailureUrl) {
        this.loginFailureUrl = loginFailureUrl;
    }

    @Override
    public void onAuthenticationFailure(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException exception) throws IOException {
        HttpSession oauthSession = request.getSession(false);

        if (oauthSession != null) {
            oauthSession.invalidate();
        }

        SecurityContextHolder.clearContext();

        response.sendRedirect(loginFailureUrl);
    }
}
