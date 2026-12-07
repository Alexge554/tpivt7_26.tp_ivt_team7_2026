package ru.ssau.autoreview;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import ru.ssau.autoreview.dto.github.PullRequestFiles;
import ru.ssau.autoreview.dto.github.PullRequestSource;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.github.GithubPullRequestClient;
import ru.ssau.autoreview.service.ProjectAccessService.RepositoryAccess;
import ru.ssau.autoreview.service.UserSessionService;

import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Tag("postgres")
class MaintainabilityAnalysisIntegrationTests {
    private static final String REPO = "acme/pr-review";
    private static final String PATH = "src/Branching.java";
    private static final int PR_NUMBER = 7;
    private static final String HEAD_SHA = "a".repeat(40);
    private static final String BASE_SHA = "b".repeat(40);
    private static final String BLOB_SHA = "c".repeat(40);
    private static final String DECLARATIONS = method("first", 10) + " " + method("second", 15);
    private static final String SOURCE = "class Branching {\n" + DECLARATIONS + "\n}\n";

    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserSessionService sessions;
    @MockitoBean GithubPullRequestClient github;

    private UUID owner;
    private UUID project;
    private Cookie session;

    @BeforeEach
    void createProjectAndPullRequest() {
        owner = UUID.randomUUID();
        project = UUID.randomUUID();
        long githubId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        String login = "mnt-integration";
        jdbc.update("insert into users(id, github_id, login) values (?, ?, ?)", owner, githubId, login);
        jdbc.update("insert into projects(id, owner_id, name, repo_full_name) values (?, ?, ?, ?)",
                project, owner, "MNT integration", REPO);
        session = new Cookie("autoreview_session", sessions.create(owner).token());

        var access = new RepositoryAccess(REPO, githubId, login);
        UUID snapshot = UUID.randomUUID();
        var file = new PullRequestFiles.File(PATH, null, "modified", 1, 0, (long) SOURCE.length(),
                Platform.java, null, BLOB_SHA, List.of(2));
        var pr = new PullRequestFiles(REPO, PR_NUMBER, "Branching", "open", "feature", "master", HEAD_SHA, BASE_SHA,
                login, Instant.now(), new PullRequestFiles.Totals(1, 1, Map.of()), List.of(file), snapshot);
        when(github.files(access, PR_NUMBER)).thenReturn(pr);
        when(github.source(access, PR_NUMBER, HEAD_SHA, PATH, snapshot)).thenReturn(new PullRequestSource(PATH,
                HEAD_SHA, BLOB_SHA, SOURCE.length(), Platform.java, SOURCE, List.of(2), BASE_SHA));
    }

    @AfterEach
    void deleteProjectAndOwner() {
        jdbc.update("delete from projects where id = ?", project);
        jdbc.update("delete from users where id = ?", owner);
    }

    @Test
    void enabledRulePublishesBothDeclarationsOnOneLineInReport() throws Exception {
        mvc.perform(get("/api/v1/projects/{id}/check-settings", project).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$..rules[?(@.code == 'MNT-001')].execution_available", contains(true)));

        String analysis = startAnalysis(true);
        mvc.perform(get(analysis).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.findings_total").value(2))
                .andExpect(jsonPath("$.summary.by_category.Maintainability").value(2))
                .andExpect(jsonPath("$.summary.by_severity.LOW").value(1))
                .andExpect(jsonPath("$.summary.by_severity.MEDIUM").value(1))
                .andExpect(jsonPath("$.summary.rules_not_implemented", not(hasItem("MNT-001"))))
                .andExpect(jsonPath("$.summary.rules_disabled.length()").value(0));

        MvcResult results = mvc.perform(get(analysis + "/findings").cookie(session)
                        .param("rule_id", "MNT-001").param("sort", "file"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].file").value(PATH))
                .andExpect(jsonPath("$.items[0].line_start").value(2))
                .andExpect(jsonPath("$.items[0].line_end").value(2))
                .andExpect(jsonPath("$.items[0].column_start").value(DECLARATIONS.indexOf("first") + 1))
                .andExpect(jsonPath("$.items[0].severity").value("LOW"))
                .andExpect(jsonPath("$.items[0].complexity").value(11))
                .andExpect(jsonPath("$.items[0].message").value(containsString("11")))
                .andExpect(jsonPath("$.items[0].recommendation").isNotEmpty())
                .andExpect(jsonPath("$.items[1].column_start").value(DECLARATIONS.indexOf("second") + 1))
                .andExpect(jsonPath("$.items[1].severity").value("MEDIUM"))
                .andExpect(jsonPath("$.items[1].complexity").value(16))
                .andReturn();

        String finding = body(results).at("/items/0/id").asText();
        mvc.perform(get("/api/v1/findings/{id}", finding).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.complexity").value(11));
        mvc.perform(get(analysis + "/report.json").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.findings[?(@.rule_id == 'MNT-001')].complexity", contains(16, 11)));
    }

    @Test
    void disabledRuleIsListedWithoutProducingFindings() throws Exception {
        String analysis = startAnalysis(false);
        mvc.perform(get(analysis).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.rules_disabled", contains("MNT-001")))
                .andExpect(jsonPath("$.summary.rules_not_implemented", not(hasItem("MNT-001"))))
                .andExpect(jsonPath("$.summary.by_category.Maintainability").value(0));
        mvc.perform(get(analysis + "/findings").cookie(session).param("rule_id", "MNT-001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
    }

    private String startAnalysis(boolean enabled) throws Exception {
        MvcResult csrf = mvc.perform(get("/api/v1/auth/csrf").cookie(session)).andExpect(status().isOk()).andReturn();
        JsonNode token = body(csrf);
        String location = mvc.perform(post("/api/v1/analyses").cookie(session, csrf.getResponse().getCookie("XSRF-TOKEN"))
                        .header(token.path("header_name").asText(), token.path("token").asText())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("project_id", project, "pull_request_number", PR_NUMBER,
                                "settings", Map.of("rules", Map.of("MNT-001", Map.of("enabled", enabled)))))))
                .andExpect(status().isAccepted()).andReturn().getResponse().getHeader("Location");

        JsonNode finished = await().atMost(Duration.ofSeconds(10)).until(() -> {
            JsonNode analysis = body(mvc.perform(get(location).cookie(session)).andExpect(status().isOk()).andReturn());
            return Set.of("completed", "failed", "cancelled").contains(analysis.path("status").asText()) ? analysis : null;
        }, Objects::nonNull);
        assertEquals("completed", finished.path("status").asText(), finished::toString);
        return location;
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsByteArray());
    }

    private static String method(String name, int branches) {
        return "int " + name + "(boolean branch) { int result = 0; " + "if (branch) result++; ".repeat(branches)
                + "return result; }";
    }
}
