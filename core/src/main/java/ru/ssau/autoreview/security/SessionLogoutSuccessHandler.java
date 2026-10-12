package ru.ssau.autoreview.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import ru.ssau.autoreview.service.UserSessionService;

@Component
@RequiredArgsConstructor
public class SessionLogoutSuccessHandler implements LogoutSuccessHandler {

    private final SessionCookieService sessionCookieService;
    private final UserSessionService userSessionService;

    @Override
    public void onLogoutSuccess(
            HttpServletRequest request,
            HttpServletResponse response,
            Authentication authentication
    ) {
        sessionCookieService.readToken(request)
                .ifPresent(token -> userSessionService.revoke(token));

        sessionCookieService.clear(response);

        response.setStatus(HttpServletResponse.SC_NO_CONTENT);
    }
}
