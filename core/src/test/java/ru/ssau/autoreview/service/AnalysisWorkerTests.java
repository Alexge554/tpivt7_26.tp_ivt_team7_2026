package ru.ssau.autoreview.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import ru.ssau.autoreview.analysis.MaintainabilityAnalyzer;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.dto.github.PullRequestFiles;
import ru.ssau.autoreview.dto.github.PullRequestSource;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.github.GithubException;
import ru.ssau.autoreview.github.GithubPullRequestClient;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static ru.ssau.autoreview.service.AnalysisLaunchServiceTests.ACCESS;
import static ru.ssau.autoreview.service.AnalysisLaunchServiceTests.ANALYSIS;
import static ru.ssau.autoreview.service.AnalysisLaunchServiceTests.file;
import static ru.ssau.autoreview.service.AnalysisLaunchServiceTests.pr;

class AnalysisWorkerTests {
    static final String SECRET = "class Example {\n String password = \"secret123456\";\n}\n";
    static final String CLEAN = "class Clean {}\n";

    final AnalysisStore store = mock(AnalysisStore.class);
    final GithubPullRequestClient github = mock(GithubPullRequestClient.class);
    final AnalysisSourceStorage sources = mock(AnalysisSourceStorage.class);
    final ru.ssau.autoreview.llm.LlmCacheService llmCache = mock(ru.ssau.autoreview.llm.LlmCacheService.class);
    final ru.ssau.autoreview.repository.RuleRepository ruleRepository = mock(ru.ssau.autoreview.repository.RuleRepository.class);
    final AnalysisWorker worker = worker(new ru.ssau.autoreview.llm.StubLlmProvider());

    AnalysisWorker worker(ru.ssau.autoreview.llm.LlmProvider provider) {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var catalog = new ru.ssau.autoreview.llm.prompt.PromptCatalog(mapper);
        var service = new ru.ssau.autoreview.llm.LlmService(provider, new ru.ssau.autoreview.llm.LlmGateway(provider, 2),
                llmCache, catalog, 200);
        var verifier = new ru.ssau.autoreview.llm.LlmVerifier(service, catalog,
                new ru.ssau.autoreview.llm.prompt.PromptBuilder(catalog, mapper), ruleRepository);
        return new AnalysisWorker(store, github, sources, new SecurityAnalysisService(), new ReliabilityAnalysisService(),
                new MaintainabilityAnalyzer(10, 15, 5), verifier, 1);
    }
    final AnalysisLaunchSettings launch = new AnalysisLaunchSettings(Map.of("rules", Map.of()),
            Set.of("SEC-001", "SEC-005", "REL-001", "REL-007", "SEC-011"), List.of("SEC-004"), List.of("REL-002"));
    PullRequestFiles pr;

    @BeforeEach void setup() {
        pr = pr(2, List.of(file("src/Secret.java", null), file("README.md", "not_java_ts"), file("src/Clean.java", null)));
        when(store.begin(ANALYSIS)).thenReturn(true);
        when(store.running(ANALYSIS)).thenReturn(true);
        when(store.saveFile(eq(ANALYSIS), anyString(), any(), any(), anyList())).thenReturn(true);
        when(sources.write(eq(ANALYSIS), anyString())).thenAnswer(call ->
                new AnalysisSourceStorage.Stored(null, "d".repeat(64), ((String) call.getArgument(1)).length()));
        source("src/Secret.java", SECRET, pr.snapshot_id());
        source("src/Clean.java", CLEAN, pr.snapshot_id());
    }

    private void source(String path, String text, UUID snapshot) {
        when(github.source(ACCESS, 7, pr.head_sha(), path, snapshot)).thenReturn(new PullRequestSource(path, pr.head_sha(),
                "c".repeat(40), text.length(), Platform.java, text, List.of(1), pr.base_sha()));
    }

    private AnalysisWorker.Job job() {
        return new AnalysisWorker.Job(ANALYSIS, ACCESS, pr, launch);
    }

    @Test
    void accessibilityDoesNotConfirmAnUnchangedFindingAsFixed() {
        String path = "src/View.tsx";
        String text = "const View = () => <>\n<img src={photo} />\n<div>New</div>\n</>;\n";
        pr = pr(1, List.of(new PullRequestFiles.File(path, null, "modified", 1, 0,
                (long) text.length(), Platform.react, null, "c".repeat(40), List.of(3))));
        source(path, text, pr.snapshot_id());
        var mark = new AnalysisStore.FixMark(UUID.randomUUID(), "A11Y-001", path,
                AnalysisStore.fingerprint("A11Y-001", path, "<img src={photo} />"));
        when(store.uncheckedFixes(ANALYSIS)).thenReturn(List.of(mark));
        var settings = new AnalysisLaunchSettings(Map.of(), Set.of("A11Y-001"), List.of(), List.of());
        worker.run(new AnalysisWorker.Job(ANALYSIS, ACCESS, pr, settings));
        verify(store).saveFile(eq(ANALYSIS), eq(path), eq(Platform.react), any(), eq(List.of()));
        verify(store).recordFixes(ANALYSIS, Set.of(), Set.of());
        verify(store).complete(eq(ANALYSIS), anyMap());
    }

    @Test @SuppressWarnings("unchecked")
    void analyzesSupportedFilesStoresFindingsAndCompletesWithSummary() {
        worker.run(job());

        var findings = ArgumentCaptor.forClass(List.class);
        verify(store).saveFile(eq(ANALYSIS), eq("src/Secret.java"), eq(Platform.java), any(), findings.capture());
        List<SecurityFinding> secret = findings.getValue();
        assertEquals(1, secret.size());
        assertEquals("SEC-001", secret.getFirst().ruleId());
        assertEquals(2, secret.getFirst().lineStart());
        verify(store).saveFile(eq(ANALYSIS), eq("src/Clean.java"), eq(Platform.java), any(), eq(List.of()));
        verify(store, never()).saveFile(any(), eq("README.md"), any(), any(), any());

        var summary = ArgumentCaptor.forClass(Map.class);
        verify(store).complete(eq(ANALYSIS), summary.capture());
        Map<String, Object> value = summary.getValue();
        assertEquals(2, value.get("files_analyzed"));
        assertEquals(1, value.get("findings_total"));
        assertEquals(List.of(Map.of("file", "README.md", "reason", "not_java_ts")), value.get("files_skipped"));
        assertEquals(1, ((Map<String, Integer>) value.get("by_category")).get("Security"));
        assertEquals(List.of("SEC-004"), value.get("rules_disabled"));
        assertEquals(List.of("REL-002"), value.get("rules_not_run_llm"));
        assertEquals(List.of("SEC-011"), value.get("rules_not_implemented"));
        verify(store, never()).fail(any(), any(), any());
    }

    @Test @SuppressWarnings("unchecked")
    void projectSuppressionsAndFixedMarksAreAppliedToNewAnalysis() {
        String mixed = "class Access {\n String password = \"secret123456\";\n void f(String role) {\n"
                + "  try { check(); } catch (Exception e) {}\n  if (role == \"ADMIN\") { grant(); }\n"
                + "  // reviewer-ignore: REL-007 сравнение с литералом-константой\n  if (role == \"X\") { deny(); }\n }\n}\n";
        source("src/Secret.java", mixed, pr.snapshot_id());
        String path = "src/Secret.java";
        when(store.suppressedKeys(ANALYSIS)).thenReturn(Set.of(AnalysisStore.key("REL-007",
                AnalysisStore.fingerprint("REL-007", path, "  if (role == \"ADMIN\") { grant(); }"))));
        UUID foundAgain = UUID.randomUUID();
        UUID confirmed = UUID.randomUUID();
        UUID ruleDisabled = UUID.randomUUID();
        UUID fileGone = UUID.randomUUID();
        when(store.uncheckedFixes(ANALYSIS)).thenReturn(List.of(
                new AnalysisStore.FixMark(foundAgain, "REL-001", path,
                        AnalysisStore.fingerprint("REL-001", path, "try { check(); } catch (Exception e) {}")),
                new AnalysisStore.FixMark(confirmed, "SEC-001", "src/Clean.java", "e".repeat(64)),
                new AnalysisStore.FixMark(ruleDisabled, "REL-003", path, "f".repeat(64)),
                new AnalysisStore.FixMark(fileGone, "SEC-001", "src/Gone.java", "a".repeat(64))));

        worker.run(job());

        var findings = ArgumentCaptor.forClass(List.class);
        verify(store).saveFile(eq(ANALYSIS), eq(path), eq(Platform.java), any(), findings.capture());
        List<SecurityFinding> found = findings.getValue();
        assertEquals(List.of("SEC-001@2:null:null", "REL-001@4:null:true", "REL-007@5:feedback:null",
                        "REL-007@7:comment:null"),
                found.stream().map(f -> f.ruleId() + "@" + f.lineStart() + ":" + f.reason() + ":" + f.foundAgain()).toList());
        verify(store).recordFixes(ANALYSIS, Set.of(confirmed), Set.of(foundAgain));
        var summary = ArgumentCaptor.forClass(Map.class);
        verify(store).complete(eq(ANALYSIS), summary.capture());
        Map<String, Object> value = summary.getValue();
        assertEquals(2, value.get("findings_total"), "подавленные не входят в итоги");
        assertEquals(1, ((Map<String, Integer>) value.get("by_category")).get("Reliability"));
        assertEquals(Map.of("comment", 1, "feedback", 1), value.get("suppressed"));
        assertEquals(Map.of("confirmed", 1, "found_again", 1), value.get("fixes"));
    }

    @Test @SuppressWarnings("unchecked")
    void reliabilityFindingsAreStoredWithSecurityAndCountedInSummary() {
        String mixed = "class Access {\n String password = \"secret123456\";\n void f(String role) {\n"
                + "  try { check(); } catch (Exception e) {}\n  if (role == \"ADMIN\") { grant(); }\n }\n}\n";
        source("src/Secret.java", mixed, pr.snapshot_id());

        worker.run(job());

        var findings = ArgumentCaptor.forClass(List.class);
        verify(store).saveFile(eq(ANALYSIS), eq("src/Secret.java"), eq(Platform.java), any(), findings.capture());
        List<SecurityFinding> found = findings.getValue();
        assertEquals(List.of("SEC-001@2", "REL-001@4", "REL-007@5"),
                found.stream().map(f -> f.ruleId() + "@" + f.lineStart()).toList());
        assertEquals("Reliability", found.get(1).category());

        var summary = ArgumentCaptor.forClass(Map.class);
        verify(store).complete(eq(ANALYSIS), summary.capture());
        Map<String, Object> value = summary.getValue();
        assertEquals(3, value.get("findings_total"));
        assertEquals(1, ((Map<String, Integer>) value.get("by_category")).get("Security"));
        assertEquals(2, ((Map<String, Integer>) value.get("by_category")).get("Reliability"));
        assertEquals(List.of("SEC-011"), value.get("rules_not_implemented"));
    }

    @Test @SuppressWarnings("unchecked")
    void performanceFindingsAreStoredAndCountedInSummary() {
        String loops = "class Users {\n  private final UserRepository userRepository;\n  String names(List<Long> ids) {\n"
                + "    String csv = \"\";\n    for (Long id : ids) {\n      csv += userRepository.findById(id).orElseThrow().getName();\n"
                + "    }\n    return csv;\n  }\n}\n";
        source("src/Secret.java", loops, pr.snapshot_id());
        var withPerformance = new AnalysisLaunchSettings(Map.of("rules", Map.of()), Set.of("PERF-001", "PERF-006"),
                List.of(), List.of("REL-002"));

        worker.run(new AnalysisWorker.Job(ANALYSIS, ACCESS, pr, withPerformance));

        var findings = ArgumentCaptor.forClass(List.class);
        verify(store).saveFile(eq(ANALYSIS), eq("src/Secret.java"), eq(Platform.java), any(), findings.capture());
        List<SecurityFinding> found = findings.getValue();
        assertEquals(List.of("PERF-001@6:MEDIUM", "PERF-006@6:LOW"),
                found.stream().map(f -> f.ruleId() + "@" + f.lineStart() + ":" + f.severity()).toList());
        assertEquals("Performance", found.getFirst().category());
        var summary = ArgumentCaptor.forClass(Map.class);
        verify(store).complete(eq(ANALYSIS), summary.capture());
        assertEquals(2, ((Map<String, Integer>) summary.getValue().get("by_category")).get("Performance"));
        assertEquals(List.of(), summary.getValue().get("rules_not_implemented"));
    }

    @Test void disabledPerformanceRulesAreNotRun() {
        source("src/Secret.java", "class A { void f() { for (Long id : ids) repo.findById(id); } }\n", pr.snapshot_id());
        var disabled = new AnalysisLaunchSettings(Map.of("rules", Map.of()), Set.of("SEC-001"), List.of("PERF-001"), List.of("REL-002"));
        worker.run(new AnalysisWorker.Job(ANALYSIS, ACCESS, pr, disabled));
        verify(store).saveFile(eq(ANALYSIS), eq("src/Secret.java"), eq(Platform.java), any(), eq(List.of()));
    }

    @Test @SuppressWarnings("unchecked")
    void serverSecurityFindingsAreStoredAndCountedInSummary() {
        String sql = "class Users {\n  List<User> find(@RequestParam String email) {\n"
                + "    String query = \"SELECT * FROM users WHERE email = '\" + email + \"'\";\n"
                + "    return jdbcTemplate.query(query, mapper);\n  }\n}\n";
        source("src/Secret.java", sql, pr.snapshot_id());
        var withSql = new AnalysisLaunchSettings(Map.of("rules", Map.of()), Set.of("SEC-002", "SEC-006", "SEC-007",
                "SEC-008", "SEC-010"), List.of(), List.of("REL-002"));

        worker.run(new AnalysisWorker.Job(ANALYSIS, ACCESS, pr, withSql));

        var findings = ArgumentCaptor.forClass(List.class);
        verify(store).saveFile(eq(ANALYSIS), eq("src/Secret.java"), eq(Platform.java), any(), findings.capture());
        List<SecurityFinding> found = findings.getValue();
        assertEquals(List.of("SEC-002@4:CRITICAL"),
                found.stream().map(f -> f.ruleId() + "@" + f.lineStart() + ":" + f.severity()).toList());
        assertTrue(found.getFirst().message().contains("строке 3"));
        var summary = ArgumentCaptor.forClass(Map.class);
        verify(store).complete(eq(ANALYSIS), summary.capture());
        Map<String, Object> value = summary.getValue();
        assertEquals(1, value.get("findings_total"));
        assertEquals(1, ((Map<String, Integer>) value.get("by_category")).get("Security"));
        assertEquals(1, ((Map<String, Integer>) value.get("by_severity")).get("CRITICAL"));
        assertEquals(List.of(), value.get("rules_not_implemented"));
    }

    @Test @SuppressWarnings("unchecked")
    void disabledServerSecurityRulesAreNotRun() {
        source("src/Secret.java", "class A {\n  void f(String host) throws Exception {\n"
                + "    new ProcessBuilder(\"sh\", \"-c\", \"ping \" + host).start();\n  }\n}\n", pr.snapshot_id());
        var disabled = new AnalysisLaunchSettings(Map.of("rules", Map.of()), Set.of("SEC-001", "SEC-002"),
                List.of("SEC-006"), List.of("REL-002"));
        worker.run(new AnalysisWorker.Job(ANALYSIS, ACCESS, pr, disabled));
        verify(store).saveFile(eq(ANALYSIS), eq("src/Secret.java"), eq(Platform.java), any(), eq(List.of()));
        var summary = ArgumentCaptor.forClass(Map.class);
        verify(store).complete(eq(ANALYSIS), summary.capture());
        assertEquals(List.of("SEC-006"), summary.getValue().get("rules_disabled"));
    }

    @Test void disabledReliabilityRulesAreNotRun() {
        var securityOnly = new AnalysisLaunchSettings(Map.of("rules", Map.of()), Set.of("SEC-001"),
                List.of("REL-001", "REL-007"), List.of("REL-002"));
        source("src/Secret.java", "class A { void f() { try { x(); } catch (Exception e) {} } }\n", pr.snapshot_id());
        worker.run(new AnalysisWorker.Job(ANALYSIS, ACCESS, pr, securityOnly));
        verify(store).saveFile(eq(ANALYSIS), eq("src/Secret.java"), eq(Platform.java), any(), eq(List.of()));
    }

    @Test @SuppressWarnings("unchecked")
    void staticComplexityAndAdviceArePreservedWhenLlmIsEnabled() {
        String complex = "class Branching {\n  void route(boolean retry) {\n"
                + "    if (retry) work();\n".repeat(10) + "  }\n}\n";
        source("src/Secret.java", complex, pr.snapshot_id());
        var llmWorker = worker(new ru.ssau.autoreview.llm.StubLlmProvider("stub-model", request ->
                "{\"message\":\"Изменённое описание\",\"recommendation\":\"Изменённая рекомендация\",\"quote\":\"if (retry) work();\"}"));
        var launch = new AnalysisLaunchSettings(Map.of(), Set.of("MNT-001"), List.of(), List.of(),
                new AnalysisLaunchSettings.Llm(true, true, "local"));

        llmWorker.run(new AnalysisWorker.Job(ANALYSIS, ACCESS, pr, launch));

        var findings = ArgumentCaptor.forClass(List.class);
        verify(store).saveFile(eq(ANALYSIS), eq("src/Secret.java"), eq(Platform.java), any(), findings.capture());
        SecurityFinding finding = (SecurityFinding) findings.getValue().getFirst();
        assertEquals("MNT-001", finding.ruleId());
        assertEquals(11, finding.complexity());
        assertTrue(finding.message().contains("`route`: 11"));
        assertTrue(finding.recommendation().contains("ранние возвраты"));
        assertNull(finding.suggestedFix());

        var summary = ArgumentCaptor.forClass(Map.class);
        verify(store).complete(eq(ANALYSIS), summary.capture());
        assertEquals(0, ((Map<String, Object>) summary.getValue().get("llm")).get("requests"));
    }

    static final String COMMENT = "export function Comment({ c }) {\n  return <div dangerouslySetInnerHTML={{ __html: c.text }} />;\n}\n";
    static final String QUOTE = "return <div dangerouslySetInnerHTML={{ __html: c.text }} />;";

    PullRequestFiles reactPr() {
        var tsx = new PullRequestFiles.File("src/Comment.tsx", null, "modified", 1, 0, 10L, Platform.react, null,
                "c".repeat(40), List.of(1));
        var react = pr(1, List.of(tsx));
        when(github.source(ACCESS, 7, react.head_sha(), "src/Comment.tsx", react.snapshot_id())).thenReturn(
                new PullRequestSource("src/Comment.tsx", react.head_sha(), "c".repeat(40), COMMENT.length(), Platform.react,
                        COMMENT, List.of(1), react.base_sha()));
        return react;
    }

    static AnalysisLaunchSettings llmLaunch() {
        return new AnalysisLaunchSettings(Map.of("rules", Map.of()), Set.of("SEC-004"), List.of(), List.of(),
                new AnalysisLaunchSettings.Llm(true, true, "local"));
    }

    @Test @SuppressWarnings("unchecked")
    void llmRejectedFindingGetsLowConfidenceAndStatsAreRecorded() {
        var llmWorker = worker(new ru.ssau.autoreview.llm.StubLlmProvider("stub-model", request ->
                "{\"verdict\":\"not_problem\",\"confidence\":0.9,\"quote\":\"" + QUOTE.replace("\"", "\\\"")
                        + "\",\"reason\":\"Текст из доверенного шаблона.\"}"));
        llmWorker.run(new AnalysisWorker.Job(ANALYSIS, ACCESS, reactPr(), llmLaunch()));

        var findings = ArgumentCaptor.forClass(List.class);
        verify(store).saveFile(eq(ANALYSIS), eq("src/Comment.tsx"), eq(Platform.react), any(), findings.capture());
        SecurityFinding finding = (SecurityFinding) findings.getValue().getFirst();
        assertEquals("SEC-004", finding.ruleId());
        assertEquals(Boolean.TRUE, finding.verified());
        assertEquals(0.1, finding.confidence(), 1e-9);

        var summary = ArgumentCaptor.forClass(Map.class);
        verify(store).complete(eq(ANALYSIS), summary.capture());
        var llm = (Map<String, Object>) summary.getValue().get("llm");
        assertEquals(true, llm.get("enabled"));
        assertEquals(1, llm.get("checked"));
        assertEquals(1, llm.get("rejected"));
        assertEquals(1, llm.get("requests"));
        verify(store).recordLlm(eq(ANALYSIS), any());
    }

    @Test @SuppressWarnings("unchecked")
    void confirmedFindingGetsExplanationFromLlm() {
        var llmWorker = worker(new ru.ssau.autoreview.llm.StubLlmProvider("stub-model", request ->
                request.user().contains("Опиши её для этого кода")
                        ? "{\"message\":\"c.text из пропсов выводится как HTML.\",\"recommendation\":\"Очистите c.text "
                                + "через DOMPurify.sanitize.\",\"quote\":\"" + QUOTE + "\"}"
                        : "{\"verdict\":\"problem\",\"confidence\":0.9,\"quote\":\"" + QUOTE + "\",\"reason\":\"Данные из API.\"}"));
        llmWorker.run(new AnalysisWorker.Job(ANALYSIS, ACCESS, reactPr(), llmLaunch()));

        var findings = ArgumentCaptor.forClass(List.class);
        verify(store).saveFile(eq(ANALYSIS), eq("src/Comment.tsx"), eq(Platform.react), any(), findings.capture());
        SecurityFinding finding = (SecurityFinding) findings.getValue().getFirst();
        assertEquals(0.9, finding.confidence(), 1e-9);
        assertEquals("c.text из пропсов выводится как HTML.", finding.message());
        assertEquals("Очистите c.text через DOMPurify.sanitize.", finding.recommendation());
        var summary = ArgumentCaptor.forClass(Map.class);
        verify(store).complete(eq(ANALYSIS), summary.capture());
        assertEquals(1, ((Map<String, Object>) summary.getValue().get("llm")).get("explained"));
    }

    @Test @SuppressWarnings("unchecked")
    void unavailableLlmMarksFindingUnverified() {
        var llmWorker = worker(new ru.ssau.autoreview.llm.StubLlmProvider("stub-model", request -> {
            throw new ru.ssau.autoreview.llm.LlmException(ru.ssau.autoreview.llm.LlmException.UNAVAILABLE, "down", false);
        }));
        llmWorker.run(new AnalysisWorker.Job(ANALYSIS, ACCESS, reactPr(), llmLaunch()));

        var findings = ArgumentCaptor.forClass(List.class);
        verify(store).saveFile(eq(ANALYSIS), eq("src/Comment.tsx"), eq(Platform.react), any(), findings.capture());
        SecurityFinding finding = (SecurityFinding) findings.getValue().getFirst();
        assertEquals(Boolean.FALSE, finding.verified());
        assertEquals(0.7, finding.confidence(), 1e-9);
        var summary = ArgumentCaptor.forClass(Map.class);
        verify(store).complete(eq(ANALYSIS), summary.capture());
        var llm = (Map<String, Object>) summary.getValue().get("llm");
        assertEquals(false, llm.get("available"));
        assertEquals(1, llm.get("unverified"));
        verify(store, never()).fail(any(), any(), any());
    }

    @Test @SuppressWarnings("unchecked")
    void llmRuleFindingIsStoredAndCounted() {
        String controller = "@RestController\npublic class PostController {\n    @PostMapping(\"/posts\")\n"
                + "    public Post create(@RequestBody PostDto dto) {\n        return posts.save(new Post(dto.title()));\n    }\n}\n";
        source("src/Secret.java", controller, pr.snapshot_id());
        var llmWorker = worker(new ru.ssau.autoreview.llm.StubLlmProvider("stub-model", request ->
                "{\"verdict\":\"problem\",\"confidence\":0.9,\"unchecked_fields\":[\"title\"],"
                        + "\"evidence\":\"return posts.save(new Post(dto.title()));\",\"reason\":\"Нет @Valid.\"}"));
        var launch = new AnalysisLaunchSettings(Map.of("rules", Map.of()), Set.of("SEC-001", "REL-002"), List.of(), List.of(),
                new AnalysisLaunchSettings.Llm(true, true, "local"));
        llmWorker.run(new AnalysisWorker.Job(ANALYSIS, ACCESS, pr, launch));

        var findings = ArgumentCaptor.forClass(List.class);
        verify(store).saveFile(eq(ANALYSIS), eq("src/Secret.java"), eq(Platform.java), any(), findings.capture());
        SecurityFinding finding = (SecurityFinding) findings.getValue().getFirst();
        assertEquals("REL-002", finding.ruleId());
        assertEquals(4, finding.lineStart());
        var summary = ArgumentCaptor.forClass(Map.class);
        verify(store).complete(eq(ANALYSIS), summary.capture());
        Map<String, Object> value = summary.getValue();
        assertEquals(List.of(), value.get("rules_not_implemented"));
        assertEquals(List.of(), value.get("rules_not_run_llm"));
        assertEquals(1, ((Map<String, Integer>) value.get("by_category")).get("Reliability"));
    }

    @Test @SuppressWarnings("unchecked")
    void llmOffLeavesFindingsStatic() {
        worker.run(job());
        var summary = ArgumentCaptor.forClass(Map.class);
        verify(store).complete(eq(ANALYSIS), summary.capture());
        assertEquals(Map.of("enabled", false), summary.getValue().get("llm"));
        verify(store, never()).recordLlm(any(), any());
    }

    @Test void cancelledAnalysisIsNotStartedOrCompleted() {
        when(store.begin(ANALYSIS)).thenReturn(false);
        worker.run(job());
        verifyNoInteractions(github, sources);
        verify(store, never()).complete(any(), any());
    }

    @Test void cancellationBetweenFilesStopsWithoutCompleting() {
        when(store.running(ANALYSIS)).thenReturn(true, false);
        worker.run(job());
        verify(store, times(1)).saveFile(any(), any(), any(), any(), any());
        verify(store, never()).complete(any(), any());
        verify(store, never()).fail(any(), any(), any());
    }

    @Test void githubErrorFailsAnalysisWithItsCode() {
        when(github.source(ACCESS, 7, pr.head_sha(), "src/Clean.java", pr.snapshot_id()))
                .thenThrow(GithubException.repositoryUnavailable());
        worker.run(job());
        verify(store).fail(eq(ANALYSIS), eq("app_not_installed"), anyString());
        verify(store, never()).complete(any(), any());
    }

    @Test void unexpectedErrorFailsAnalysisWithoutInternalDetails() {
        when(sources.write(eq(ANALYSIS), anyString())).thenThrow(new IllegalStateException("disk /srv/secret full"));
        worker.run(job());
        var message = ArgumentCaptor.forClass(String.class);
        verify(store).fail(eq(ANALYSIS), eq("internal_error"), message.capture());
        assertFalse(message.getValue().contains("/srv"));
    }

    @Test void expiredSnapshotIsReloadedWhenHeadIsUnchanged() {
        when(github.source(ACCESS, 7, pr.head_sha(), "src/Secret.java", pr.snapshot_id()))
                .thenThrow(GithubException.snapshotUnavailable());
        var fresh = pr(2, pr.files());
        fresh = new PullRequestFiles(fresh.repo(), fresh.number(), fresh.title(), fresh.state(), fresh.head_ref(),
                fresh.base_ref(), pr.head_sha(), pr.base_sha(), fresh.author(), fresh.updated_at(), fresh.totals(),
                fresh.files(), UUID.randomUUID());
        when(github.files(ACCESS, 7)).thenReturn(fresh);
        source("src/Secret.java", SECRET, fresh.snapshot_id());
        source("src/Clean.java", CLEAN, fresh.snapshot_id());

        worker.run(job());
        verify(store).complete(eq(ANALYSIS), any());
    }

    @Test void changedHeadAfterSnapshotExpiryFailsAnalysis() {
        when(github.source(ACCESS, 7, pr.head_sha(), "src/Secret.java", pr.snapshot_id()))
                .thenThrow(GithubException.snapshotUnavailable());
        var moved = new PullRequestFiles(pr.repo(), 7, pr.title(), pr.state(), pr.head_ref(), pr.base_ref(),
                "e".repeat(40), pr.base_sha(), pr.author(), pr.updated_at(), pr.totals(), pr.files(), UUID.randomUUID());
        when(github.files(ACCESS, 7)).thenReturn(moved);
        worker.run(job());
        verify(store).fail(eq(ANALYSIS), eq("pull_request_changed"), anyString());
    }

    @Test void restartMarksInterruptedAnalysesAsFailed() {
        when(store.failInterrupted()).thenReturn(2);
        worker.recoverInterrupted();
        verify(store).failInterrupted();
    }
}
