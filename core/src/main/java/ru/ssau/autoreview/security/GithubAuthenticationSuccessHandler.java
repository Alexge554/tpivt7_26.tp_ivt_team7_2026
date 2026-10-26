package ru.ssau.autoreview.security;

import java.io.IOException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import ru.ssau.autoreview.dto.auth.CreatedSession;
import ru.ssau.autoreview.service.UserSessionService;

@Component
public class GithubAuthenticationSuccessHandler implements AuthenticationSuccessHandler {

    private final UserSessionService userSessionService;
    private final SessionCookieService sessionCookieService;
    private final String loginSuccessUrl;

    public GithubAuthenticationSuccessHandler(
            UserSessionService userSessionService,
            SessionCookieService sessionCookieService,
            @Value("${autoreview.security.login-success-url}") String loginSuccessUrl) {
        this.userSessionService = userSessionService;
        this.sessionCookieService = sessionCookieService;
        this.loginSuccessUrl = loginSuccessUrl;
    }

    @Override
    public void onAuthenticationSuccess(
            HttpServletRequest request,
            HttpServletResponse response,
            Authentication authentication) throws IOException {
        if (!(authentication.getPrincipal() instanceof GithubPrincipal principal)) {
            throw new IllegalStateException("После входа через Github ожидался GithubPrincipal"

            );
        }
        
        HttpSession oauthSession = request.getSession(false);
        String returnTo = oauthSession == null ? null
                : (String) oauthSession.getAttribute(LoginReturnToFilter.RETURN_TO);
        if (oauthSession != null) {
            oauthSession.invalidate();
        }

        SecurityContextHolder.clearContext();

        CreatedSession createdSession =
            userSessionService.create(principal.userId());
        sessionCookieService.write(response, createdSession);

        String destination = loginSuccessUrl;
        if (returnTo != null) {
            String path = LoginReturnToFilter.internalPath(returnTo);
            java.net.URI configured = java.net.URI.create(loginSuccessUrl);
            destination = configured.isAbsolute() ? configured.resolve(path).toString() : path;
        }
        response.sendRedirect(destination);
    }
}
