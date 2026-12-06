package ru.ssau.autoreview.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Sort;
import ru.ssau.autoreview.dto.analysis.AnalysisReport.Status;
import ru.ssau.autoreview.dto.github.PullRequestFiles;
import ru.ssau.autoreview.entity.enums.CheckType;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.entity.enums.RuleCategory;
import ru.ssau.autoreview.github.GithubException;
import ru.ssau.autoreview.github.GithubPullRequestClient;
import ru.ssau.autoreview.repository.RuleRepository;
import ru.ssau.autoreview.service.ProjectAccessService.RepositoryAccess;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AnalysisLaunchServiceTests {
    static final UUID USER = UUID.fromString("3fbe8a41-5267-4d26-9afd-095efc376e70");
    static final UUID PROJECT = UUID.fromString("c1d2e3f4-0000-4000-8000-000000000001");
    static final UUID ANALYSIS = UUID.fromString("c1d2e3f4-0000-4000-8000-000000000002");
    static final RepositoryAccess ACCESS = new RepositoryAccess("acme/repo", 42, "developer");

    final ObjectMapper mapper = new ObjectMapper();
    final RuleRepository rules = mock(RuleRepository.class);
    final ProjectAccessService access = mock(ProjectAccessService.class);
    final GithubPullRequestClient github = mock(GithubPullRequestClient.class);
    final AnalysisStore store = mock(AnalysisStore.class);
    final AnalysisWorker worker = mock(AnalysisWorker.class);
    final AnalysisReportService reports = mock(AnalysisReportService.class);
    final AnalysisLaunchService service = new AnalysisLaunchService(rules, access, github, store, worker, reports,
            mock(ru.ssau.autoreview.llm.LlmService.class));
    final Status queued = mock(Status.class);

    @BeforeEach void setup() {
        when(rules.findAll(any(Sort.class))).thenReturn(List.of(
                AnalysisLaunchSettingsTests.rule("SEC-001", RuleCategory.Security, CheckType.STATIC),
                AnalysisLaunchSettingsTests.rule("SEC-005", RuleCategory.Security, CheckType.STATIC)));
        when(access.ownedRepository(PROJECT, USER)).thenReturn(ACCESS);
        when(store.create(eq(USER), eq(PROJECT), any(), any())).thenReturn(ANALYSIS);
        when(reports.status(ANALYSIS, USER)).thenReturn(queued);
    }

    static PullRequestFiles pr(int toCheck, List<PullRequestFiles.File> files) {
        return new PullRequestFiles("acme/repo", 7, "Оплата", "open", "feature", "main", "a".repeat(40), "b".repeat(40),
                "developer", Instant.parse("2026-11-26T00:00:00Z"),
                new PullRequestFiles.Totals(files.size(), toCheck, Map.of()), files, UUID.randomUUID());
    }

    static PullRequestFiles.File file(String path, String skip) {
        return new PullRequestFiles.File(path, null, "modified", 1, 0, 10L, skip == null ? Platform.java : null, skip,
                "c".repeat(40), List.of(1));
    }

    @Test void startsAnalysisWithFreshPullRequestAndQueuesWorker() throws Exception {
        var pr = pr(1, List.of(file("src/Main.java", null)));
        when(github.files(ACCESS, 7)).thenReturn(pr);

        var result = service.start(USER, mapper.readTree("{\"project_id\":\"" + PROJECT
                + "\",\"pull_request_number\":7,\"settings\":{\"rules\":{\"SEC-005\":{\"enabled\":false}}}}"));

        assertSame(queued, result);
        var launch = ArgumentCaptor.forClass(AnalysisLaunchSettings.class);
        verify(store).create(eq(USER), eq(PROJECT), same(pr), launch.capture());
        assertEquals(List.of("SEC-005"), launch.getValue().disabledRules());
        var job = ArgumentCaptor.forClass(AnalysisWorker.Job.class);
        verify(worker).submit(job.capture());
        assertEquals(ANALYSIS, job.getValue().analysisId());
        assertSame(pr, job.getValue().pr());
        assertEquals(ACCESS, job.getValue().access());
    }

    @Test void invalidBodyIsRejectedBeforeDatabaseAndGithub() throws Exception {
        for (String body : List.of("{}", "[]", "{\"project_id\":\"not-uuid\",\"pull_request_number\":7}",
                "{\"project_id\":\"" + PROJECT + "\",\"pull_request_number\":0}",
                "{\"project_id\":\"" + PROJECT + "\",\"pull_request_number\":\"7\"}",
                "{\"project_id\":\"" + PROJECT + "\",\"pull_request_number\":1.5}",
                "{\"project_id\":\"" + PROJECT + "\",\"pull_request_number\":7,\"settings\":{\"llm\":{\"enabled\":\"yes\"}}}")) {
            var error = assertThrows(AnalysisLaunchException.class, () -> service.start(USER, mapper.readTree(body)), body);
            assertEquals(422, error.status(), body);
        }
        verifyNoInteractions(access, github, store, worker);
    }

    @Test void foreignProjectIsNotFoundWithoutGithubCall() throws Exception {
        when(access.ownedRepository(PROJECT, USER)).thenThrow(new EntityNotFoundException());
        assertThrows(EntityNotFoundException.class, () -> service.start(USER,
                mapper.readTree("{\"project_id\":\"" + PROJECT + "\",\"pull_request_number\":7}")));
        verifyNoInteractions(github, store, worker);
    }

    @Test void pullRequestWithoutSupportedFilesIsRejected() throws Exception {
        when(github.files(ACCESS, 7)).thenReturn(pr(0, List.of(file("README.md", "not_java_ts"))));
        var error = assertThrows(AnalysisLaunchException.class, () -> service.start(USER,
                mapper.readTree("{\"project_id\":\"" + PROJECT + "\",\"pull_request_number\":7}")));
        assertEquals("no_supported_files", error.code());
        verifyNoInteractions(store, worker);
    }

    @Test void githubErrorsArePassedThrough() throws Exception {
        for (var exception : List.of(GithubException.prNotFound(), GithubException.prTooLarge(),
                GithubException.repositoryUnavailable(), GithubException.unavailable())) {
            doThrow(exception).when(github).files(ACCESS, 7); // when(...) здесь вызвал бы прошлую заглушку
            assertSame(exception, assertThrows(GithubException.class, () -> service.start(USER,
                    mapper.readTree("{\"project_id\":\"" + PROJECT + "\",\"pull_request_number\":7}"))));
        }
        verifyNoInteractions(store, worker);
    }

    @Test void cancelDelegatesToStoreAndReturnsStatus() {
        assertSame(queued, service.cancel(ANALYSIS, USER));
        verify(store).cancel(ANALYSIS, USER);
    }
}
