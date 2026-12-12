package ru.ssau.autoreview;

import java.time.Instant;
import java.math.BigDecimal;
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
import org.springframework.beans.BeanUtils;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ContentDisposition;
import ru.ssau.autoreview.entity.Analysis;
import ru.ssau.autoreview.entity.AnalysisFile;
import ru.ssau.autoreview.entity.Finding;
import ru.ssau.autoreview.entity.Project;
import ru.ssau.autoreview.entity.Rule;
import ru.ssau.autoreview.entity.enums.AnalysisSource;
import ru.ssau.autoreview.entity.enums.AnalysisStatus;
import ru.ssau.autoreview.entity.enums.RuleCategory;
import ru.ssau.autoreview.entity.enums.Severity;
import ru.ssau.autoreview.repository.AnalysisRepository;
import ru.ssau.autoreview.repository.FeedbackRepository;
import ru.ssau.autoreview.repository.FindingRepository;
import ru.ssau.autoreview.service.AnalysisSourceStorage;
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
    @MockitoBean private ru.ssau.autoreview.repository.RuleRepository rules;
    @MockitoBean private AnalysisRepository analyses;
    @MockitoBean private FindingRepository findings;
    @MockitoBean private FeedbackRepository feedback;
    @MockitoBean private ru.ssau.autoreview.repository.SuppressionRepository suppressionRepository;
    @MockitoBean private ru.ssau.autoreview.repository.FeedbackReviewRepository feedbackReviewRepository;
    @MockitoBean private AnalysisSourceStorage analysisSourceStorage;
    @MockitoBean private ru.ssau.autoreview.service.AnalysisLaunchService analysisLaunches;
    @MockitoBean private ru.ssau.autoreview.service.AnalysisStore analysisStore;
    @MockitoBean private ru.ssau.autoreview.llm.LlmCacheService llmCache;
    @MockitoBean private ru.ssau.autoreview.llm.fix.FixService fixService;
    @MockitoBean private ru.ssau.autoreview.service.AnalysisWorker analysisWorker;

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
                .andExpect(jsonPath("$.status").value("ok"))
                .andExpect(jsonPath("$.llm.provider").value("none"))
                .andExpect(jsonPath("$.llm.status").value("disabled"));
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

    @Test
    void ruleCataloguePreservesMetadataAndSeparatesDefaultsFromAvailability() throws Exception {
        activeSession();
        var staticRule = org.springframework.beans.BeanUtils.instantiateClass(ru.ssau.autoreview.entity.Rule.class);
        staticRule.setId("SEC-001");
        staticRule.setTitle("Секреты в коде");
        staticRule.setCategory(ru.ssau.autoreview.entity.enums.RuleCategory.Security);
        staticRule.setPlatforms(new ru.ssau.autoreview.entity.enums.Platform[]{
                ru.ssau.autoreview.entity.enums.Platform.java, ru.ssau.autoreview.entity.enums.Platform.react});
        staticRule.setDefaultSeverity(ru.ssau.autoreview.entity.enums.Severity.HIGH);
        staticRule.setEnabledByDefault(true);
        var llmRule = org.springframework.beans.BeanUtils.instantiateClass(ru.ssau.autoreview.entity.Rule.class);
        llmRule.setId("SEC-003");
        llmRule.setTitle("LLM rule");
        llmRule.setCategory(ru.ssau.autoreview.entity.enums.RuleCategory.Security);
        llmRule.setPlatforms(new ru.ssau.autoreview.entity.enums.Platform[]{ru.ssau.autoreview.entity.enums.Platform.java});
        llmRule.setDefaultSeverity(ru.ssau.autoreview.entity.enums.Severity.CRITICAL);
        llmRule.setCheckType(ru.ssau.autoreview.entity.enums.CheckType.LLM);
        llmRule.setEnabledByDefault(false);
        when(rules.findAll(org.springframework.data.domain.Sort.by("id"))).thenReturn(List.of(staticRule, llmRule));

        var result = mvc.perform(get("/api/v1/rules").cookie(sessionCookie())
                        .param("page", "1").param("page_size", "1"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].id").value("SEC-001"))
                .andExpect(jsonPath("$.items[0].title").value("Секреты в коде"))
                .andExpect(jsonPath("$.items[0].category").value("Security"))
                .andExpect(jsonPath("$.items[0].check_type").value("static"))
                .andExpect(jsonPath("$.items[0].platforms[0]").value("java"))
                .andExpect(jsonPath("$.items[0].platforms[1]").value("react"))
                .andExpect(jsonPath("$.items[0].default_severity").value("HIGH"))
                .andExpect(jsonPath("$.items[0].enabled_by_default").value(true))
                .andExpect(jsonPath("$.items[0].available").value(true)) // SEC-001 выполняется анализом PR
                .andExpect(jsonPath("$.items[1].check_type").value("llm"))
                .andExpect(jsonPath("$.items[1].enabled_by_default").value(false))
                .andExpect(jsonPath("$.items[1].available").value(false))
                .andReturn();
        var body = jsonMapper.readTree(result.getResponse().getContentAsByteArray());
        assertEquals(2, body.size());
        for (var item : body.get("items")) assertEquals(8, item.size());
        verify(rules).findAll(org.springframework.data.domain.Sort.by("id"));
    }

    @Test
    void emptyRuleCatalogueReturnsEmptyArrayAndZeroTotal() throws Exception {
        activeSession();
        when(rules.findAll(org.springframework.data.domain.Sort.by("id"))).thenReturn(List.of());
        mvc.perform(get("/api/v1/rules").cookie(sessionCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void invalidSessionsCannotReadRuleCatalogue() throws Exception {
        var hash = tokens.hashToken(TOKEN);
        for (var session : List.of(
                new UserSession(UUID.randomUUID(), user, hash, Instant.EPOCH, Instant.EPOCH, null),
                new UserSession(UUID.randomUUID(), user, hash, Instant.EPOCH,
                        Instant.now().plusSeconds(3600), Instant.now()))) {
            when(sessions.findByTokenHash(hash)).thenReturn(Optional.of(session));
            mvc.perform(get("/api/v1/rules").cookie(sessionCookie()))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.code").value("auth_required"));
        }
        when(sessions.findByTokenHash(hash)).thenReturn(Optional.empty());
        mvc.perform(get("/api/v1/rules").cookie(sessionCookie()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth_required"));
        mvc.perform(get("/api/v1/rules").cookie(new Cookie("autoreview_session", "invalid")))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(rules);
    }

    @Test
    void ruleCatalogueDatabaseFailureUsesCommonApiErrorWithoutLeakingDetails() throws Exception {
        activeSession();
        when(rules.findAll(org.springframework.data.domain.Sort.by("id")))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("private database details"));
        mvc.perform(get("/api/v1/rules").cookie(sessionCookie()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error.code").value("internal_error"))
                .andExpect(jsonPath("$.error.message").value("Внутренняя ошибка сервера"))
                .andExpect(jsonPath("$.error.details").isEmpty());
    }

    @Test
    void ruleCatalogueOpenApiDocumentsFieldsSessionAndErrors() throws Exception {
        var result = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn();
        var doc = jsonMapper.readTree(result.getResponse().getContentAsByteArray());
        var operation = doc.at("/paths/~1api~1v1~1rules/get");
        assertFalse(operation.isMissingNode());
        for (String code : List.of("200", "401", "500")) assertTrue(operation.path("responses").has(code));
        assertTrue(operation.path("security").get(0).has("sessionCookie"));
        assertEquals("cookie", doc.at("/components/securitySchemes/sessionCookie/in").asText());
        assertEquals("autoreview_session", doc.at("/components/securitySchemes/sessionCookie/name").asText());
        var properties = doc.at("/components/schemas/RuleItem/properties");
        for (String field : List.of("id", "title", "category", "check_type", "platforms",
                "default_severity", "enabled_by_default", "available")) assertTrue(properties.has(field), field);
        assertEquals("boolean", properties.path("available").path("type").asText());
        assertEquals(jsonMapper.readTree("[\"static\",\"llm\"]"), properties.path("check_type").path("enum"));
    }

    @Test
    void reportRoutesRequireSessionAndHideMissingOrForeignResults() throws Exception {
        var id = UUID.randomUUID();
        var paths = List.of("/api/v1/analyses/" + id, "/api/v1/analyses/" + id + "/findings",
                "/api/v1/analyses/" + id + "/report.json", "/api/v1/findings/" + id);
        for (String path : paths) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.code").value("auth_required"));
        }
        verifyNoInteractions(analyses, findings);
        activeSession();
        for (String path : paths) {
            mvc.perform(get(path).cookie(sessionCookie())).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error.code").value("not_found"));
        }
        verify(analyses, times(3)).findByIdAndOwner_IdAndExpiresAtAfter(eq(id), eq(USER_ID), any(Instant.class));
        verify(findings).findByIdAndAnalysis_Owner_IdAndAnalysis_ExpiresAtAfter(eq(id), eq(USER_ID), any(Instant.class));
        verifyNoInteractions(analysisSourceStorage, feedback);
    }

    @Test
    void reportsShareStatusExportEverythingAndOnlyCardContainsContext() throws Exception {
        activeSession();
        Analysis analysis = reportAnalysis();
        Finding visible = reportFinding(analysis, false, "0.85");
        Finding suppressed = reportFinding(analysis, true, "0.20");
        when(findings.findAllByAnalysis_Id(eq(analysis.getId()), any(Sort.class))).thenReturn(List.of(visible, suppressed));
        when(findings.findByIdAndAnalysis_Owner_IdAndAnalysis_ExpiresAtAfter(eq(visible.getId()), eq(USER_ID), any()))
                .thenReturn(Optional.of(visible));
        when(analysisSourceStorage.read(visible.getFile())).thenReturn("1\r\n2\r\n3\r\n4\r\n5\r\n6\r\n7\r\n8\r\n9\r\n10\r\n11\r\n12\r\n13\r\n14\r\n");
        String path = "/api/v1/analyses/" + analysis.getId();
        var statusResponse = mvc.perform(get(path).cookie(sessionCookie())).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("completed"))
                .andExpect(jsonPath("$.pull_request.title").value("Saved PR title"))
                .andExpect(jsonPath("$.summary.rules_disabled[0]").value("SEC-005"))
                .andReturn();
        var export = mvc.perform(get(path + "/report.json").cookie(sessionCookie()).header("Origin", FRONTEND)
                        .param("page", "200").param("severity", "LOW"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Access-Control-Expose-Headers", "Content-Disposition"))
                .andExpect(jsonPath("$.findings.length()").value(2))
                .andExpect(jsonPath("$.findings[1].suppressed").value(true))
                .andExpect(jsonPath("$.findings[1].confidence").value(0.20))
                .andExpect(jsonPath("$.findings[0].code").doesNotHaveJsonPath()).andReturn();
        var disposition = ContentDisposition.parse(export.getResponse().getHeader("Content-Disposition"));
        assertEquals("attachment", disposition.getType());
        assertEquals("report-example-project-pr128-2026-10-05.json", disposition.getFilename());
        assertEquals(jsonMapper.readTree(statusResponse.getResponse().getContentAsByteArray()),
                jsonMapper.readTree(export.getResponse().getContentAsByteArray()).get("analysis"));
        mvc.perform(get("/api/v1/findings/{id}", visible.getId()).cookie(sessionCookie()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(visible.getId().toString()))
                .andExpect(jsonPath("$.recommendation").value("Use a safer alternative"))
                .andExpect(jsonPath("$.code.start_line").value(2))
                .andExpect(jsonPath("$.code.lines[0]").value("2"))
                .andExpect(jsonPath("$.code.lines[11]").value("13"));
        analysis.setFinishedAt(Instant.now().minusSeconds(8 * 86400));
        mvc.perform(get("/api/v1/findings/{id}", visible.getId()).cookie(sessionCookie()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").hasJsonPath())
                .andExpect(jsonPath("$.code").isEmpty()).andExpect(jsonPath("$.snippet").value("sample"));
        verify(analysisSourceStorage, times(1)).read(visible.getFile());
        analysis.setStatus(AnalysisStatus.running);
        mvc.perform(get(path + "/report.json").cookie(sessionCookie()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("conflict"));
    }

    @Test
    void findingsBindFiltersAndExposeUnpaginatedTotalAndDefaults() throws Exception {
        activeSession();
        Analysis analysis = reportAnalysis();
        analysis.setSettings(Map.of("llm", Map.of("min_confidence", 0.7)));
        var item = reportFinding(analysis, true, "0.70");
        var sort = Sort.by("file.path", "lineStart", "columnStart", "id");
        var page = PageRequest.of(1, 1, sort);
        when(findings.searchReport(analysis.getId(), new BigDecimal("0.7"), true, java.util.Set.of(Severity.HIGH, Severity.LOW),
                RuleCategory.Security, "SEC-001", "%_literal", page)).thenReturn(new PageImpl<>(List.of(item), page, 3));
        String path = "/api/v1/analyses/" + analysis.getId() + "/findings";
        mvc.perform(get(path).cookie(sessionCookie()).param("severity", "HIGH", "LOW")
                        .param("category", "Security").param("rule_id", "SEC-001").param("file", "%_literal")
                        .param("include_suppressed", "true").param("sort", "file").param("page", "2").param("page_size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.page").value(2)).andExpect(jsonPath("$.page_size").value(1))
                .andExpect(jsonPath("$.items[0].suppressed").value(true));
        analysis.setSettings(Map.of());
        var defaultPage = PageRequest.of(0, 50, Sort.by("severityRank").and(sort));
        when(findings.searchReport(analysis.getId(), new BigDecimal("0.60"), false,
                java.util.EnumSet.allOf(Severity.class), null, null, "", defaultPage))
                .thenReturn(org.springframework.data.domain.Page.empty(defaultPage));
        mvc.perform(get(path).cookie(sessionCookie()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.page_size").value(50));
        mvc.perform(get(path).cookie(sessionCookie()).param("page_size", "101"))
                .andExpect(status().isUnprocessableEntity());
    }

    private Analysis reportAnalysis() {
        var project = BeanUtils.instantiateClass(Project.class);
        project.setId(UUID.randomUUID());
        project.setName("example project");
        project.setRepoFullName("acme/test");
        var analysis = BeanUtils.instantiateClass(Analysis.class);
        analysis.setId(UUID.randomUUID());
        analysis.setProject(project);
        analysis.setOwner(user);
        analysis.setStatus(AnalysisStatus.completed);
        analysis.setSource(AnalysisSource.web);
        analysis.setRepoFullName("acme/test");
        analysis.setPrNumber(128);
        analysis.setPrTitle("Saved PR title");
        analysis.setHeadSha("a".repeat(40));
        analysis.setCreatedAt(Instant.parse("2026-10-05T00:00:00Z"));
        analysis.setFinishedAt(Instant.now().minusSeconds(60));
        analysis.setSummary(Map.of("rules_disabled", List.of("SEC-005"), "findings_total", 2));
        when(analyses.findByIdAndOwner_IdAndExpiresAtAfter(eq(analysis.getId()), eq(USER_ID), any()))
                .thenReturn(Optional.of(analysis));
        return analysis;
    }

    private Finding reportFinding(Analysis analysis, boolean suppressed, String confidence) {
        var file = BeanUtils.instantiateClass(AnalysisFile.class);
        file.setPath("src/Main.java");
        var rule = BeanUtils.instantiateClass(Rule.class);
        rule.setId("SEC-001");
        rule.setCategory(RuleCategory.Security);
        var finding = BeanUtils.instantiateClass(Finding.class);
        finding.setId(UUID.randomUUID());
        finding.setAnalysis(analysis);
        finding.setFile(file);
        finding.setRule(rule);
        finding.setSeverity(Severity.HIGH);
        finding.setConfidence(new BigDecimal(confidence));
        finding.setSnippet("sample");
        finding.setRecommendation("Use a safer alternative");
        finding.setLineStart(7);
        finding.setLineEnd(8);
        finding.setSuppressed(suppressed);
        return finding;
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

    private ru.ssau.autoreview.dto.analysis.AnalysisReport.Status queuedStatus(UUID id) {
        return new ru.ssau.autoreview.dto.analysis.AnalysisReport.Status(id, USER_ID, null, null,
                AnalysisSource.web, AnalysisStatus.queued, List.of(ru.ssau.autoreview.entity.enums.CheckType.STATIC),
                new ru.ssau.autoreview.dto.analysis.AnalysisReport.Progress(null, 3, 0),
                Instant.parse("2026-11-26T10:00:00Z"), null, null, null, true, null);
    }

    @Test
    void analysisLaunchRequiresLoginAndCsrf() throws Exception {
        String body = "{\"project_id\":\"" + USER_ID + "\",\"pull_request_number\":7}";
        CsrfRequest csrf = csrf();
        mvc.perform(post("/api/v1/analyses").cookie(csrf.cookie()).header(csrf.headerName(), csrf.token())
                        .contentType("application/json").content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth_required"));
        activeSession();
        mvc.perform(post("/api/v1/analyses").cookie(sessionCookie()).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/analyses/" + USER_ID + "/cancel").cookie(sessionCookie()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(analysisLaunches);
    }

    @Test
    void analysisLaunchReturnsAcceptedStatusWithLocation() throws Exception {
        activeSession();
        CsrfRequest csrf = csrf();
        UUID id = UUID.fromString("c1d2e3f4-0000-4000-8000-000000000009");
        when(analysisLaunches.start(eq(USER_ID), any())).thenReturn(queuedStatus(id));

        mvc.perform(post("/api/v1/analyses").cookie(sessionCookie(), csrf.cookie()).header(csrf.headerName(), csrf.token())
                        .contentType("application/json")
                        .content("{\"project_id\":\"" + USER_ID + "\",\"pull_request_number\":7,"
                                + "\"settings\":{\"rules\":{\"SEC-005\":{\"enabled\":false}}}}"))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", "/api/v1/analyses/" + id))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.status").value("queued"))
                .andExpect(jsonPath("$.progress.files_total").value(3));

        var captor = org.mockito.ArgumentCaptor.forClass(JsonNode.class);
        verify(analysisLaunches).start(eq(USER_ID), captor.capture());
        assertFalse(captor.getValue().path("settings").path("rules").path("SEC-005").path("enabled").asBoolean(true));
    }

    @Test
    void analysisLaunchErrorsUseApiFormat() throws Exception {
        activeSession();
        CsrfRequest csrf = csrf();
        when(analysisLaunches.start(eq(USER_ID), any())).thenThrow(ru.ssau.autoreview.service.AnalysisLaunchException.invalid(
                List.of(ru.ssau.autoreview.service.AnalysisLaunchException.field("pull_request_number", "required", "Выберите Pull Request"))));
        mvc.perform(post("/api/v1/analyses").cookie(sessionCookie(), csrf.cookie()).header(csrf.headerName(), csrf.token())
                        .contentType("application/json").content("{}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"))
                .andExpect(jsonPath("$.error.details.fields[0].path").value("pull_request_number"));

        when(analysisLaunches.start(eq(USER_ID), any())).thenThrow(ru.ssau.autoreview.service.AnalysisLaunchException.noSupportedFiles());
        mvc.perform(post("/api/v1/analyses").cookie(sessionCookie(), csrf.cookie()).header(csrf.headerName(), csrf.token())
                        .contentType("application/json").content("{}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("no_supported_files"));

        when(analysisLaunches.start(eq(USER_ID), any())).thenThrow(ru.ssau.autoreview.github.GithubException.prTooLarge());
        mvc.perform(post("/api/v1/analyses").cookie(sessionCookie(), csrf.cookie()).header(csrf.headerName(), csrf.token())
                        .contentType("application/json").content("{}"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.error.code").value("pr_too_large"));

        mvc.perform(post("/api/v1/analyses").cookie(sessionCookie(), csrf.cookie()).header(csrf.headerName(), csrf.token())
                        .contentType("application/json").content("{\"project_id\":"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void findingFixRequiresCsrfAndReturnsPatch() throws Exception {
        UUID finding = UUID.fromString("c1d2e3f4-0000-4000-8000-000000000012");
        activeSession();
        mvc.perform(post("/api/v1/findings/" + finding + "/fix").cookie(sessionCookie()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(fixService);

        CsrfRequest csrf = csrf();
        when(fixService.fix(finding, USER_ID, false)).thenReturn(new ru.ssau.autoreview.llm.fix.FixService.Result(
                ru.ssau.autoreview.entity.enums.FixStatus.verified, "--- a/A.java\n+++ b/A.java\n", "Готово."));
        mvc.perform(post("/api/v1/findings/" + finding + "/fix").cookie(sessionCookie(), csrf.cookie())
                        .header(csrf.headerName(), csrf.token()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("verified"))
                .andExpect(jsonPath("$.diff").value("--- a/A.java\n+++ b/A.java\n"));

        when(fixService.fix(finding, USER_ID, true)).thenThrow(new ru.ssau.autoreview.llm.fix.FixException(409,
                "source_unavailable", "Код файла больше не хранится."));
        mvc.perform(post("/api/v1/findings/" + finding + "/fix").cookie(sessionCookie(), csrf.cookie())
                        .header(csrf.headerName(), csrf.token()).contentType("application/json").content("{\"consent\":true}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("source_unavailable"));
    }

    @Test
    void analysisCancelReturnsCurrentStatusAndHidesForeignAnalysis() throws Exception {
        activeSession();
        CsrfRequest csrf = csrf();
        UUID id = UUID.fromString("c1d2e3f4-0000-4000-8000-000000000009");
        when(analysisLaunches.cancel(id, USER_ID)).thenReturn(queuedStatus(id));
        mvc.perform(post("/api/v1/analyses/" + id + "/cancel").cookie(sessionCookie(), csrf.cookie())
                        .header(csrf.headerName(), csrf.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()));

        UUID foreign = UUID.fromString("c1d2e3f4-0000-4000-8000-000000000010");
        when(analysisLaunches.cancel(foreign, USER_ID)).thenThrow(new jakarta.persistence.EntityNotFoundException());
        mvc.perform(post("/api/v1/analyses/" + foreign + "/cancel").cookie(sessionCookie(), csrf.cookie())
                        .header(csrf.headerName(), csrf.token()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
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
