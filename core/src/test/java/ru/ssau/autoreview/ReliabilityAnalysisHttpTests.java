package ru.ssau.autoreview;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.IntStream;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import ru.ssau.autoreview.dto.github.PullRequestFiles;
import ru.ssau.autoreview.dto.github.PullRequestSource;
import ru.ssau.autoreview.entity.Project;
import ru.ssau.autoreview.entity.User;
import ru.ssau.autoreview.entity.UserSession;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.github.GithubPullRequestClient;
import ru.ssau.autoreview.repository.ProjectRepository;
import ru.ssau.autoreview.repository.UserRepository;
import ru.ssau.autoreview.repository.UserSessionRepository;
import ru.ssau.autoreview.security.SessionTokenService;
import ru.ssau.autoreview.service.AnalysisSourceStorage;
import ru.ssau.autoreview.service.ProjectAccessService.RepositoryAccess;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "autoreview.llm.provider=none")
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Tag("postgres")
class ReliabilityAnalysisHttpTests {
    private static final String FIXTURE = "reliability-pr/";
    private static final String[] RULES = {"REL-001", "REL-003", "REL-004", "REL-005", "REL-006", "REL-007"};
    private static final String REPO = "example/reliability";
    private static final int PR = 54;
    private static final String HEAD = "a".repeat(40);
    private static final String BASE = "b".repeat(40);
    private static final String BLOB = "c".repeat(40);
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private UserRepository users;
    @Autowired private UserSessionRepository sessions;
    @Autowired private ProjectRepository projects;
    @Autowired private SessionTokenService tokens;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private AnalysisSourceStorage sources;
    @MockitoBean private GithubPullRequestClient github;

    private UUID userId;
    private Cookie session;
    private Cookie csrfCookie;
    private String csrfHeader;
    private String csrfToken;

    @AfterEach
    void cleanUp() {
        if (userId == null) return;
        for (UUID id : jdbc.queryForList("select id from analyses where owner_id = ?", UUID.class, userId)) {
            sources.delete(id);
        }
        jdbc.update("delete from analyses where owner_id = ?", userId);
        jdbc.update("delete from projects where owner_id = ?", userId);
        jdbc.update("delete from users where id = ?", userId);
    }

    @Test
    void checksCatalogueAndRunsSamePullRequestWithReliabilityEnabledAndDisabled() throws Exception {
        Project project = createProject();
        stubPullRequest(project.getOwner());
        mvc.perform(get("/api/v1/rules").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.category == 'Reliability' && @.available == true)].id",
                        containsInAnyOrder(RULES)))
                .andExpect(jsonPath("$.items[?(@.id == 'REL-002')].available").value(containsInAnyOrder(false)))
                .andExpect(jsonPath("$.items[?(@.id == 'REL-002')].check_type").value(containsInAnyOrder("llm")));

        String settingsPath = "/api/v1/projects/" + project.getId() + "/check-settings";
        JsonNode enabled = saveAndReadSettings(settingsPath, List.of("Security", "Reliability"));
        String enabledPath = runAnalysis(project, enabled);
        mvc.perform(get(enabledPath).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.by_category.Reliability").value(7))
                .andExpect(jsonPath("$.summary.rules_not_run_llm", containsInAnyOrder("SEC-003", "REL-002")));
        mvc.perform(get(enabledPath + "/findings").cookie(session).param("category", "Reliability"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(6))
                .andExpect(jsonPath("$.items[*].rule_id", containsInAnyOrder(RULES)))
                .andExpect(jsonPath("$.items[*].suppressed").value(containsInAnyOrder(false, false, false, false, false, false)));
        download(enabledPath)
                .andExpect(jsonPath("$.findings.length()").value(7))
                .andExpect(jsonPath("$.findings[?(@.rule_id == 'REL-007' && @.suppressed == true)].line_start")
                        .value(containsInAnyOrder(13)))
                .andExpect(jsonPath("$.findings[?(@.rule_id == 'REL-007' && @.suppressed == false)].line_start")
                        .value(containsInAnyOrder(10)));

        JsonNode disabled = saveAndReadSettings(settingsPath, List.of("Security"));
        for (String id : RULES) assertFalse(disabled.path("rules").path(id).path("enabled").asBoolean(true), id);
        String disabledPath = runAnalysis(project, disabled);
        mvc.perform(get(disabledPath).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.by_category.Reliability").value(0))
                .andExpect(jsonPath("$.summary.rules_disabled", hasItems(RULES)))
                .andExpect(jsonPath("$.summary.rules_not_run_llm", containsInAnyOrder("SEC-003", "REL-002")));
        mvc.perform(get(disabledPath + "/findings").cookie(session).param("category", "Reliability"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
        download(disabledPath).andExpect(jsonPath("$.findings").isEmpty());
    }

    private Project createProject() throws Exception {
        long githubId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        User user = users.saveAndFlush(new User(null, githubId, "reliability-test", null, null, Instant.now(), null));
        userId = user.getId();
        String token = tokens.generateToken();
        sessions.saveAndFlush(new UserSession(null, user, tokens.hashToken(token), Instant.now(),
                Instant.now().plusSeconds(120), null));
        session = new Cookie("autoreview_session", token);
        var csrf = mvc.perform(get("/api/v1/auth/csrf").cookie(session)).andExpect(status().isOk())
                .andReturn().getResponse();
        csrfCookie = csrf.getCookie("XSRF-TOKEN");
        JsonNode body = mapper.readTree(csrf.getContentAsByteArray());
        csrfHeader = body.path("header_name").asText();
        csrfToken = body.path("token").asText();
        Project project = BeanUtils.instantiateClass(Project.class);
        project.setOwner(user);
        project.setRepoFullName(REPO);
        project.setName("Reliability fixture");
        return projects.saveAndFlush(project);
    }

    private void stubPullRequest(User user) throws IOException {
        var access = new RepositoryAccess(REPO, user.getGithubId(), user.getLogin());
        UUID snapshot = UUID.randomUUID();
        var files = List.of(
                stubSource(access, snapshot, "Example.java", Platform.java),
                stubSource(access, snapshot, "Example.tsx", Platform.react));
        when(github.files(access, PR)).thenReturn(new PullRequestFiles(REPO, PR, "Reliability fixture", "open",
                "fixture", "main", HEAD, BASE, user.getLogin(), Instant.now(),
                new PullRequestFiles.Totals(2, 2, Map.of()), files, snapshot));
    }

    private PullRequestFiles.File stubSource(RepositoryAccess access, UUID snapshot, String name, Platform platform)
            throws IOException {
        String path = FIXTURE + name;
        String code;
        try (var stream = getClass().getResourceAsStream("/" + path)) {
            assertNotNull(stream, path);
            code = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        long size = code.getBytes(StandardCharsets.UTF_8).length;
        var changed = IntStream.rangeClosed(1, (int) code.lines().count()).boxed().toList();
        when(github.source(access, PR, HEAD, path, snapshot))
                .thenReturn(new PullRequestSource(path, HEAD, BLOB, size, platform, code, changed, BASE));
        return new PullRequestFiles.File(path, null, "added", changed.size(), 0, size, platform, null, BLOB, changed);
    }

    private JsonNode saveAndReadSettings(String path, List<String> categories) throws Exception {
        JsonNode saved = body(write(put(path), Map.of("categories", categories)).andExpect(status().isOk()));
        var read = mvc.perform(get(path).cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.categories[?(@.id == 'Reliability')].enabled")
                        .value(containsInAnyOrder(categories.contains("Reliability"))));
        JsonNode reloaded = body(read);
        JsonNode reliability = null;
        for (JsonNode category : reloaded.path("categories")) {
            if ("Reliability".equals(category.path("id").asText())) reliability = category;
        }
        assertNotNull(reliability);
        var executable = new ArrayList<String>();
        for (JsonNode rule : reliability.path("rules")) {
            if (rule.path("execution_available").asBoolean()) executable.add(rule.path("code").asText());
            if ("REL-002".equals(rule.path("code").asText())) {
                assertFalse(rule.path("available").asBoolean(true));
                assertFalse(rule.path("enabled").asBoolean(true));
            }
        }
        assertEquals(List.of(RULES), executable);
        assertEquals(saved.path("settings"), reloaded.path("settings"));
        return reloaded.path("settings");
    }

    private String runAnalysis(Project project, JsonNode settings) throws Exception {
        JsonNode launch = body(write(post("/api/v1/analyses"), Map.of("project_id", project.getId(),
                "pull_request_number", PR, "settings", settings)).andExpect(status().isAccepted()));
        String path = "/api/v1/analyses/" + UUID.fromString(launch.path("id").asText());
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        JsonNode status;
        do {
            status = body(mvc.perform(get(path).cookie(session)).andExpect(status().isOk()));
            if ("completed".equals(status.path("status").asText())) {
                assertEquals(PR, status.path("pull_request").path("number").asInt());
                return path;
            }
            assertTrue(List.of("queued", "running").contains(status.path("status").asText()), status.toString());
            Thread.sleep(100);
        } while (System.nanoTime() < deadline);
        return fail("Analysis timed out: " + status);
    }

    private ResultActions download(String path) throws Exception {
        return mvc.perform(get(path + "/report.json").cookie(session))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, startsWith("attachment")));
    }

    private ResultActions write(MockHttpServletRequestBuilder request, Object payload) throws Exception {
        return mvc.perform(request.cookie(session, csrfCookie).header(csrfHeader, csrfToken)
                .contentType("application/json").content(mapper.writeValueAsBytes(payload)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return mapper.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }
}
