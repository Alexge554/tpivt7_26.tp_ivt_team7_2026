package ru.ssau.autoreview.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.BeanUtils;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.entity.Analysis;
import ru.ssau.autoreview.entity.AnalysisFile;
import ru.ssau.autoreview.entity.Feedback;
import ru.ssau.autoreview.entity.Finding;
import ru.ssau.autoreview.entity.Project;
import ru.ssau.autoreview.entity.Rule;
import ru.ssau.autoreview.entity.User;
import ru.ssau.autoreview.entity.enums.AnalysisSource;
import ru.ssau.autoreview.entity.enums.AnalysisStatus;
import ru.ssau.autoreview.entity.enums.FeedbackType;
import ru.ssau.autoreview.entity.enums.FixCheck;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.entity.enums.Severity;
import ru.ssau.autoreview.entity.enums.SuppressionReason;
import ru.ssau.autoreview.repository.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static ru.ssau.autoreview.service.AnalysisLaunchServiceTests.*;

class AnalysisStoreTests {
    final AnalysisRepository analyses = mock(AnalysisRepository.class);
    final AnalysisFileRepository files = mock(AnalysisFileRepository.class);
    final FindingRepository findings = mock(FindingRepository.class);
    final ProjectRepository projects = mock(ProjectRepository.class);
    final UserRepository users = mock(UserRepository.class);
    final RuleRepository rules = mock(RuleRepository.class);
    final SuppressionRepository suppressions = mock(SuppressionRepository.class);
    final FeedbackRepository feedback = mock(FeedbackRepository.class);
    final AnalysisStore store = new AnalysisStore(analyses, files, findings, projects, users, rules, suppressions, feedback);
    Analysis analysis;

    @BeforeEach void setup() {
        analysis = BeanUtils.instantiateClass(Analysis.class);
        analysis.setId(ANALYSIS);
        analysis.setStatus(AnalysisStatus.queued);
        when(analyses.findLockedById(ANALYSIS)).thenReturn(Optional.of(analysis));
        when(analyses.findLockedOwned(eq(ANALYSIS), eq(USER), any())).thenReturn(Optional.of(analysis));
        when(files.save(any())).thenAnswer(call -> call.getArgument(0));
        when(rules.getReferenceById(anyString())).thenAnswer(call -> BeanUtils.instantiateClass(Rule.class));
    }

    @Test void createStoresQueuedWebAnalysisWithSnapshotAndUpdatesProject() {
        var project = BeanUtils.instantiateClass(Project.class);
        project.setRepoFullName("acme/repo");
        when(projects.findByIdAndOwner_Id(PROJECT, USER)).thenReturn(Optional.of(project));
        when(users.getReferenceById(USER)).thenReturn(BeanUtils.instantiateClass(User.class));
        when(analyses.save(any())).thenAnswer(call -> { Analysis saved = call.getArgument(0); saved.setId(ANALYSIS); return saved; });
        var launch = new AnalysisLaunchSettings(Map.of("rules", Map.of("SEC-005", Map.of("enabled", false))),
                java.util.Set.of("SEC-001"), List.of("SEC-005"), List.of());
        var pr = pr(1, List.of(file("src/Main.java", null)));

        assertEquals(ANALYSIS, store.create(USER, PROJECT, pr, launch));

        var saved = ArgumentCaptor.forClass(Analysis.class);
        verify(analyses).save(saved.capture());
        var value = saved.getValue();
        assertEquals(AnalysisStatus.queued, value.getStatus());
        assertEquals(AnalysisSource.web, value.getSource());
        assertEquals("acme/repo", value.getRepoFullName());
        assertEquals(7, value.getPrNumber());
        assertEquals(pr.head_sha(), value.getHeadSha());
        assertEquals("Оплата", value.getPrTitle());
        assertEquals(1, value.getFilesTotal());
        assertFalse(value.isLlmEnabled());
        assertEquals(launch.settings(), value.getSettings());
        assertEquals(value.getCreatedAt(), project.getLastAnalysisAt());
    }

    @Test void createRejectsForeignProject() {
        when(projects.findByIdAndOwner_Id(PROJECT, USER)).thenReturn(Optional.empty());
        assertThrows(EntityNotFoundException.class, () -> store.create(USER, PROJECT, pr(1, List.of()),
                new AnalysisLaunchSettings(Map.of(), java.util.Set.of("SEC-001"), List.of(), List.of())));
        verify(analyses, never()).save(any());
    }

    @Test void statusTransitionsFollowLifecycle() {
        assertFalse(store.complete(ANALYSIS, Map.of()), "queued нельзя завершить без запуска");
        assertTrue(store.begin(ANALYSIS));
        assertEquals(AnalysisStatus.running, analysis.getStatus());
        assertNotNull(analysis.getStartedAt());
        assertFalse(store.begin(ANALYSIS), "повторный запуск");
        assertTrue(store.complete(ANALYSIS, Map.of("findings_total", 0)));
        assertEquals(AnalysisStatus.completed, analysis.getStatus());
        assertNotNull(analysis.getFinishedAt());

        assertFalse(store.fail(ANALYSIS, "internal_error", "x"), "итоговый статус не меняется");
        store.cancel(ANALYSIS, USER);
        assertEquals(AnalysisStatus.completed, analysis.getStatus());
    }

    @Test void cancelStopsActiveAnalysisAndLaterResultsAreIgnored() {
        store.cancel(ANALYSIS, USER);
        assertEquals(AnalysisStatus.cancelled, analysis.getStatus());
        assertFalse(store.begin(ANALYSIS));

        analysis.setStatus(AnalysisStatus.running);
        store.cancel(ANALYSIS, USER);
        assertFalse(store.saveFile(ANALYSIS, "src/A.java", Platform.java,
                new AnalysisSourceStorage.Stored(null, "d".repeat(64), 1), List.of()));
        assertFalse(store.complete(ANALYSIS, Map.of()));
        assertFalse(store.fail(ANALYSIS, "internal_error", "x"));
        verifyNoInteractions(files, findings);
    }

    @Test void cancelOfForeignOrExpiredAnalysisIsNotFound() {
        when(analyses.findLockedOwned(eq(ANALYSIS), eq(USER), any())).thenReturn(Optional.empty());
        assertThrows(EntityNotFoundException.class, () -> store.cancel(ANALYSIS, USER));
    }

    @Test void saveFileStoresFileFindingsAndProgress() {
        analysis.setStatus(AnalysisStatus.running);
        var found = new SecurityFinding("SEC-001", "Security", Severity.HIGH, 1.0, null, "src/A.java", 3, 3,
                "x".repeat(300), "Секрет в коде", null, null, false);

        assertTrue(store.saveFile(ANALYSIS, "src/A.java", Platform.java,
                new AnalysisSourceStorage.Stored(ANALYSIS + "/" + "d".repeat(64), "d".repeat(64), 120), List.of(found)));

        var file = ArgumentCaptor.forClass(AnalysisFile.class);
        verify(files).save(file.capture());
        assertEquals("src/A.java", file.getValue().getPath());
        assertEquals(120, file.getValue().getSizeBytes());
        assertEquals(ANALYSIS + "/" + "d".repeat(64), file.getValue().getStorageKey());
        var finding = ArgumentCaptor.forClass(Finding.class);
        verify(findings).save(finding.capture());
        assertEquals(200, finding.getValue().getSnippet().length());
        assertEquals("", finding.getValue().getRecommendation());
        assertEquals(new BigDecimal("1.00"), finding.getValue().getConfidence());
        assertTrue(finding.getValue().getFingerprint().matches("[0-9a-f]{64}"));
        assertEquals(1, analysis.getFilesDone());
    }

    @Test void saveFileStoresSuppressionReasonAndFoundAgain() {
        analysis.setStatus(AnalysisStatus.running);
        var plain = new SecurityFinding("REL-001", "Reliability", Severity.MEDIUM, 1.0, null, "src/A.java", 3, 3,
                "catch (Exception e) {}", "Пустой catch", "", null, false);
        var byComment = new SecurityFinding("REL-007", "Reliability", Severity.MEDIUM, 1.0, null, "src/A.java", 4, 4,
                "a == \"x\"", "==", "", null, true);
        var byFeedback = plain.suppressedByFeedback().markedFoundAgain();

        store.saveFile(ANALYSIS, "src/A.java", Platform.java,
                new AnalysisSourceStorage.Stored(ANALYSIS + "/" + "d".repeat(64), "d".repeat(64), 120),
                List.of(plain, byComment, byFeedback));

        var saved = ArgumentCaptor.forClass(Finding.class);
        verify(findings, times(3)).save(saved.capture());
        var values = saved.getAllValues();
        assertNull(values.get(0).getSuppressionReason());
        assertFalse(values.get(0).isFoundAgain());
        assertEquals(SuppressionReason.comment, values.get(1).getSuppressionReason());
        assertTrue(values.get(2).isSuppressed());
        assertEquals(SuppressionReason.feedback, values.get(2).getSuppressionReason());
        assertTrue(values.get(2).isFoundAgain());
    }

    @Test void recordFixesSetsStatusOnlyForUncheckedFixedMarks() {
        Feedback confirmed = mark(FeedbackType.fixed, null);
        Feedback again = mark(FeedbackType.fixed, null);
        Feedback changed = mark(FeedbackType.false_positive, null);
        Feedback checked = mark(FeedbackType.fixed, FixCheck.confirmed);
        when(feedback.findAllById(any())).thenReturn(List.of(confirmed, again, changed, checked));
        when(analyses.getReferenceById(ANALYSIS)).thenReturn(analysis);

        store.recordFixes(ANALYSIS, java.util.Set.of(confirmed.getId(), changed.getId(), checked.getId()),
                java.util.Set.of(again.getId()));

        assertEquals(FixCheck.confirmed, confirmed.getFixStatus());
        assertNotNull(confirmed.getFixCheckedAt());
        assertSame(analysis, confirmed.getFixCheckedAnalysis());
        assertEquals(FixCheck.found_again, again.getFixStatus());
        assertNull(changed.getFixStatus());
        assertNull(checked.getFixCheckedAt(), "уже проверенная отметка не меняется");
    }

    @Test void recordFixesWithoutMarksDoesNotTouchDatabase() {
        store.recordFixes(ANALYSIS, java.util.Set.of(), java.util.Set.of());
        verifyNoInteractions(feedback);
    }

    static Feedback mark(FeedbackType type, FixCheck status) {
        Feedback mark = BeanUtils.instantiateClass(Feedback.class);
        mark.setId(UUID.randomUUID());
        mark.setType(type);
        mark.setFixStatus(status);
        return mark;
    }

    @Test void fingerprintIgnoresLineShiftAndWhitespace() {
        assertEquals(AnalysisStore.fingerprint("SEC-001", "a.ts", "  const  token = 'x';"),
                AnalysisStore.fingerprint("SEC-001", "a.ts", "const token = 'x';"));
        assertNotEquals(AnalysisStore.fingerprint("SEC-001", "a.ts", "x"), AnalysisStore.fingerprint("SEC-001", "b.ts", "x"));
    }

    @Test void restartFailsOnlyActiveAnalyses() {
        var running = BeanUtils.instantiateClass(Analysis.class);
        running.setId(UUID.randomUUID());
        running.setStatus(AnalysisStatus.running);
        when(analyses.findAllByStatusIn(any())).thenReturn(List.of(analysis, running));
        when(analyses.findLockedById(running.getId())).thenReturn(Optional.of(running));

        assertEquals(2, store.failInterrupted());
        assertEquals(AnalysisStatus.failed, analysis.getStatus());
        assertEquals("analysis_interrupted", running.getErrorCode());
    }

    @Test void createStoresLlmModeAndConsent() {
        var project = BeanUtils.instantiateClass(Project.class);
        project.setRepoFullName("acme/repo");
        when(projects.findByIdAndOwner_Id(PROJECT, USER)).thenReturn(Optional.of(project));
        when(users.getReferenceById(USER)).thenReturn(BeanUtils.instantiateClass(User.class));
        when(analyses.save(any())).thenAnswer(call -> call.getArgument(0));
        var launch = new AnalysisLaunchSettings(Map.of("rules", Map.of(), "llm", Map.of("enabled", true, "consent", true)),
                java.util.Set.of("SEC-001"), List.of(), List.of(), new AnalysisLaunchSettings.Llm(true, true, "cloud"));

        store.create(USER, PROJECT, pr(1, List.of(file("src/Main.java", null))), launch);

        var saved = ArgumentCaptor.forClass(Analysis.class);
        verify(analyses).save(saved.capture());
        assertTrue(saved.getValue().isLlmEnabled());
        assertTrue(saved.getValue().isLlmConsent());
        assertEquals(ru.ssau.autoreview.entity.enums.LlmProviderKind.cloud, saved.getValue().getLlmProviderKind());
    }

    @Test void recordsLlmStatsOnlyForRunningAnalysis() {
        analysis.setStatus(AnalysisStatus.running);
        analysis.setVersions(new java.util.HashMap<>(Map.of("analyzer", "static-mvp-1")));
        var stats = new ru.ssau.autoreview.llm.LlmSession.Stats(true, 12, 3, "cloud",
                Map.of("provider", "deepseek", "model", "deepseek-flash", "prompts", List.of("SEC-004/verify.v1+schema.v1")));
        assertTrue(store.recordLlm(ANALYSIS, stats));
        assertEquals(Boolean.TRUE, analysis.getLlmAvailable());
        assertEquals(12, analysis.getLlmRequests());
        assertEquals(3, analysis.getLlmCacheHits());
        assertEquals("static-mvp-1", analysis.getVersions().get("analyzer"));
        assertEquals("deepseek", ((Map<?, ?>) analysis.getVersions().get("llm")).get("provider"));

        analysis.setStatus(AnalysisStatus.cancelled);
        assertFalse(store.recordLlm(ANALYSIS, new ru.ssau.autoreview.llm.LlmSession.Stats(false, 1, 0, "cloud", Map.of())));
        assertEquals(12, analysis.getLlmRequests());
    }
}
