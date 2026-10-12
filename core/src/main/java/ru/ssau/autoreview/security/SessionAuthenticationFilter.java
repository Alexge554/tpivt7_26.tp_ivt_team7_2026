package ru.ssau.autoreview.security;

import java.io.IOException;
import java.util.List;

import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import ru.ssau.autoreview.service.UserSessionService;

@RequiredArgsConstructor
public class SessionAuthenticationFilter extends OncePerRequestFilter {

    private final SessionCookieService sessionCookieService;
    private final UserSessionService userSessionService;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            sessionCookieService.readToken(request)
                    .flatMap(token ->
                            userSessionService.findActiveUserId(token))
                    .ifPresent(userId -> {
                        SessionPrincipal principal =
                                new SessionPrincipal(userId);

                        PreAuthenticatedAuthenticationToken authentication =
                                new PreAuthenticatedAuthenticationToken(
                                        principal,
                                        null,
                                        List.of()
                                );

                        SecurityContext context =
                                SecurityContextHolder.createEmptyContext();

                        context.setAuthentication(authentication);
                        SecurityContextHolder.setContext(context);
                    });
        }

        filterChain.doFilter(request, response);
    }
}
