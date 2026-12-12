package ru.ssau.autoreview.controller;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ru.ssau.autoreview.dto.github.RepositoryItem;
import ru.ssau.autoreview.dto.github.RepositoryList;
import ru.ssau.autoreview.dto.project.CreateProjectRequest;
import ru.ssau.autoreview.dto.project.ProjectItem;
import ru.ssau.autoreview.dto.project.ProjectList;
import ru.ssau.autoreview.entity.User;
import ru.ssau.autoreview.entity.UserSession;
import ru.ssau.autoreview.github.GithubException;
import ru.ssau.autoreview.github.GithubPullRequestClient;
import ru.ssau.autoreview.repository.ProjectRepository;
import ru.ssau.autoreview.repository.UserRepository;
import ru.ssau.autoreview.repository.UserSessionRepository;
import ru.ssau.autoreview.security.SessionTokenService;
import ru.ssau.autoreview.service.DependencyHealthService;
import ru.ssau.autoreview.service.GithubRepositoryService;
import ru.ssau.autoreview.service.ProjectNameTakenException;
import ru.ssau.autoreview.service.ProjectService;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
class ProjectControllerTests {
    private static final UUID USER_ID = UUID.fromString("3fbe8a41-5267-4d26-9afd-095efc376e70");
    private static final UUID PROJECT_ID = UUID.fromString("7b8971f1-3323-4e4b-9118-2e00b8c71d62");
    private static final String SESSION_TOKEN = "c".repeat(64);
    private static final Instant ANALYZED = Instant.parse("2026-10-05T14:31:00Z");

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper jsonMapper;
    @Autowired private SessionTokenService tokens;

    @MockitoBean private ProjectService projectService;
    @MockitoBean private GithubRepositoryService repositoryService;
    @MockitoBean private ru.ssau.autoreview.service.AnalysisReportService analysisReports;
    @MockitoBean private ProjectRepository projectRepository;
    @MockitoBean private DependencyHealthService healthService;
    @MockitoBean private UserRepository userRepository;
    @MockitoBean private UserSessionRepository sessionRepository;
    @MockitoBean private GithubPullRequestClient pullRequestClient;
    @MockitoBean private ru.ssau.autoreview.service.CheckSettingsService checkSettingsService;
    @MockitoBean private ru.ssau.autoreview.repository.RuleRepository ruleRepository;
    @MockitoBean private ru.ssau.autoreview.service.AnalysisLaunchService analysisLaunches;
    @MockitoBean private ru.ssau.autoreview.service.AnalysisStore analysisStore;
    @MockitoBean private ru.ssau.autoreview.llm.LlmCacheService llmCache;
    @MockitoBean private ru.ssau.autoreview.llm.fix.FixService fixService;
    @MockitoBean private ru.ssau.autoreview.service.AnalysisWorker analysisWorker;
    @MockitoBean private ru.ssau.autoreview.service.FeedbackService feedbackService;
    @MockitoBean private ru.ssau.autoreview.service.SuppressionService suppressionService;
    @MockitoBean private ru.ssau.autoreview.service.QualityService qualityService;
    @MockitoBean private ru.ssau.autoreview.service.QualityAccess qualityAccess;

    private User currentUser;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        currentUser = new User(USER_ID, 1001L, "test-user", null, null, Instant.EPOCH, null);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(currentUser));
    }

    @Test
    @DisplayName("GET /api/v1/github/repositories: список и install_url, no-store")
    void repositories() throws Exception {
        activeSession();
        when(repositoryService.available(USER_ID)).thenReturn(new RepositoryList(
                List.of(new RepositoryItem("acme/shop-backend", true)),
                "https://github.com/apps/autoreview/installations/new"));

        mvc.perform(get("/api/v1/github/repositories").cookie(sessionCookie()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.items[0].full_name").value("acme/shop-backend"))
                .andExpect(jsonPath("$.items[0].private").value(true))
                .andExpect(jsonPath("$.install_url").value("https://github.com/apps/autoreview/installations/new"));
    }

    @Test
    @DisplayName("GET /api/v1/github/repositories: GitHub недоступен — 502 github_unavailable")
    void repositoriesGithubDown() throws Exception {
        activeSession();
        when(repositoryService.available(USER_ID)).thenThrow(GithubException.unavailable());
        mvc.perform(get("/api/v1/github/repositories").cookie(sessionCookie()))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error.code").value("github_unavailable"));
    }

    @Test
    @DisplayName("Без сессии все три метода — 401 auth_required")
    void withoutSession() throws Exception {
        mvc.perform(get("/api/v1/github/repositories")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth_required"));
        mvc.perform(get("/api/v1/projects")).andExpect(status().isUnauthorized());
        CsrfRequest csrf = fetchCsrf();
        mvc.perform(withCsrf(post("/api/v1/projects"), csrf, false)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"a\",\"repo_full_name\":\"acme/a\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(projectService, repositoryService);
    }

    @Test
    @DisplayName("GET /api/v1/projects: свои проекты, параметры q/page/page_size, null у last_analysis_at")
    void listProjects() throws Exception {
        activeSession();
        when(projectService.list(USER_ID, "shop", 2, 10)).thenReturn(new ProjectList(List.of(
                new ProjectItem(PROJECT_ID, "shop-backend", "acme/shop-backend", ANALYZED, PROJECT_ID, Instant.EPOCH),
                new ProjectItem(UUID.randomUUID(), "new", "acme/new", null, null, Instant.EPOCH)), 12, 2, 10));

        mvc.perform(get("/api/v1/projects").param("q", "shop").param("page", "2").param("page_size", "10")
                        .cookie(sessionCookie()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.items[0].id").value(PROJECT_ID.toString()))
                .andExpect(jsonPath("$.items[0].repo_full_name").value("acme/shop-backend"))
                .andExpect(jsonPath("$.items[0].last_analysis_at").value("2026-10-05T14:31:00Z"))
                .andExpect(jsonPath("$.items[0].last_analysis_id").value(PROJECT_ID.toString()))
                .andExpect(jsonPath("$.items[1].last_analysis_at").isEmpty())
                .andExpect(jsonPath("$.items[1].last_analysis_id").isEmpty())
                .andExpect(jsonPath("$.total").value(12))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.page_size").value(10));
    }

    @Test
    @DisplayName("GET /api/v1/projects: значения по умолчанию page=1, page_size=50; неверный page — 422")
    void listDefaultsAndValidation() throws Exception {
        activeSession();
        when(projectService.list(USER_ID, "", 1, 50)).thenReturn(new ProjectList(List.of(), 0, 1, 50));
        mvc.perform(get("/api/v1/projects").cookie(sessionCookie()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());

        when(projectService.list(USER_ID, "", 0, 50)).thenThrow(new IllegalArgumentException("page"));
        mvc.perform(get("/api/v1/projects").param("page", "0").cookie(sessionCookie()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
        mvc.perform(get("/api/v1/projects").param("page", "abc").cookie(sessionCookie()))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("POST /api/v1/projects: 201, Location и тело проекта")
    void createProject() throws Exception {
        activeSession();
        var request = new CreateProjectRequest("shop-backend", "acme/shop-backend");
        when(projectService.create(USER_ID, request)).thenReturn(
                new ProjectItem(PROJECT_ID, "shop-backend", "acme/shop-backend", null, null, Instant.EPOCH));

        mvc.perform(withCsrf(post("/api/v1/projects"), fetchCsrf(), true)
                        .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/projects/" + PROJECT_ID))
                .andExpect(jsonPath("$.id").value(PROJECT_ID.toString()))
                .andExpect(jsonPath("$.name").value("shop-backend"))
                .andExpect(jsonPath("$.repo_full_name").value("acme/shop-backend"));
    }

    @Test
    @DisplayName("POST /api/v1/projects: пустое название и плохой репозиторий — 422 с полями в snake_case")
    void createValidation() throws Exception {
        activeSession();
        mvc.perform(withCsrf(post("/api/v1/projects"), fetchCsrf(), true)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"   \",\"repo_full_name\":\"https://github.com/x\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"))
                .andExpect(jsonPath("$.error.details.fields[?(@.path=='name')].code").value("required"))
                .andExpect(jsonPath("$.error.details.fields[?(@.path=='repo_full_name')]").exists());

        mvc.perform(withCsrf(post("/api/v1/projects"), fetchCsrf(), true)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"" + "x".repeat(101) + "\",\"repo_full_name\":\"acme/a\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fields[0].code").value("out_of_range"));
        verifyNoInteractions(projectService);
    }

    @Test
    @DisplayName("POST /api/v1/projects: дубль названия — 409 conflict, репозиторий без App — 409 app_not_installed")
    void createConflicts() throws Exception {
        activeSession();
        when(projectService.create(eq(USER_ID), any())).thenThrow(new ProjectNameTakenException());
        mvc.perform(withCsrf(post("/api/v1/projects"), fetchCsrf(), true)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Shop\",\"repo_full_name\":\"acme/a\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("conflict"))
                .andExpect(jsonPath("$.error.message").value("Проект с таким названием уже есть"))
                .andExpect(jsonPath("$.error.details.fields[0].path").value("name"));

        when(projectService.create(eq(USER_ID), any())).thenThrow(GithubException.repositoryUnavailable());
        mvc.perform(withCsrf(post("/api/v1/projects"), fetchCsrf(), true)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Shop\",\"repo_full_name\":\"acme/a\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("app_not_installed"));
    }

    @Test
    @DisplayName("POST /api/v1/projects: без CSRF-токена — 403, сервис не вызывается")
    void createRequiresCsrf() throws Exception {
        activeSession();
        mvc.perform(post("/api/v1/projects").cookie(sessionCookie())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Shop\",\"repo_full_name\":\"acme/a\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(projectService);
    }

    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request, CsrfRequest csrf, boolean session) {
        return session ? request.cookie(sessionCookie(), csrf.cookie()).header(csrf.headerName(), csrf.token())
                : request.cookie(csrf.cookie()).header(csrf.headerName(), csrf.token());
    }

    private void activeSession() {
        when(sessionRepository.findByTokenHash(tokens.hashToken(SESSION_TOKEN))).thenReturn(Optional.of(
                new UserSession(UUID.randomUUID(), currentUser, tokens.hashToken(SESSION_TOKEN),
                        Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600), null)));
    }

    private Cookie sessionCookie() {
        return new Cookie("autoreview_session", SESSION_TOKEN);
    }

    private CsrfRequest fetchCsrf() throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/auth/csrf")).andExpect(status().isOk()).andReturn();
        JsonNode body = jsonMapper.readTree(result.getResponse().getContentAsString());
        Cookie cookie = result.getResponse().getCookie("XSRF-TOKEN");
        assertNotNull(cookie);
        return new CsrfRequest(cookie, body.get("header_name").asText(), body.get("token").asText());
    }

    private record CsrfRequest(Cookie cookie, String headerName, String token) {}
}
