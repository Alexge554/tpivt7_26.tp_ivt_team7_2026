package ru.ssau.autoreview;

import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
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
import com.fasterxml.jackson.databind.ObjectMapper;
import ru.ssau.autoreview.analysis.AccessibilityAnalyzer;
import ru.ssau.autoreview.dto.github.PullRequestFiles;
import ru.ssau.autoreview.dto.github.PullRequestSource;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.github.GithubPullRequestClient;
import ru.ssau.autoreview.service.ProjectAccessService.RepositoryAccess;
import ru.ssau.autoreview.service.UserSessionService;

import static org.awaitility.Awaitility.await;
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
class AccessibilityAnalysisIntegrationTests {
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserSessionService sessions;
    @MockitoBean GithubPullRequestClient github;

    @Test
    void changedJsxFindingsReachReportAndRespectDisabledRules() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID project = UUID.randomUUID();
        long githubId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        String login = "a11y-integration";
        String repo = "acme/accessibility";
        jdbc.update("insert into users(id, github_id, login) values (?, ?, ?)", owner, githubId, login);
        try {
            jdbc.update("insert into projects(id, owner_id, name, repo_full_name) values (?, ?, ?, ?)",
                    project, owner, "Accessibility integration", repo);
            Cookie session = new Cookie("autoreview_session", sessions.create(owner).token());
            String source = """
                    export const View = () => <>
                      <img src={oldPhoto} />
                      <img src={photo} />
                      <div onClick={open}>Open</div>
                      <input placeholder="Email" />
                      <button><Icon /></button>
                      <a onClick={logout}>Logout</a>
                      <div tabIndex={3}>Focus</div>
                    </>;
                    """;
            String path = "src/View.tsx";
            String head = "a".repeat(40), base = "b".repeat(40), blob = "c".repeat(40);
            var changed = List.of(3, 4, 5, 6, 7, 8);
            UUID snapshot = UUID.randomUUID();
            var access = new RepositoryAccess(repo, githubId, login);
            var file = new PullRequestFiles.File(path, null, "modified", 6, 0,
                    (long) source.length(), Platform.react, null, blob, changed);
            when(github.files(access, 7)).thenReturn(new PullRequestFiles(repo, 7, "React", "open", "feature",
                    "master", head, base, login, Instant.now(), new PullRequestFiles.Totals(1, 1, Map.of()),
                    List.of(file), snapshot));
            when(github.source(access, 7, head, path, snapshot)).thenReturn(
                    new PullRequestSource(path, head, blob, source.length(), Platform.react, source, changed, base));

            String analysis = launch(session, project, Map.of());
            mvc.perform(get(analysis + "/findings").cookie(session).param("category", "Accessibility").param("sort", "file"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(6))
                    .andExpect(jsonPath("$.items[0].file").value(path))
                    .andExpect(jsonPath("$.items[0].line_start").value(3));
            mvc.perform(get(analysis + "/report.json").cookie(session))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.analysis.summary.by_category.Accessibility").value(6))
                    .andExpect(jsonPath("$.findings[?(@.category == 'Accessibility')].rule_id",
                            org.hamcrest.Matchers.containsInAnyOrder(AccessibilityAnalyzer.SUPPORTED_RULES.toArray(String[]::new))));

            Map<String, Map<String, Boolean>> disabled = new java.util.HashMap<>();
            AccessibilityAnalyzer.SUPPORTED_RULES.forEach(rule -> disabled.put(rule, Map.of("enabled", false)));
            String second = launch(session, project, disabled);
            mvc.perform(get(second + "/findings").cookie(session).param("category", "Accessibility"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
            mvc.perform(get(second).cookie(session)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.summary.rules_disabled",
                            org.hamcrest.Matchers.containsInAnyOrder(AccessibilityAnalyzer.SUPPORTED_RULES.toArray(String[]::new))));
        } finally {
            jdbc.update("delete from projects where id = ?", project);
            jdbc.update("delete from users where id = ?", owner);
        }
    }

    private String launch(Cookie session, UUID project, Map<String, ?> rules) throws Exception {
        var csrf = mvc.perform(get("/api/v1/auth/csrf").cookie(session)).andExpect(status().isOk()).andReturn().getResponse();
        var token = json.readTree(csrf.getContentAsByteArray());
        String location = mvc.perform(post("/api/v1/analyses").cookie(session, csrf.getCookie("XSRF-TOKEN"))
                        .header(token.path("header_name").asText(), token.path("token").asText())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("project_id", project, "pull_request_number", 7,
                                "settings", Map.of("rules", rules)))))
                .andExpect(status().isAccepted()).andReturn().getResponse().getHeader("Location");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            var response = mvc.perform(get(location).cookie(session)).andExpect(status().isOk()).andReturn().getResponse();
            var result = json.readTree(response.getContentAsByteArray());
            assertEquals("completed", result.path("status").asText(), result::toString);
        });
        return location;
    }
}
