package ru.ssau.autoreview;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import jakarta.servlet.http.Cookie;
import ru.ssau.autoreview.entity.User;
import ru.ssau.autoreview.entity.UserSession;
import ru.ssau.autoreview.repository.UserRepository;
import ru.ssau.autoreview.repository.UserSessionRepository;
import ru.ssau.autoreview.security.GithubAuthenticationFailureHandler;
import ru.ssau.autoreview.security.GithubAuthenticationSuccessHandler;
import ru.ssau.autoreview.security.GithubPrincipal;
import ru.ssau.autoreview.security.SessionPrincipal;
import ru.ssau.autoreview.security.SessionTokenService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration",
        "spring.flyway.enabled=false",
        "spring.security.oauth2.client.registration.github.client-id=test-client",
        "spring.security.oauth2.client.registration.github.client-secret=test-secret",
        "autoreview.security.session-cookie-secure=false",
        "autoreview.security.frontend-origin=http://localhost:5173",
        "autoreview.security.login-success-url=/health",
        "autoreview.security.login-failure-url=/login?error"
})
@AutoConfigureMockMvc
class AuthenticationHttpTests {

    private static final UUID USER_ID = UUID.fromString("3fbe8a41-5267-4d26-9afd-095efc376e70");
    private static final String TOKEN = "a".repeat(64);
    private static final String FRONTEND = "http://localhost:5173";

    @Autowired private MockMvc mvc;
    @Autowired private JsonMapper jsonMapper;
    @Autowired private SessionTokenService tokens;
    @Autowired private GithubAuthenticationSuccessHandler successHandler;
    @Autowired private GithubAuthenticationFailureHandler failureHandler;
    @MockitoBean private UserRepository users;
    @MockitoBean private UserSessionRepository sessions;

    private User user;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        user = new User(USER_ID, 42L, "developer", null, null, Instant.EPOCH, null);
        when(users.findById(USER_ID)).thenReturn(Optional.of(user));
    }

    @Test
    void healthIsPublic() throws Exception {
        mvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));
    }

    @Test
    void guestReceivesJson401ForCurrentUser() throws Exception {
        mvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth_required"));
    }

    @Test
    void activeCookieReturnsProfileWithoutSessionSecrets() throws Exception {
        activeSession();

        mvc.perform(get("/api/v1/auth/me").cookie(sessionCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(USER_ID.toString()))
                .andExpect(jsonPath("$.login").value("developer"))
                .andExpect(jsonPath("$.avatar_url").hasJsonPath())
                .andExpect(jsonPath("$.avatarUrl").doesNotExist())
                .andExpect(jsonPath("$.token").doesNotExist())
                .andExpect(jsonPath("$.token_hash").doesNotExist())
                .andExpect(header().string("Cache-Control", "no-store"));
        verify(sessions).findByTokenHash(tokens.hashToken(TOKEN));
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        mvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void revokedCookieCannotReadProfile() throws Exception {
        when(sessions.findByTokenHash(tokens.hashToken(TOKEN))).thenReturn(Optional.of(
                new UserSession(UUID.randomUUID(), user, tokens.hashToken(TOKEN),
                        Instant.EPOCH, Instant.now().plusSeconds(3600), Instant.now())));

        mvc.perform(get("/api/v1/auth/me").cookie(sessionCookie()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredCookieCannotReadProfile() throws Exception {
        when(sessions.findByTokenHash(tokens.hashToken(TOKEN))).thenReturn(Optional.of(
                new UserSession(UUID.randomUUID(), user, tokens.hashToken(TOKEN),
                        Instant.EPOCH, Instant.EPOCH, null)));

        mvc.perform(get("/api/v1/auth/me").cookie(sessionCookie()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void httpSessionAuthenticationCannotBypassDatabaseSession() throws Exception {
        MockHttpSession session = new MockHttpSession();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new PreAuthenticatedAuthenticationToken(
                new SessionPrincipal(USER_ID), null, List.of()));
        session.setAttribute("SPRING_SECURITY_CONTEXT", context);

        mvc.perform(get("/api/v1/auth/me").session(session))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void csrfEndpointIsPublicAndReturnsHeaderName() throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/auth/csrf"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.header_name").value("X-XSRF-TOKEN"))
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn();

        Cookie cookie = result.getResponse().getCookie("XSRF-TOKEN");
        assertNotNull(cookie);
        assertTrue(cookie.isHttpOnly());
        assertFalse(cookie.getSecure());
    }

    @Test
    void logoutWithoutCsrfIsForbiddenAndDoesNotRevokeSession() throws Exception {
        mvc.perform(post("/api/v1/auth/logout").cookie(sessionCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("forbidden"));

        verify(sessions, never()).revokeByTokenHash(anyString(), any());
    }

    @Test
    void csrfFromJsonEnablesLogoutAndOldCookieStopsWorking() throws Exception {
        activeSession();
        CsrfRequest csrf = csrf();
        when(sessions.revokeByTokenHash(eq(tokens.hashToken(TOKEN)), any()))
                .thenAnswer(invocation -> {
                    when(sessions.findByTokenHash(tokens.hashToken(TOKEN)))
                            .thenReturn(Optional.empty());
                    return 1;
                });

        MvcResult result = mvc.perform(post("/api/v1/auth/logout")
                        .cookie(sessionCookie(), csrf.cookie())
                        .header(csrf.headerName(), csrf.token()))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""))
                .andReturn();

        verify(sessions).revokeByTokenHash(eq(tokens.hashToken(TOKEN)), any(Instant.class));
        Cookie cleared = result.getResponse().getCookie("autoreview_session");
        assertNotNull(cleared);
        assertEquals(0, cleared.getMaxAge());
        assertEquals("/", cleared.getPath());
        mvc.perform(get("/api/v1/auth/me").cookie(sessionCookie()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void invalidCsrfCannotRevokeSession() throws Exception {
        CsrfRequest csrf = csrf();

        mvc.perform(post("/api/v1/auth/logout")
                        .cookie(sessionCookie(), csrf.cookie())
                        .header(csrf.headerName(), "invalid"))
                .andExpect(status().isForbidden());

        verify(sessions, never()).revokeByTokenHash(anyString(), any());
    }

    @Test
    void repeatedLogoutWithoutSessionIsSuccessfulWithValidCsrf() throws Exception {
        CsrfRequest csrf = csrf();

        mvc.perform(post("/api/v1/auth/logout")
                        .cookie(csrf.cookie())
                        .header(csrf.headerName(), csrf.token()))
                .andExpect(status().isNoContent());
        verify(sessions, never()).revokeByTokenHash(anyString(), any());
    }

    @Test
    void allowedCorsPreflightWorksWithoutLogin() throws Exception {
        mvc.perform(options("/api/v1/auth/logout")
                        .header("Origin", FRONTEND)
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type,x-xsrf-token"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", FRONTEND))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
    }

    @Test
    void unlistedCorsOriginIsRejected() throws Exception {
        mvc.perform(options("/api/v1/auth/me")
                        .header("Origin", "https://unlisted.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void githubLoginStartsWithRedirectAndTemporarySession() throws Exception {
        MvcResult result = mvc.perform(get("/oauth2/authorization/github"))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        String location = result.getResponse().getRedirectedUrl();
        assertNotNull(location);
        assertTrue(location.startsWith("https://github.com/login/oauth/authorize?"));
        assertTrue(location.contains("client_id=test-client"));
        assertTrue(location.contains("state="));
        assertNotNull(result.getRequest().getSession(false));
    }

    @Test
    void successHandlerUsesSuccessUrlAndCreatesSecurelyScopedCookie() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpSession oauthSession = new MockHttpSession();
        request.setSession(oauthSession);
        MockHttpServletResponse response = new MockHttpServletResponse();
        var githubUser = new DefaultOAuth2User(List.of(),
                Map.of("id", 42L, "login", "developer"), "id");
        var principal = new GithubPrincipal(USER_ID, githubUser);
        var authentication = new OAuth2AuthenticationToken(principal,
                principal.getAuthorities(), "github");
        SecurityContextHolder.getContext().setAuthentication(authentication);

        successHandler.onAuthenticationSuccess(request, response, authentication);

        assertEquals("/health", response.getRedirectedUrl());
        assertTrue(oauthSession.isInvalid());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        Cookie cookie = response.getCookie("autoreview_session");
        assertNotNull(cookie);
        assertTrue(cookie.isHttpOnly());
        assertEquals("/", cookie.getPath());
        assertFalse(cookie.getSecure());
        assertTrue(cookie.getMaxAge() > 0);
        assertTrue(response.getHeader("Set-Cookie").contains("SameSite=Lax"));
        verify(sessions).save(argThat(saved ->
                saved.getTokenHash().equals(tokens.hashToken(cookie.getValue()))));
    }

    @Test
    void failureHandlerUsesFailureUrlWithoutCreatingAppSession() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpSession oauthSession = new MockHttpSession();
        request.setSession(oauthSession);
        MockHttpServletResponse response = new MockHttpServletResponse();

        failureHandler.onAuthenticationFailure(request, response,
                new OAuth2AuthenticationException("access_denied"));

        assertEquals("/login?error", response.getRedirectedUrl());
        assertTrue(oauthSession.isInvalid());
        assertNull(response.getCookie("autoreview_session"));
        verify(sessions, never()).save(any());
    }

    private void activeSession() {
        when(sessions.findByTokenHash(tokens.hashToken(TOKEN))).thenReturn(Optional.of(
                new UserSession(UUID.randomUUID(), user, tokens.hashToken(TOKEN),
                        Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600), null)));
    }

    private Cookie sessionCookie() {
        return new Cookie("autoreview_session", TOKEN);
    }

    private CsrfRequest csrf() throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/auth/csrf"))
                .andExpect(status().isOk()).andReturn();
        JsonNode body = jsonMapper.readTree(result.getResponse().getContentAsString());
        Cookie cookie = result.getResponse().getCookie("XSRF-TOKEN");
        assertNotNull(cookie);
        return new CsrfRequest(cookie, body.get("header_name").stringValue(),
                body.get("token").stringValue());
    }

    private record CsrfRequest(Cookie cookie, String headerName, String token) {
    }
}
