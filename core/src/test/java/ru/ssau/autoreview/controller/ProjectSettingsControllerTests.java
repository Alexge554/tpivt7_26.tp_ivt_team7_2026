package ru.ssau.autoreview.controller;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.EntityNotFoundException;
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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import ru.ssau.autoreview.entity.User;
import ru.ssau.autoreview.entity.UserSession;
import ru.ssau.autoreview.github.GithubPullRequestClient;
import ru.ssau.autoreview.repository.AnalysisRepository;
import ru.ssau.autoreview.repository.ProjectRepository;
import ru.ssau.autoreview.repository.UserRepository;
import ru.ssau.autoreview.repository.UserSessionRepository;
import ru.ssau.autoreview.security.SessionTokenService;
import ru.ssau.autoreview.service.DependencyHealthService;
import ru.ssau.autoreview.service.ProjectSettingsService;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
class ProjectSettingsControllerTests {

    @MockitoBean
    private ru.ssau.autoreview.service.AnalysisReportService analysisReports;

    private static final UUID CURRENT_USER_ID = UUID.fromString("3fbe8a41-5267-4d26-9afd-095efc376e70");
    private static final UUID PROJECT_ID = UUID.fromString("7b8971f1-3323-4e4b-9118-2e00b8c71d62");
    private static final String SESSION_TOKEN = "b".repeat(64);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper jsonMapper;

    @Autowired
    private SessionTokenService tokens;

    @MockitoBean
    private ProjectSettingsService projectSettingsService;

    @MockitoBean
    private ru.ssau.autoreview.service.CheckSettingsService checkSettingsService;

    @MockitoBean
    private ru.ssau.autoreview.service.ProjectPullRequestService projectPullRequests;

    @MockitoBean
    private ProjectRepository projectRepository;

    @MockitoBean
    private AnalysisRepository analysisRepository;

    @MockitoBean
    private DependencyHealthService healthService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private UserSessionRepository sessionRepository;

    @MockitoBean
    private GithubPullRequestClient pullRequestClient;

    @MockitoBean
    private ru.ssau.autoreview.repository.RuleRepository ruleRepository;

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
        currentUser = new User(CURRENT_USER_ID, 1001L, "test-user", null, null, Instant.EPOCH, null);
        when(userRepository.findById(CURRENT_USER_ID)).thenReturn(Optional.of(currentUser));
    }

    @Test
    @DisplayName("GET /api/v1/projects/{id}/settings: успешное получение настроек проекта (200 OK, тело, Cache-Control: no-store)")
    void getSettings_success_returns200AndSettingsWithNoStoreCacheControl() throws Exception {
        activeSession();

        Map<String, Object> expectedSettings = Map.of(
                "rules", Map.of(
                        "SEC-001", Map.of("enabled", true),
                        "MNT-005", Map.of("enabled", false, "threshold", 10)
                ),
                "exclude", List.of("node_modules/**", "dist/**"),
                "default_exclude", true,
                "llm", Map.of(
                        "enabled", true,
                        "min_confidence", 0.7,
                        "max_requests", 150
                ),
                "fail_on", "high"
        );

        when(projectSettingsService.getSettings(PROJECT_ID, CURRENT_USER_ID)).thenReturn(expectedSettings);

        mvc.perform(get("/api/v1/projects/{id}/settings", PROJECT_ID)
                        .cookie(sessionCookie()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.rules.SEC-001.enabled").value(true))
                .andExpect(jsonPath("$.rules.MNT-005.enabled").value(false))
                .andExpect(jsonPath("$.rules.MNT-005.threshold").value(10))
                .andExpect(jsonPath("$.exclude[0]").value("node_modules/**"))
                .andExpect(jsonPath("$.exclude[1]").value("dist/**"))
                .andExpect(jsonPath("$.default_exclude").value(true))
                .andExpect(jsonPath("$.llm.enabled").value(true))
                .andExpect(jsonPath("$.llm.min_confidence").value(0.7))
                .andExpect(jsonPath("$.llm.max_requests").value(150))
                .andExpect(jsonPath("$.fail_on").value("high"));

        verify(projectSettingsService).getSettings(PROJECT_ID, CURRENT_USER_ID);
    }

    @Test
    @DisplayName("GET /api/v1/projects/{id}/settings: успешное получение пустых настроек (200 OK, пустой объект)")
    void getSettings_emptySettings_returns200AndEmptyMap() throws Exception {
        activeSession();

        when(projectSettingsService.getSettings(PROJECT_ID, CURRENT_USER_ID)).thenReturn(Map.of());

        mvc.perform(get("/api/v1/projects/{id}/settings", PROJECT_ID)
                        .cookie(sessionCookie()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$").isMap())
                .andExpect(jsonPath("$.rules").doesNotExist());

        verify(projectSettingsService).getSettings(PROJECT_ID, CURRENT_USER_ID);
    }

    @Test
    @DisplayName("GET /api/v1/projects/{id}/settings: запрос без аутентификации отклоняется (401 Unauthorized, auth_required)")
    void getSettings_withoutAuthentication_returns401Unauthorized() throws Exception {
        mvc.perform(get("/api/v1/projects/{id}/settings", PROJECT_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth_required"))
                .andExpect(jsonPath("$.error.message").isNotEmpty());

        verifyNoInteractions(projectSettingsService);
    }

    @Test
    @DisplayName("GET /api/v1/projects/{id}/settings: запрос с истекшей сессией отклоняется (401 Unauthorized, auth_required)")
    void getSettings_withExpiredSession_returns401Unauthorized() throws Exception {
        when(sessionRepository.findByTokenHash(tokens.hashToken(SESSION_TOKEN))).thenReturn(Optional.of(
                new UserSession(UUID.randomUUID(), currentUser, tokens.hashToken(SESSION_TOKEN),
                        Instant.EPOCH, Instant.EPOCH, null)));

        mvc.perform(get("/api/v1/projects/{id}/settings", PROJECT_ID)
                        .cookie(sessionCookie()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth_required"));

        verifyNoInteractions(projectSettingsService);
    }

    @Test
    @DisplayName("GET /api/v1/projects/{id}/settings: несуществующий или чужой проект возвращает 404 Not Found (not_found)")
    void getSettings_projectNotFoundOrForeignProject_returns404NotFound() throws Exception {
        activeSession();

        when(projectSettingsService.getSettings(PROJECT_ID, CURRENT_USER_ID))
                .thenThrow(new EntityNotFoundException("Проект не найден"));

        mvc.perform(get("/api/v1/projects/{id}/settings", PROJECT_ID)
                        .cookie(sessionCookie()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"))
                .andExpect(jsonPath("$.error.message").value("Объект не найден"))
                .andExpect(jsonPath("$.error.details").isMap());

        verify(projectSettingsService).getSettings(PROJECT_ID, CURRENT_USER_ID);
    }

    @Test
    @DisplayName("GET /api/v1/projects/{id}/settings: невалидный UUID в path variable возвращает 422 Unprocessable Entity (validation_error)")
    void getSettings_invalidUuidPathVariable_returns422ValidationError() throws Exception {
        activeSession();

        mvc.perform(get("/api/v1/projects/{id}/settings", "not-a-valid-uuid")
                        .cookie(sessionCookie()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"))
                .andExpect(jsonPath("$.error.message").value("Поля запроса не прошли проверку."))
                .andExpect(jsonPath("$.error.details.fields[0].path").value("id"))
                .andExpect(jsonPath("$.error.details.fields[0].code").value("invalid_type"))
                .andExpect(jsonPath("$.error.details.fields[0].message").value("Некорректный формат поля"));

        verifyNoInteractions(projectSettingsService);
    }

    @Test
    @DisplayName("PUT /api/v1/projects/{id}/settings: успешное сохранение настроек проекта (200 OK, тело, Cache-Control: no-store)")
    void saveSettings_success_returns200AndUpdatedSettings() throws Exception {
        activeSession();
        CsrfRequest csrf = fetchCsrf();

        Map<String, Object> newSettings = Map.of(
                "rules", Map.of("SEC-002", Map.of("enabled", true)),
                "fail_on", "medium"
        );

        doNothing().when(projectSettingsService).saveSettings(PROJECT_ID, CURRENT_USER_ID, newSettings);
        when(projectSettingsService.getSettings(PROJECT_ID, CURRENT_USER_ID)).thenReturn(newSettings);

        mvc.perform(put("/api/v1/projects/{id}/settings", PROJECT_ID)
                        .cookie(sessionCookie(), csrf.cookie())
                        .header(csrf.headerName(), csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(newSettings)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.rules.SEC-002.enabled").value(true))
                .andExpect(jsonPath("$.fail_on").value("medium"));

        verify(projectSettingsService).saveSettings(PROJECT_ID, CURRENT_USER_ID, newSettings);
        verify(projectSettingsService).getSettings(PROJECT_ID, CURRENT_USER_ID);
    }

    @Test
    @DisplayName("PUT /api/v1/projects/{id}/settings: запрос без аутентификации отклоняется (401 Unauthorized)")
    void saveSettings_withoutAuthentication_returns401Unauthorized() throws Exception {
        CsrfRequest csrf = fetchCsrf();

        mvc.perform(put("/api/v1/projects/{id}/settings", PROJECT_ID)
                        .cookie(csrf.cookie())
                        .header(csrf.headerName(), csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth_required"));

        verifyNoInteractions(projectSettingsService);
    }

    @Test
    @DisplayName("PUT /api/v1/projects/{id}/settings: несуществующий проект возвращает 404 Not Found")
    void saveSettings_projectNotFound_returns404NotFound() throws Exception {
        activeSession();
        CsrfRequest csrf = fetchCsrf();

        Map<String, Object> newSettings = Map.of("fail_on", "low");

        org.mockito.Mockito.doThrow(new EntityNotFoundException("Проект не найден"))
                .when(projectSettingsService).saveSettings(PROJECT_ID, CURRENT_USER_ID, newSettings);

        mvc.perform(put("/api/v1/projects/{id}/settings", PROJECT_ID)
                        .cookie(sessionCookie(), csrf.cookie())
                        .header(csrf.headerName(), csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(newSettings)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));

        verify(projectSettingsService).saveSettings(PROJECT_ID, CURRENT_USER_ID, newSettings);
        verify(projectSettingsService, never()).getSettings(any(), any());
    }

    @Test
    @DisplayName("PUT /api/v1/projects/{id}/settings: невалидный UUID в path variable возвращает 422 Unprocessable Entity")
    void saveSettings_invalidUuidPathVariable_returns422ValidationError() throws Exception {
        activeSession();
        CsrfRequest csrf = fetchCsrf();

        mvc.perform(put("/api/v1/projects/{id}/settings", "bad-uuid")
                        .cookie(sessionCookie(), csrf.cookie())
                        .header(csrf.headerName(), csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"))
                .andExpect(jsonPath("$.error.details.fields[0].code").value("invalid_type"));

        verifyNoInteractions(projectSettingsService);
    }

    @Test
    void checkCategoriesRequireLogin() throws Exception {
        mvc.perform(get("/api/v1/projects/{id}/check-settings", PROJECT_ID))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(checkSettingsService);
    }

    @Test
    void checkCategoriesRejectEmptySelectionAndRequireCsrf() throws Exception {
        activeSession();
        mvc.perform(put("/api/v1/projects/{id}/check-settings", PROJECT_ID)
                        .cookie(sessionCookie()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categories\":[\"Security\"]}"))
                .andExpect(status().isForbidden());
        var csrf = fetchCsrf();
        mvc.perform(put("/api/v1/projects/{id}/check-settings", PROJECT_ID)
                        .cookie(sessionCookie(), csrf.cookie()).header(csrf.headerName(), csrf.token())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"categories\":[]}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fields[0].path").value("categories"));
        verifyNoInteractions(checkSettingsService);
    }

    @Test
    void checkCategoriesSaveReturnsLaunchSettings() throws Exception {
        activeSession();
        var csrf = fetchCsrf();
        var categories = java.util.Set.of(ru.ssau.autoreview.entity.enums.RuleCategory.Security);
        when(checkSettingsService.save(PROJECT_ID, CURRENT_USER_ID, categories)).thenReturn(
                new ru.ssau.autoreview.service.CheckSettingsService.Response(List.of(),
                        Map.of("rules", Map.of("REL-001", Map.of("enabled", false))), "Рекомендация"));
        mvc.perform(put("/api/v1/projects/{id}/check-settings", PROJECT_ID)
                        .cookie(sessionCookie(), csrf.cookie()).header(csrf.headerName(), csrf.token())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"categories\":[\"Security\"]}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.settings.rules.REL-001.enabled").value(false));
        verify(checkSettingsService).save(PROJECT_ID, CURRENT_USER_ID, categories);
    }

    @Test
    void checkCategoriesStorageFailureIsRetryableAndDoesNotLeakDetails() throws Exception {
        activeSession();
        when(checkSettingsService.get(PROJECT_ID, CURRENT_USER_ID)).thenThrow(
                new org.springframework.dao.DataAccessResourceFailureException("private connection details"));
        mvc.perform(get("/api/v1/projects/{id}/check-settings", PROJECT_ID).cookie(sessionCookie()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("storage_unavailable"))
                .andExpect(jsonPath("$.error.message").value(
                        "Не удалось получить или сохранить настройки. Повторите попытку позже."));
    }

    @Test
    void prPreviewAndSourceRequireLoginAndValidateArguments() throws Exception {
        mvc.perform(get("/api/v1/projects/{id}/pull-requests/7/files", PROJECT_ID))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/projects/{id}/pull-requests/7/files/source", PROJECT_ID)
                        .param("head_sha", "a".repeat(40)).param("path", "Main.java"))
                .andExpect(status().isUnauthorized());
        activeSession();
        mvc.perform(get("/api/v1/projects/{id}/pull-requests/0/files", PROJECT_ID).cookie(sessionCookie()))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/v1/projects/{id}/pull-requests/7/files/source", PROJECT_ID).cookie(sessionCookie())
                        .param("head_sha", "main").param("path", "Main.java"))
                .andExpect(status().isUnprocessableEntity());
        verifyNoInteractions(projectPullRequests);
    }

    @Test
    void sourceHttpContractReturnsPinnedCodeAndChangedLines() throws Exception {
        activeSession();
        var source = new ru.ssau.autoreview.dto.github.PullRequestSource("Main.java", "a".repeat(40),
                "b".repeat(40), 4, ru.ssau.autoreview.entity.enums.Platform.java, "new\n", List.of(1), "c".repeat(40));
        var snapshotId = UUID.randomUUID();
        when(projectPullRequests.source(PROJECT_ID, CURRENT_USER_ID, 7, "a".repeat(40), "Main.java", snapshotId))
                .thenReturn(source);
        mvc.perform(get("/api/v1/projects/{id}/pull-requests/7/files/source", PROJECT_ID).cookie(sessionCookie())
                        .param("head_sha", "a".repeat(40)).param("path", "Main.java")
                        .param("snapshot_id", snapshotId.toString()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.head_sha").value("a".repeat(40)))
                .andExpect(jsonPath("$.source").value("new\n"))
                .andExpect(jsonPath("$.changed_lines[0]").value(1))
                .andExpect(jsonPath("$.base_sha").value("c".repeat(40)))
                .andExpect(jsonPath("$.changed_ranges[0].start").value(1))
                .andExpect(jsonPath("$.changed_ranges[0].end").value(1));
    }

    @Test
    void previewErrorsUseCommonEnvelope() throws Exception {
        activeSession();
        when(projectPullRequests.files(PROJECT_ID, CURRENT_USER_ID, 7))
                .thenThrow(ru.ssau.autoreview.github.GithubException.prChanged());
        mvc.perform(get("/api/v1/projects/{id}/pull-requests/7/files", PROJECT_ID).cookie(sessionCookie()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("pull_request_changed"));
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
        MvcResult result = mvc.perform(get("/api/v1/auth/csrf"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = jsonMapper.readTree(result.getResponse().getContentAsString());
        Cookie cookie = result.getResponse().getCookie("XSRF-TOKEN");
        assertNotNull(cookie);
        return new CsrfRequest(cookie, body.get("header_name").asText(), body.get("token").asText());
    }

    private record CsrfRequest(Cookie cookie, String headerName, String token) {
    }
}
