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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import ru.ssau.autoreview.dto.github.PullRequestFiles;
import ru.ssau.autoreview.dto.github.PullRequestSource;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.github.GithubPullRequestClient;
import ru.ssau.autoreview.service.ProjectAccessService.RepositoryAccess;
import ru.ssau.autoreview.service.UserSessionService;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Отметки к замечаниям и подавления проекта на настоящих анализах PR (#114, #115). Примеры F-1…F-10 со страницы
 * «Требования к отметкам замечаний и подавлению».
 */
@SpringBootTest(properties = "autoreview.quality.team-logins=Feedback-Owner, someone-else")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Tag("postgres")
class FeedbackIntegrationTests {
    static final String REPO = "acme/feedback";
    static final String PATH = "src/Status.java";
    static final String BASE_SHA = "b".repeat(40);
    static final String BLOB_SHA = "c".repeat(40);
    /** REL-007 на строке 3: сравнение строк через ==. */
    static final String SOURCE = "class Status {\n  boolean paid(String status) {\n    return status == \"PAID\";\n  }\n}\n";

    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserSessionService sessions;
    @MockitoBean GithubPullRequestClient github;

    UUID owner;
    UUID stranger;
    UUID project;
    Cookie session;
    Cookie strangerSession;
    RepositoryAccess access;
    int shaCounter;

    @BeforeEach
    void createProject() {
        owner = UUID.randomUUID();
        stranger = UUID.randomUUID();
        project = UUID.randomUUID();
        long githubId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        jdbc.update("insert into users(id, github_id, login) values (?, ?, ?)", owner, githubId, "feedback-owner");
        jdbc.update("insert into users(id, github_id, login) values (?, ?, ?)", stranger,
                ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE), "feedback-stranger");
        jdbc.update("insert into projects(id, owner_id, name, repo_full_name) values (?, ?, ?, ?)",
                project, owner, "Feedback", REPO);
        session = new Cookie("autoreview_session", sessions.create(owner).token());
        strangerSession = new Cookie("autoreview_session", sessions.create(stranger).token());
        access = new RepositoryAccess(REPO, githubId, "feedback-owner");
    }

    @AfterEach
    void deleteProject() {
        jdbc.update("delete from projects where id = ?", project);
        jdbc.update("delete from users where id in (?, ?)", owner, stranger);
    }

    @Test
    void falsePositiveCreatesSuppressionThatCanBeListedAndRestored() throws Exception {
        String finding = onlyFinding(analyze(7, SOURCE));

        mvc.perform(write(post("/api/v1/findings/{id}/feedback", finding), session,
                        Map.of("type", "false_positive", "comment", "  статус приходит из enum  ")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("false_positive"))
                .andExpect(jsonPath("$.comment").value("статус приходит из enum"))
                .andExpect(jsonPath("$.updated_at").isNotEmpty());
        mvc.perform(get("/api/v1/findings/{id}", finding).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.feedback.type").value("false_positive"));

        JsonNode list = body(mvc.perform(get("/api/v1/projects/{id}/suppressions", project).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].rule_id").value("REL-007"))
                .andExpect(jsonPath("$.items[0].file").value(PATH))
                .andExpect(jsonPath("$.items[0].snippet").value("    return status == \"PAID\";"))
                .andExpect(jsonPath("$.items[0].comment").value("статус приходит из enum"))
                .andExpect(jsonPath("$.items[0].created_by.login").value("feedback-owner"))
                .andExpect(jsonPath("$.items[0].source.finding_id").value(finding))
                .andExpect(jsonPath("$.items[0].source.pr_number").value(7))
                .andReturn());
        String suppression = list.at("/items/0/id").asText();

        mvc.perform(write(delete("/api/v1/suppressions/{id}", suppression), strangerSession, null))
                .andExpect(status().isNotFound());
        mvc.perform(write(delete("/api/v1/suppressions/{id}", suppression), session, null))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/projects/{id}/suppressions", project).cookie(session))
                .andExpect(jsonPath("$.total").value(0));
        // F-5: отметка на исходном замечании остаётся
        mvc.perform(get("/api/v1/findings/{id}", finding).cookie(session))
                .andExpect(jsonPath("$.feedback.type").value("false_positive"));
    }

    @Test
    void changingAndRemovingMarkDeletesItsSuppression() throws Exception {
        String finding = onlyFinding(analyze(7, SOURCE));
        mark(finding, "false_positive");
        assertEquals(1, suppressionCount());

        // F-4: смена на «Исправлено»
        mvc.perform(write(post("/api/v1/findings/{id}/feedback", finding), session, Map.of("type", "fixed")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("fixed"))
                .andExpect(jsonPath("$.comment").isEmpty());
        assertEquals(0, suppressionCount());

        mark(finding, "false_positive");
        assertEquals(1, suppressionCount());
        // F-3: снятие отметки
        mvc.perform(write(delete("/api/v1/findings/{id}/feedback", finding), session, null))
                .andExpect(status().isNoContent());
        assertEquals(0, suppressionCount());
        mvc.perform(get("/api/v1/findings/{id}", finding).cookie(session))
                .andExpect(jsonPath("$.feedback").isEmpty());
        // Повторное снятие ничего не ломает
        mvc.perform(write(delete("/api/v1/findings/{id}/feedback", finding), session, null))
                .andExpect(status().isNoContent());
    }

    @Test
    void invalidRequestsAreRejected() throws Exception {
        String finding = onlyFinding(analyze(7, SOURCE));
        // F-8: чужое замечание
        mvc.perform(write(post("/api/v1/findings/{id}/feedback", finding), strangerSession, Map.of("type", "fixed")))
                .andExpect(status().isNotFound());
        mvc.perform(write(delete("/api/v1/findings/{id}/feedback", finding), strangerSession, null))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/projects/{id}/suppressions", project).cookie(strangerSession))
                .andExpect(status().isNotFound());
        // F-10: длинный комментарий
        mvc.perform(write(post("/api/v1/findings/{id}/feedback", finding), session,
                        Map.of("type", "false_positive", "comment", "x".repeat(501))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fields[0].path").value("comment"));
        mvc.perform(write(post("/api/v1/findings/{id}/feedback", finding), session, Map.of("comment", "без типа")))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(write(post("/api/v1/findings/{id}/feedback", finding), session, Map.of("type", "wrong")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/findings/{id}/feedback", finding).cookie(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"fixed\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(write(post("/api/v1/findings/{id}/feedback", UUID.randomUUID()), session, Map.of("type", "fixed")))
                .andExpect(status().isNotFound());
        assertEquals(0, (int) jdbc.queryForObject("select count(*) from feedback f join findings g on g.id = f.finding_id"
                + " join analyses a on a.id = g.analysis_id where a.project_id = ?", Integer.class, project));
    }

    @Test
    void falsePositiveSuppressesSameFindingInNextAnalysesOfProject() throws Exception {
        String finding = onlyFinding(analyze(7, SOURCE));
        mark(finding, "false_positive");

        // F-1: другой PR, строка сдвинулась на три строки вниз
        String next = analyze(8, "\n\n\n" + SOURCE);
        mvc.perform(get(next).cookie(session))
                .andExpect(jsonPath("$.summary.findings_total").value(0))
                .andExpect(jsonPath("$.summary.by_category.Reliability").value(0))
                .andExpect(jsonPath("$.summary.suppressed.feedback").value(1))
                .andExpect(jsonPath("$.summary.suppressed.comment").value(0));
        mvc.perform(get(next + "/findings").cookie(session)).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get(next + "/findings").cookie(session).param("include_suppressed", "true"))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].line_start").value(6))
                .andExpect(jsonPath("$.items[0].suppressed").value(true))
                .andExpect(jsonPath("$.items[0].suppression_reason").value("feedback"));
        mvc.perform(get(next + "/report.json").cookie(session))
                .andExpect(jsonPath("$.findings[0].suppression_reason").value("feedback"));

        // F-2: строку изменили, замечание снова видно
        String changed = analyze(8, SOURCE.replace("status == \"PAID\"", "status == \"PAID\" || status == \"OK\""));
        mvc.perform(get(changed).cookie(session))
                .andExpect(jsonPath("$.summary.findings_total").value(1))
                .andExpect(jsonPath("$.summary.suppressed.feedback").value(0));

        // F-3: после снятия отметки подавления нет
        mvc.perform(write(delete("/api/v1/findings/{id}/feedback", finding), session, null))
                .andExpect(status().isNoContent());
        mvc.perform(get(analyze(8, SOURCE)).cookie(session))
                .andExpect(jsonPath("$.summary.findings_total").value(1));
    }

    @Test
    void suppressionByCommentHasCommentReason() throws Exception {
        // F-9
        String source = SOURCE.replace("    return", "    // reviewer-ignore: REL-007 статус из enum\n    return");
        String analysis = analyze(7, source);
        mvc.perform(get(analysis).cookie(session))
                .andExpect(jsonPath("$.summary.findings_total").value(0))
                .andExpect(jsonPath("$.summary.suppressed.comment").value(1));
        mvc.perform(get(analysis + "/findings").cookie(session).param("include_suppressed", "true"))
                .andExpect(jsonPath("$.items[0].suppression_reason").value("comment"))
                .andExpect(jsonPath("$.items[0].found_again").value(false));
    }

    @Test
    void fixedMarkIsConfirmedWhenFindingDisappears() throws Exception {
        // F-6
        String finding = onlyFinding(analyze(9, SOURCE));
        mark(finding, "fixed");
        String next = analyze(9, SOURCE.replace("status == \"PAID\"", "\"PAID\".equals(status)"));
        mvc.perform(get(next).cookie(session))
                .andExpect(jsonPath("$.summary.findings_total").value(0))
                .andExpect(jsonPath("$.summary.fixes.confirmed").value(1))
                .andExpect(jsonPath("$.summary.fixes.found_again").value(0));
        mvc.perform(get("/api/v1/findings/{id}", finding).cookie(session))
                .andExpect(jsonPath("$.feedback.type").value("fixed"))
                .andExpect(jsonPath("$.feedback.fix_status").value("confirmed"));
        // Проверенная отметка больше не проверяется
        mvc.perform(get(analyze(9, SOURCE)).cookie(session))
                .andExpect(jsonPath("$.summary.fixes.confirmed").value(0))
                .andExpect(jsonPath("$.summary.fixes.found_again").value(0));
    }

    @Test
    void fixedMarkIsFoundAgainWhenFindingStays() throws Exception {
        // F-7
        String finding = onlyFinding(analyze(9, SOURCE));
        mark(finding, "fixed");
        // Другой PR не проверяет отметку
        mvc.perform(get(analyze(10, SOURCE)).cookie(session)).andExpect(jsonPath("$.summary.fixes.found_again").value(0));

        String next = analyze(9, SOURCE);
        mvc.perform(get(next).cookie(session))
                .andExpect(jsonPath("$.summary.findings_total").value(1))
                .andExpect(jsonPath("$.summary.fixes.found_again").value(1));
        mvc.perform(get(next + "/findings").cookie(session))
                .andExpect(jsonPath("$.items[0].found_again").value(true));
        mvc.perform(get("/api/v1/findings/{id}", finding).cookie(session))
                .andExpect(jsonPath("$.feedback.fix_status").value("found_again"));

        // Смена отметки сбрасывает результат проверки
        mvc.perform(write(post("/api/v1/findings/{id}/feedback", finding), session, Map.of("type", "false_positive")))
                .andExpect(jsonPath("$.fix_status").doesNotExist());
    }

    @Test
    void qualityPageIsHiddenFromUsersOutsideTeam() throws Exception {
        mvc.perform(get("/api/v1/quality/access").cookie(strangerSession))
                .andExpect(status().isOk()).andExpect(jsonPath("$.allowed").value(false));
        mvc.perform(get("/api/v1/quality/access").cookie(session)).andExpect(jsonPath("$.allowed").value(true));
        for (String path : List.of("/api/v1/quality/rules", "/api/v1/quality/rules/REL-007/trend", "/api/v1/quality/feedback",
                "/api/v1/quality/export/rules.csv", "/api/v1/quality/export/feedback.csv")) {
            mvc.perform(get(path).cookie(strangerSession)).andExpect(status().isNotFound());
        }
        mvc.perform(write(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(
                        "/api/v1/quality/feedback/{id}/review", UUID.randomUUID()), strangerSession,
                        Map.of("status", "rule_bug"))).andExpect(status().isNotFound());
    }

    @Test
    void trendSeparatesUtcWeeksFromAnalyzerVersions() throws Exception {
        String first = onlyFinding(analyze(21, SOURCE));
        String second = onlyFinding(analyze(22, SOURCE.replace("PAID", "DONE")));
        String third = onlyFinding(analyze(23, SOURCE.replace("PAID", "OPEN")));
        mark(first, "false_positive");
        mark(second, "fixed");
        // Версия меняется в середине недели. Третье замечание без отметки.
        setFindingTimeAndVersion(first, "2025-01-05T23:59:59Z", "1.0");
        setFindingTimeAndVersion(second, "2025-01-06T00:00:00Z", "1.0");
        setFindingTimeAndVersion(third, "2025-01-06T23:59:59Z", "1.1");

        JsonNode trend = body(mvc.perform(get("/api/v1/quality/rules/REL-007/trend").cookie(session)
                        .param("from", "2025-01-05").param("to", "2025-01-06"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(2, trend.path("by_week").size());
        assertEquals(2, trend.path("by_version").size());
        assertBucket(trend.at("/by_week/0"), "2024-12-30", 1, 1, 0, 1.0);
        assertBucket(trend.at("/by_week/1"), "2025-01-06", 2, 0, 1, 0.0);
        assertBucket(trend.at("/by_version/0"), "1.0", 2, 1, 1, 0.5);
        assertBucket(trend.at("/by_version/1"), "1.1", 1, 0, 0, null);
    }

    void setFindingTimeAndVersion(String finding, String time, String version) {
        UUID id = UUID.fromString(finding);
        jdbc.update("update findings set created_at = ?::timestamptz where id = ?", time, id);
        jdbc.update("update analyses set versions = jsonb_set(versions, '{static}', to_jsonb(?::text)) "
                + "where id = (select analysis_id from findings where id = ?)", version, id);
    }

    void assertBucket(JsonNode bucket, String key, int findings, int falsePositive, int fixed, Double rate) {
        assertEquals(key, bucket.path("key").asText());
        assertEquals(findings, bucket.path("findings").intValue());
        assertEquals(falsePositive, bucket.path("false_positive").intValue());
        assertEquals(fixed, bucket.path("fixed").intValue());
        assertEquals(json.valueToTree(rate), bucket.path("false_positive_rate"));
    }

    @Test
    void statisticsCountMarksAndQueueSupportsReview() throws Exception {
        JsonNode before = rel007(body(mvc.perform(get("/api/v1/quality/rules").cookie(session))
                .andExpect(status().isOk()).andReturn()));

        String falsePositive = onlyFinding(analyze(11, SOURCE));
        mvc.perform(write(post("/api/v1/findings/{id}/feedback", falsePositive), session,
                Map.of("type", "false_positive", "comment", "=HYPERLINK(\"http://x\")"))).andExpect(status().isOk());
        String fixed = onlyFinding(analyze(12, SOURCE.replace("\"PAID\"", "\"DONE\"")));
        mark(fixed, "fixed");
        // Решения модели: отклонила замечание, которое пользователь отметил ложным (согласие);
        // по исправленному не ответила (в согласие не входит).
        jdbc.update("update findings set verified = true, confidence = 0.30 where id = ?", UUID.fromString(falsePositive));
        jdbc.update("update findings set verified = false, confidence = 0.70 where id = ?", UUID.fromString(fixed));

        JsonNode after = rel007(body(mvc.perform(get("/api/v1/quality/rules").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.findings").isNumber())
                .andExpect(jsonPath("$.from").isNotEmpty())
                .andReturn()));
        assertEquals(before.path("findings").asLong() + 2, after.path("findings").asLong());
        assertEquals(before.path("false_positive").asLong() + 1, after.path("false_positive").asLong());
        assertEquals(before.path("fixed").asLong() + 1, after.path("fixed").asLong());
        assertEquals(before.path("unreviewed").asLong() + 1, after.path("unreviewed").asLong());
        assertEquals("Reliability", after.path("category").asText());
        assertEquals(before.at("/llm/rejected_and_false_positive").asLong() + 1, after.at("/llm/rejected_and_false_positive").asLong(),
                "модель отклонила, пользователь отметил ложным — это согласие");
        assertEquals(before.at("/llm/confirmed_but_false_positive").asLong(), after.at("/llm/confirmed_but_false_positive").asLong());
        assertEquals(before.at("/llm/rejected_but_fixed").asLong(), after.at("/llm/rejected_but_fixed").asLong(),
                "отметка без ответа модели не считается расхождением");
        assertEquals(before.at("/llm/no_answer").asLong() + 1, after.at("/llm/no_answer").asLong());

        mvc.perform(get("/api/v1/quality/rules/rel-007/trend").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rule_id").value("REL-007"))
                .andExpect(jsonPath("$.by_week").isNotEmpty())
                .andExpect(jsonPath("$.by_version[?(@.key == '" + ru.ssau.autoreview.service.AnalysisWorker.ANALYZER_VERSION
                        + "')]").isNotEmpty());

        JsonNode queue = body(mvc.perform(get("/api/v1/quality/feedback").cookie(session)
                        .param("rule_id", "REL-007").param("page_size", "100"))
                .andExpect(status().isOk()).andReturn());
        JsonNode item = find(queue, falsePositive);
        assertEquals("false_positive", item.path("type").asText());
        assertEquals(PATH, item.path("file").asText());
        assertEquals("acme/feedback", item.path("repo").asText());
        assertEquals(11, item.path("pr_number").asInt());
        assertEquals(true, item.path("review").isNull());
        assertEquals("rejected", item.path("llm_decision").asText());
        assertEquals(0.3, item.path("llm_confidence").asDouble());
        JsonNode all = body(mvc.perform(get("/api/v1/quality/feedback").cookie(session)
                .param("rule_id", "REL-007").param("type", "all").param("page_size", "100")).andReturn());
        assertEquals("no_answer", find(all, fixed).path("llm_decision").asText());
        assertEquals(true, find(all, fixed).path("llm_confidence").isNull(), "служебная уверенность не показывается");
        String feedbackId = item.path("id").asText();

        var put = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(
                "/api/v1/quality/feedback/{id}/review", feedbackId);
        mvc.perform(write(put, session, Map.of("status", "rule_bug", "issue_url", "javascript:alert(1)")))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(write(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(
                        "/api/v1/quality/feedback/{id}/review", feedbackId), session,
                        Map.of("status", "rule_bug", "issue_url", "https://github.com/acme/feedback/issues/1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("rule_bug"))
                .andExpect(jsonPath("$.reviewer").value("feedback-owner"));
        JsonNode reviewed = body(mvc.perform(get("/api/v1/quality/feedback").cookie(session)
                .param("rule_id", "REL-007").param("status", "rule_bug").param("page_size", "100")).andReturn());
        assertEquals("https://github.com/acme/feedback/issues/1", find(reviewed, falsePositive).at("/review/issue_url").asText());
        JsonNode fresh = body(mvc.perform(get("/api/v1/quality/feedback").cookie(session)
                .param("rule_id", "REL-007").param("page_size", "100")).andReturn());
        assertEquals(null, findOrNull(fresh, falsePositive), "разобранная отметка уходит из новых");

        String csv = mvc.perform(get("/api/v1/quality/export/feedback.csv").cookie(session).param("rule_id", "REL-007"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Content-Disposition", org.hamcrest.Matchers.containsString("attachment")))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        org.junit.jupiter.api.Assertions.assertTrue(csv.startsWith("\uFEFFfeedback_id,type,rule_id,severity,llm_decision"), csv);
        org.junit.jupiter.api.Assertions.assertTrue(csv.contains(",rejected,0.30,"), csv);
        org.junit.jupiter.api.Assertions.assertTrue(csv.contains("\"'=HYPERLINK(\"\"http://x\"\")\""),
                "формула экранирована апострофом: " + csv);
        org.junit.jupiter.api.Assertions.assertTrue(csv.contains("fixed"), csv);
        String rules = mvc.perform(get("/api/v1/quality/export/rules.csv").cookie(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        org.junit.jupiter.api.Assertions.assertTrue(rules.contains("\r\nREL-007,"), rules);

        mvc.perform(write(delete("/api/v1/quality/feedback/{id}/review", feedbackId), session, null))
                .andExpect(status().isNoContent());
        JsonNode reopened = body(mvc.perform(get("/api/v1/quality/feedback").cookie(session)
                .param("rule_id", "REL-007").param("page_size", "100")).andReturn());
        assertEquals(feedbackId, find(reopened, falsePositive).path("id").asText());

        mvc.perform(get("/api/v1/quality/rules").cookie(session).param("from", "2026-12-10").param("to", "2026-12-01"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/v1/quality/feedback").cookie(session).param("status", "unknown"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/v1/quality/rules/NOPE-1/trend").cookie(session)).andExpect(status().isNotFound());
        mvc.perform(write(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(
                        "/api/v1/quality/feedback/{id}/review", UUID.randomUUID()), session, Map.of("status", "duplicate")))
                .andExpect(status().isNotFound());
    }

    @Test
    void llmThresholdShowsWhatEachThresholdWouldHideOrLose() throws Exception {
        String falsePositive = onlyFinding(analyze(13, SOURCE));
        String fixed = onlyFinding(analyze(14, SOURCE.replace("\"PAID\"", "\"DONE\"")));
        String noAnswer = onlyFinding(analyze(15, SOURCE.replace("\"PAID\"", "\"NEW\"")));
        // Модель ответила: отклонила ложное (0.55), подтвердила настоящее (0.72).
        jdbc.update("update findings set verified = true, confidence = 0.55 where id = ?", UUID.fromString(falsePositive));
        jdbc.update("update findings set verified = true, confidence = 0.72 where id = ?", UUID.fromString(fixed));
        // Модель не ответила: verified=false и служебная уверенность 0.7 — в расчёт порога не входит.
        jdbc.update("update findings set verified = false, confidence = 0.70 where id = ?", UUID.fromString(noAnswer));
        JsonNode before = body(mvc.perform(get("/api/v1/quality/llm-threshold").cookie(session)).andReturn());
        mark(falsePositive, "false_positive");
        mark(fixed, "fixed");
        mark(noAnswer, "false_positive");

        JsonNode after = body(mvc.perform(get("/api/v1/quality/llm-threshold").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(9))
                .andExpect(jsonPath("$.items[2].threshold").value(0.6))
                .andExpect(jsonPath("$.items[2].current").value(true))
                .andReturn());
        assertEquals(before.path("false_positive").asLong() + 1, after.path("false_positive").asLong());
        assertEquals(before.path("fixed").asLong() + 1, after.path("fixed").asLong());
        assertEquals(before.path("no_answer").asLong() + 1, after.path("no_answer").asLong());
        assertEquals(before.at("/items/8/false_positive_hidden").asLong() + 1, after.at("/items/8/false_positive_hidden").asLong(),
                "отметка без ответа модели не попадает даже в порог 0.90");
        // Порог 0.60 скрыл бы ложное (0.55), порог 0.75 — ещё и настоящее (0.72)
        assertEquals(before.at("/items/2/false_positive_hidden").asLong() + 1, after.at("/items/2/false_positive_hidden").asLong());
        assertEquals(before.at("/items/2/fixed_lost").asLong(), after.at("/items/2/fixed_lost").asLong());
        assertEquals(before.at("/items/5/fixed_lost").asLong() + 1, after.at("/items/5/fixed_lost").asLong());
        assertEquals(0.75, after.at("/items/5/threshold").asDouble());
        mvc.perform(get("/api/v1/quality/llm-threshold").cookie(strangerSession)).andExpect(status().isNotFound());
    }

    static JsonNode rel007(JsonNode rules) {
        for (JsonNode item : rules.path("items")) if (item.path("rule_id").asText().equals("REL-007")) return item;
        throw new AssertionError("REL-007 нет в статистике: " + rules);
    }

    static JsonNode find(JsonNode queue, String findingId) {
        JsonNode item = findOrNull(queue, findingId);
        if (item == null) throw new AssertionError("Отметки к " + findingId + " нет в очереди: " + queue);
        return item;
    }

    static JsonNode findOrNull(JsonNode queue, String findingId) {
        for (JsonNode item : queue.path("items")) if (item.path("finding_id").asText().equals(findingId)) return item;
        return null;
    }

    // ---------------------------------------------------------------------------------------------------------

    void mark(String finding, String type) throws Exception {
        mvc.perform(write(post("/api/v1/findings/{id}/feedback", finding), session, Map.of("type", type)))
                .andExpect(status().isOk());
    }

    int suppressionCount() {
        return jdbc.queryForObject("select count(*) from suppressions where project_id = ?", Integer.class, project);
    }

    String onlyFinding(String analysis) throws Exception {
        JsonNode page = body(mvc.perform(get(analysis + "/findings").cookie(session).param("include_suppressed", "true"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(1, page.path("total").asInt(), page::toString);
        return page.at("/items/0/id").asText();
    }

    /** Запускает анализ PR с одним файлом {@link #PATH} и ждёт завершения. Возвращает адрес анализа. */
    String analyze(int prNumber, String source) throws Exception {
        String headSha = String.format("%040d", ++shaCounter + prNumber * 1000L);
        UUID snapshot = UUID.randomUUID();
        var file = new PullRequestFiles.File(PATH, null, "modified", 1, 0, (long) source.length(),
                Platform.java, null, BLOB_SHA, List.of(3));
        var pr = new PullRequestFiles(REPO, prNumber, "Feedback", "open", "feature", "master", headSha, BASE_SHA,
                "feedback-owner", Instant.now(), new PullRequestFiles.Totals(1, 1, Map.of()), List.of(file), snapshot);
        when(github.files(access, prNumber)).thenReturn(pr);
        when(github.source(access, prNumber, headSha, PATH, snapshot)).thenReturn(new PullRequestSource(PATH,
                headSha, BLOB_SHA, source.length(), Platform.java, source, List.of(3), BASE_SHA));

        String location = mvc.perform(write(post("/api/v1/analyses"), session, Map.of("project_id", project,
                        "pull_request_number", prNumber, "settings", Map.of("rules", Map.of()))))
                .andExpect(status().isAccepted()).andReturn().getResponse().getHeader("Location");
        JsonNode finished = await().atMost(Duration.ofSeconds(10)).until(() -> {
            JsonNode analysis = body(mvc.perform(get(location).cookie(session)).andExpect(status().isOk()).andReturn());
            return Set.of("completed", "failed", "cancelled").contains(analysis.path("status").asText()) ? analysis : null;
        }, Objects::nonNull);
        assertEquals("completed", finished.path("status").asText(), finished::toString);
        return location;
    }

    /** Запрос с сессией, CSRF-токеном и JSON-телом (если {@code body} не null). */
    MockHttpServletRequestBuilder write(MockHttpServletRequestBuilder request, Cookie user, Object body) throws Exception {
        MvcResult csrf = mvc.perform(get("/api/v1/auth/csrf").cookie(user)).andExpect(status().isOk()).andReturn();
        JsonNode token = body(csrf);
        request.cookie(user, csrf.getResponse().getCookie("XSRF-TOKEN"))
                .header(token.path("header_name").asText(), token.path("token").asText());
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
        return request;
    }

    JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsByteArray());
    }
}
