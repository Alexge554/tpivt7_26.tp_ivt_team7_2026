package ru.ssau.autoreview.security;

import java.io.IOException;
import java.net.URI;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

/** Keeps the internal return address in the same temporary session as OAuth state. */
public class LoginReturnToFilter extends OncePerRequestFilter {
    static final String RETURN_TO = LoginReturnToFilter.class.getName() + ".next";

    public static String internalPath(String candidate) {
        if (candidate == null || !candidate.startsWith("/") || candidate.startsWith("//")
                || candidate.contains("\\") || candidate.contains("%")
                || candidate.chars().anyMatch(c -> c <= 32 || c == 127)) return "/";
        try {
            URI uri = URI.create(candidate);
            if (uri.isAbsolute() || uri.getRawAuthority() != null) return "/";
            return candidate;
        } catch (IllegalArgumentException exception) { return "/"; }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        if ("GET".equals(request.getMethod())
                && ((request.getContextPath() + "/login").equals(request.getRequestURI())
                || (request.getContextPath() + "/oauth2/authorization/github").equals(request.getRequestURI()))
                && request.getParameter("next") != null) {
            request.getSession().setAttribute(RETURN_TO, internalPath(request.getParameter("next")));
        }
        chain.doFilter(request, response);
    }
}
