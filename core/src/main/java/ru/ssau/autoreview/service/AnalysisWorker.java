package ru.ssau.autoreview.service;

import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import ru.ssau.autoreview.analysis.ImplementedRules;
import ru.ssau.autoreview.analysis.MaintainabilityAnalyzer;
import ru.ssau.autoreview.analysis.PerformanceAnalyzer;
import ru.ssau.autoreview.analysis.ReliabilityAnalyzer;
import ru.ssau.autoreview.analysis.SecurityAnalyzer;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.dto.github.PullRequestFiles;
import ru.ssau.autoreview.entity.enums.RuleCategory;
import ru.ssau.autoreview.entity.enums.Severity;
import ru.ssau.autoreview.github.GithubException;
import ru.ssau.autoreview.github.GithubPullRequestClient;
import ru.ssau.autoreview.service.ProjectAccessService.RepositoryAccess;

/**
 * Выполняет поставленные в очередь анализы в фоновых потоках. Очередь в памяти процесса: после перезапуска
 * незавершённые анализы помечаются как failed ({@code analysis_interrupted}).
 *
 * <p>Для каждого проверяемого файла PR исходник читается из GitHub по закреплённому head SHA (доступ
 * проверяется при каждом чтении), сохраняется в хранилище исходников, затем выполняются включённые правила,
 * у которых есть реализация ({@link ImplementedRules}). Между файлами проверяется отмена.
 */
@Component
public class AnalysisWorker {
    static final String ANALYZER_VERSION = "static-mvp-2";
    private static final Logger log = LoggerFactory.getLogger(AnalysisWorker.class);

    private final AnalysisStore store;
    private final GithubPullRequestClient github;
    private final AnalysisSourceStorage sources;
    private final SecurityAnalysisService security;
    private final ReliabilityAnalysisService reliability;
    private final MaintainabilityAnalyzer maintainability;
    private final ru.ssau.autoreview.llm.LlmVerifier verifier;
    private final ExecutorService executor;

    public AnalysisWorker(AnalysisStore store, GithubPullRequestClient github, AnalysisSourceStorage sources,
            SecurityAnalysisService security, ReliabilityAnalysisService reliability,
            MaintainabilityAnalyzer maintainability,
            ru.ssau.autoreview.llm.LlmVerifier verifier, @Value("${autoreview.analysis.workers:2}") int workers) {
        this.store = store;
        this.github = github;
        this.sources = sources;
        this.security = security;
        this.reliability = reliability;
        this.maintainability = maintainability;
        this.verifier = verifier;
        var number = new AtomicInteger();
        this.executor = Executors.newFixedThreadPool(Math.max(1, workers), task -> {
            var thread = new Thread(task, "analysis-worker-" + number.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }

    /** Задание для воркера: что проверять и с какими правилами. */
    public record Job(UUID analysisId, RepositoryAccess access, PullRequestFiles pr, AnalysisLaunchSettings launch) {}

    public void submit(Job job) {
        try {
            executor.execute(() -> run(job));
        } catch (RejectedExecutionException exception) {
            store.fail(job.analysisId(), "analysis_unavailable", "Сервис проверки недоступен. Попробуйте позже.");
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverInterrupted() {
        int count = store.failInterrupted();
        if (count > 0) log.warn("Marked {} interrupted analyses as failed", count);
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    void run(Job job) {
        UUID id = job.analysisId();
        if (!store.begin(id)) return;
        try {
            execute(job);
        } catch (GithubException exception) {
            store.fail(id, exception.code(), exception.getMessage());
        } catch (RuntimeException exception) {
            log.error("Analysis {} failed: {}", id, exception.getClass().getSimpleName());
            store.fail(id, "internal_error", "Не удалось выполнить проверку. Попробуйте запустить её снова.");
        }
    }

    private void execute(Job job) {
        UUID id = job.analysisId();
        PullRequestFiles pr = job.pr();
        Set<String> securityRules = new HashSet<>(job.launch().enabledRules());
        securityRules.retainAll(SecurityAnalyzer.SUPPORTED_RULES);
        Set<String> reliabilityRules = new HashSet<>(job.launch().enabledRules());
        reliabilityRules.retainAll(ReliabilityAnalyzer.SUPPORTED_RULES);
        Set<String> performanceRules = new HashSet<>(job.launch().enabledRules());
        performanceRules.retainAll(PerformanceAnalyzer.SUPPORTED_RULES);
        boolean checkComplexity = job.launch().enabledRules().contains(MaintainabilityAnalyzer.RULE_ID);

        var bySeverity = new LinkedHashMap<String, Integer>();
        for (Severity severity : Severity.values()) bySeverity.put(severity.name(), 0);
        var byCategory = new LinkedHashMap<String, Integer>();
        for (RuleCategory category : RuleCategory.values()) byCategory.put(category.name(), 0);
        int total = 0;
        int analyzed = 0;
        // Подтверждение замечаний LLM (FR-20) — только если пользователь включил LLM при запуске.
        var llmRun = job.launch().llm().enabled() ? verifier.start() : null;
        Set<String> llmRules = new HashSet<>(job.launch().enabledRules());
        llmRules.retainAll(ru.ssau.autoreview.llm.LlmVerifier.LLM_RULES);
        UUID snapshotId = pr.snapshot_id();

        for (PullRequestFiles.File file : pr.files()) {
            if (file.skip_reason() != null) continue;
            if (!store.running(id)) return; // отменён
            var source = readSource(job, file.path(), snapshotId);
            snapshotId = source.snapshotId();
            var all = new ArrayList<SecurityFinding>();
            if (!securityRules.isEmpty()) all.addAll(security.analyze(file.path(), source.text(), file.platform(), securityRules));
            if (!reliabilityRules.isEmpty()) {
                all.addAll(reliability.analyze(file.path(), source.text(), file.platform(), reliabilityRules));
            }
            if (!performanceRules.isEmpty()) {
                all.addAll(new PerformanceAnalyzer(file.path(), source.text(), file.platform(), performanceRules).analyze());
            }
            if (checkComplexity && MaintainabilityAnalyzer.supports(file.path())) {
                for (var result : maintainability.analyze(file.path(), source.text())) {
                    all.add(new SecurityFinding(MaintainabilityAnalyzer.RULE_ID, RuleCategory.Maintainability.name(),
                            result.severity(), 1.0, null, file.path(), result.lineStart(), result.lineEnd(),
                            result.snippet(), result.message(), result.recommendation(), null, false,
                            result.complexity(), result.columnStart()));
                }
            }
            all.sort(Comparator.comparingInt(SecurityFinding::lineStart).thenComparing(SecurityFinding::ruleId));
            List<SecurityFinding> found = unique(all);
            if (llmRun != null && !found.isEmpty()) found = llmRun.verify(file.path(), source.text(), found);
            if (llmRun != null && !llmRules.isEmpty()) {
                // LLM-правила (FR-21): вывод делает модель по обработчикам HTTP файла.
                var withRules = new ArrayList<>(found);
                withRules.addAll(llmRun.checkRules(file.path(), source.text(), file.platform(), llmRules));
                withRules.sort(Comparator.comparingInt(SecurityFinding::lineStart).thenComparing(SecurityFinding::ruleId));
                found = unique(withRules);
            }
            // Тексты замечаний под конкретный код (FR-22); без ответа модели остаётся шаблон.
            if (llmRun != null && !found.isEmpty()) found = llmRun.explain(file.path(), source.text(), found);
            var stored = sources.write(id, source.text());
            if (!store.saveFile(id, file.path(), file.platform(), stored, found)) return; // отменён
            analyzed++;
            for (SecurityFinding finding : found) {
                total++;
                bySeverity.merge(finding.severity().name(), 1, Integer::sum);
                byCategory.merge(finding.category(), 1, Integer::sum);
            }
        }

        var skipped = new ArrayList<Map<String, String>>();
        for (PullRequestFiles.File file : pr.files()) {
            if (file.skip_reason() != null) skipped.add(Map.of("file", file.path(), "reason", file.skip_reason()));
        }
        var notImplemented = new TreeSet<>(job.launch().enabledRules());
        notImplemented.removeAll(ImplementedRules.ALL);
        notImplemented.removeAll(ru.ssau.autoreview.llm.LlmVerifier.LLM_RULES);
        // LLM-правила не выполнены, если LLM выключена или оказалась недоступна (FR-30).
        var notRunLlm = new TreeSet<>(job.launch().llmRules());
        if (llmRun != null && Boolean.FALSE.equals(llmRun.stats().available())) notRunLlm.addAll(llmRules);

        var summary = new LinkedHashMap<String, Object>();
        summary.put("files_analyzed", analyzed);
        summary.put("files_skipped", skipped);
        summary.put("findings_total", total);
        summary.put("by_severity", bySeverity);
        summary.put("by_category", byCategory);
        summary.put("rules_disabled", job.launch().disabledRules());
        summary.put("rules_not_run_llm", List.copyOf(notRunLlm));
        summary.put("rules_not_implemented", List.copyOf(notImplemented));
        summary.put("llm", llmRun != null ? llmRun.summary() : Map.of("enabled", false));
        if (llmRun != null) store.recordLlm(id, llmRun.stats());
        store.complete(id, summary);
    }

    private record Source(String text, UUID snapshotId) {}

    /**
     * Исходник по снимку предпросмотра. Если снимок вытеснен из кеша (анализ долго ждал в очереди),
     * PR читается заново: при другом head SHA анализ завершается ошибкой {@code pull_request_changed}.
     */
    private Source readSource(Job job, String path, UUID snapshotId) {
        var pr = job.pr();
        try {
            return new Source(github.source(job.access(), pr.number(), pr.head_sha(), path, snapshotId).source(), snapshotId);
        } catch (GithubException exception) {
            if (!"pull_request_snapshot_unavailable".equals(exception.code())) throw exception;
        }
        var fresh = github.files(job.access(), pr.number());
        if (!pr.head_sha().equals(fresh.head_sha())) throw GithubException.prChanged();
        return new Source(github.source(job.access(), pr.number(), pr.head_sha(), path, fresh.snapshot_id()).source(),
                fresh.snapshot_id());
    }

    /** Для правила с колонкой различаем объявления на одной строке. */
    private static List<SecurityFinding> unique(List<SecurityFinding> found) {
        var seen = new HashSet<String>();
        var result = new ArrayList<SecurityFinding>();
        for (SecurityFinding finding : found) {
            if (seen.add(finding.ruleId() + ":" + finding.lineStart() + ":" + finding.columnStart())) result.add(finding);
        }
        return result;
    }
}
