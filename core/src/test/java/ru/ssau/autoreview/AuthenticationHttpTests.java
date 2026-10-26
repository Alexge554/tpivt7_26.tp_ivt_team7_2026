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
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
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
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration,org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration",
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
    @Autowired private ObjectMapper jsonMapper;
    @Autowired private SessionTokenService tokens;
    @Autowired private GithubAuthenticationSuccessHandler successHandler;
    @Autowired private GithubAuthenticationFailureHandler failureHandler;
    @MockitoBean private ru.ssau.autoreview.repository.ProjectRepository projects;
    @MockitoBean private ru.ssau.autoreview.service.DependencyHealthService health;
    @MockitoBean private UserRepository users;
    @MockitoBean private UserSessionRepository sessions;
    @MockitoBean private ru.ssau.autoreview.github.GithubPullRequestClient pullRequests;

    private User user;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        when(health.check()).thenReturn(Map.of("status", "ok", "components", Map.of("database", "up", "queue", "up", "type_service", "up")));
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
    void guestReceivesNullProfile() throws Exception {
        mvc.perform(get("/api/v1/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void activeCookieReturnsProfileWithoutSessionSecrets() throws Exception {
        activeSession();

        mvc.perform(get("/api/v1/me").cookie(sessionCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.id").value(USER_ID.toString()))
                .andExpect(jsonPath("$.user.login").value("developer"))
                .andExpect(jsonPath("$.user.avatar_url").hasJsonPath())
                .andExpect(jsonPath("$.user.avatarUrl").doesNotExist())
                .andExpect(jsonPath("$.user.token").doesNotExist())
                .andExpect(jsonPath("$.user.token_hash").doesNotExist())
                .andExpect(header().string("Cache-Control", "no-store"));
        verify(sessions).findByTokenHash(tokens.hashToken(TOKEN));
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        mvc.perform(get("/api/v1/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void revokedCookieCannotReadProfile() throws Exception {
        when(sessions.findByTokenHash(tokens.hashToken(TOKEN))).thenReturn(Optional.of(
                new UserSession(UUID.randomUUID(), user, tokens.hashToken(TOKEN),
                        Instant.EPOCH, Instant.now().plusSeconds(3600), Instant.now())));

        mvc.perform(get("/api/v1/me").cookie(sessionCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void expiredCookieCannotReadProfile() throws Exception {
        when(sessions.findByTokenHash(tokens.hashToken(TOKEN))).thenReturn(Optional.of(
                new UserSession(UUID.randomUUID(), user, tokens.hashToken(TOKEN),
                        Instant.EPOCH, Instant.EPOCH, null)));

        mvc.perform(get("/api/v1/me").cookie(sessionCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void httpSessionAuthenticationCannotBypassDatabaseSession() throws Exception {
        MockHttpSession session = new MockHttpSession();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new PreAuthenticatedAuthenticationToken(
                new SessionPrincipal(USER_ID), null, List.of()));
        session.setAttribute("SPRING_SECURITY_CONTEXT", context);

        mvc.perform(get("/api/v1/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user").value(org.hamcrest.Matchers.nullValue()));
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
        mvc.perform(get("/api/v1/me").cookie(sessionCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user").value(org.hamcrest.Matchers.nullValue()));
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
        mvc.perform(options("/api/v1/me")
                        .header("Origin", "https://unlisted.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("forbidden"))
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

    @Test
    void pullRequestListRequiresLogin() throws Exception {
        mvc.perform(get("/api/v1/projects/" + USER_ID + "/pull-requests"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth_required"));
        verifyNoInteractions(pullRequests);
    }

    @Test
    void pullRequestListUsesSessionOwnerAndReturnsContract() throws Exception {
        activeSession();
        var project = org.springframework.beans.BeanUtils.instantiateClass(ru.ssau.autoreview.entity.Project.class);
        project.setOwner(user); project.setRepoFullName("acme/repo");
        when(projects.findByIdAndOwner_Id(USER_ID, USER_ID)).thenReturn(Optional.of(project));
        var access = new ru.ssau.autoreview.service.ProjectAccessService.RepositoryAccess("acme/repo", 42L, "developer");
        when(pullRequests.list(access, "оплата")).thenReturn(new ru.ssau.autoreview.dto.github.PullRequestList(List.of(
                new ru.ssau.autoreview.dto.github.PullRequestItem(128, "Оплата заказа", "draft", "feature/pay", "main",
                        "ivanov", Instant.parse("2026-10-22T08:40:00Z")))));
        mvc.perform(get("/api/v1/projects/" + USER_ID + "/pull-requests").param("q", "оплата").cookie(sessionCookie()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].number").value(128))
                .andExpect(jsonPath("$.items[0].state").value("draft"))
                .andExpect(jsonPath("$.items[0].head_ref").value("feature/pay"))
                .andExpect(jsonPath("$.items[0].base_ref").value("main"))
                .andExpect(jsonPath("$.items[0].author").value("ivanov"))
                .andExpect(jsonPath("$.items[0].updated_at").value("2026-10-22T08:40:00Z"));
    }

    @Test
    void foreignProjectIsHiddenAndDoesNotCallGithub() throws Exception {
        activeSession();
        when(projects.findByIdAndOwner_Id(USER_ID, USER_ID)).thenReturn(Optional.empty());
        mvc.perform(get("/api/v1/projects/" + USER_ID + "/pull-requests").cookie(sessionCookie()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.error.code").value("not_found"));
        verifyNoInteractions(pullRequests);
    }

    @Test
    void githubListFailuresKeepApiCodes() throws Exception {
        activeSession();
        var project = org.springframework.beans.BeanUtils.instantiateClass(ru.ssau.autoreview.entity.Project.class);
        project.setOwner(user); project.setRepoFullName("acme/repo");
        when(projects.findByIdAndOwner_Id(USER_ID, USER_ID)).thenReturn(Optional.of(project));
        when(pullRequests.list(any(), eq(""))).thenThrow(ru.ssau.autoreview.github.GithubException.repositoryUnavailable());
        mvc.perform(get("/api/v1/projects/" + USER_ID + "/pull-requests").cookie(sessionCookie()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("app_not_installed"));
        when(pullRequests.list(any(), eq(""))).thenThrow(ru.ssau.autoreview.github.GithubException.unavailable());
        mvc.perform(get("/api/v1/projects/" + USER_ID + "/pull-requests").cookie(sessionCookie()))
                .andExpect(status().isBadGateway()).andExpect(jsonPath("$.error.code").value("github_unavailable"));
    }

    @Test
    void invalidProjectIdOrOversizedSearchReturnsValidationError() throws Exception {
        activeSession();
        mvc.perform(get("/api/v1/projects/not-a-uuid/pull-requests").cookie(sessionCookie()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fields[0].code").value("invalid_type"));
        mvc.perform(get("/api/v1/projects/" + USER_ID + "/pull-requests").param("q", "a".repeat(201)).cookie(sessionCookie()))
                .andExpect(status().isUnprocessableEntity());
        verifyNoInteractions(pullRequests);
    }

    private void activeSession() {
        when(sessions.findByTokenHash(tokens.hashToken(TOKEN))).thenReturn(Optional.of(
                new UserSession(UUID.randomUUID(), user, tokens.hashToken(TOKEN),
                        Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600), null)));
    }

    @Test
    void businessResourcesRequireLogin() throws Exception {
        for (String path : List.of("/api/v1/rules", "/api/v1/rules/SEC-001",
                "/api/v1/analyses/" + USER_ID, "/api/v1/projects")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.code").value("auth_required"));
        }
    }

    @Test
    void publicConfigurationDisablesLlm() throws Exception {
        mvc.perform(get("/api/v1/config")).andExpect(status().isOk())
                .andExpect(jsonPath("$.llm.enabled").value(false))
                .andExpect(jsonPath("$.limits.files").value(3000));
    }

    @Test
    void missingResourceUsesApiErrorFormat() throws Exception {
        activeSession();
        mvc.perform(get("/api/v1/does-not-exist").cookie(sessionCookie()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"))
                .andExpect(jsonPath("$.error.details").isMap());
    }

    @Test
    void healthReportsDependencyFailure() throws Exception {
        when(health.check()).thenReturn(Map.of("status", "unavailable", "components", Map.of("database", "down")));
        mvc.perform(get("/health")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.components.database").value("down"));
    }

    @Test
    void patchPreflightIsAllowed() throws Exception {
        mvc.perform(options("/api/v1/projects/" + USER_ID).header("Origin", FRONTEND)
                        .header("Access-Control-Request-Method", "PATCH")
                        .header("Access-Control-Request-Headers", "content-type,x-xsrf-token"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", FRONTEND));
    }

    @Test
    void webhookReachesRoutingWithoutBrowserSessionOrCsrf() throws Exception {
        // The integration itself is still absent; the browser security layer must not block it.
        mvc.perform(post("/api/v1/github/webhook").contentType("application/json").content("{}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void oauthReturnsToOriginalInternalAddress() throws Exception {
        String destination = "/analyses/" + USER_ID + "?finding=" + USER_ID;
        MvcResult start = mvc.perform(get("/oauth2/authorization/github").param("next", destination))
                .andExpect(status().is3xxRedirection()).andReturn();
        MockHttpServletRequest callback = new MockHttpServletRequest();
        callback.setSession(start.getRequest().getSession(false));
        MockHttpServletResponse response = new MockHttpServletResponse();
        var githubUser = new DefaultOAuth2User(List.of(), Map.of("id", 42L, "login", "developer"), "id");
        var principal = new GithubPrincipal(USER_ID, githubUser);
        successHandler.onAuthenticationSuccess(callback, response,
                new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "github"));
        assertEquals(destination, response.getRedirectedUrl());
    }

    @Test
    void oauthRejectsExternalOrEncodedReturnAddresses() {
        for (String address : List.of("https://example.com", "//example.com", "/\\example.com",
                "/%2fexample.com", "/\r\nLocation: https://example.com")) {
            assertEquals("/", ru.ssau.autoreview.security.LoginReturnToFilter.internalPath(address));
        }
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
        return new CsrfRequest(cookie, body.get("header_name").asText(),
                body.get("token").asText());
    }

    private record CsrfRequest(Cookie cookie, String headerName, String token) {
    }
}
