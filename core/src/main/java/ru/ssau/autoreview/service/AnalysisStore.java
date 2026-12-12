package ru.ssau.autoreview.service;

import jakarta.persistence.EntityNotFoundException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.dto.github.PullRequestFiles;
import ru.ssau.autoreview.entity.Analysis;
import ru.ssau.autoreview.entity.AnalysisFile;
import ru.ssau.autoreview.entity.Feedback;
import ru.ssau.autoreview.entity.Finding;
import ru.ssau.autoreview.entity.enums.AnalysisFileStatus;
import ru.ssau.autoreview.entity.enums.AnalysisSource;
import ru.ssau.autoreview.entity.enums.AnalysisStage;
import ru.ssau.autoreview.entity.enums.AnalysisStatus;
import ru.ssau.autoreview.entity.enums.FeedbackType;
import ru.ssau.autoreview.entity.enums.FixCheck;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.repository.AnalysisFileRepository;
import ru.ssau.autoreview.repository.AnalysisRepository;
import ru.ssau.autoreview.repository.FeedbackRepository;
import ru.ssau.autoreview.repository.FindingRepository;
import ru.ssau.autoreview.repository.ProjectRepository;
import ru.ssau.autoreview.repository.RuleRepository;
import ru.ssau.autoreview.repository.SuppressionRepository;
import ru.ssau.autoreview.repository.UserRepository;

/**
 * Записи анализа в БД короткими транзакциями. Переходы статусов: queued → running → completed/failed,
 * queued/running → cancelled. Каждый переход выполняется под блокировкой строки и только из допустимого
 * статуса, поэтому итоговый статус не меняется, а отмена и завершение не перезаписывают друг друга.
 */
@Service
@RequiredArgsConstructor
public class AnalysisStore {
    static final EnumSet<AnalysisStatus> ACTIVE = EnumSet.of(AnalysisStatus.queued, AnalysisStatus.running);
    private static final int SNIPPET_LIMIT = 200;

    private final AnalysisRepository analyses;
    private final AnalysisFileRepository files;
    private final FindingRepository findings;
    private final ProjectRepository projects;
    private final UserRepository users;
    private final RuleRepository rules;
    private final SuppressionRepository suppressions;
    private final FeedbackRepository feedback;

    /** Отметка «Исправлено» из прошлого анализа PR, которую нужно проверить в текущем. */
    public record FixMark(UUID feedbackId, String ruleId, String path, String fingerprint) {}

    /** Создаёт анализ в статусе queued и обновляет {@code last_analysis_at} проекта. */
    @Transactional
    public UUID create(UUID userId, UUID projectId, PullRequestFiles pr, AnalysisLaunchSettings launch) {
        var project = projects.findByIdAndOwner_Id(projectId, userId).orElseThrow(EntityNotFoundException::new);
        if (!project.getRepoFullName().equalsIgnoreCase(pr.repo())) {
            throw new IllegalStateException("Репозиторий PR не совпадает с репозиторием проекта");
        }
        Instant now = Instant.now();
        Analysis analysis = BeanUtils.instantiateClass(Analysis.class);
        analysis.setProject(project);
        analysis.setOwner(users.getReferenceById(userId));
        analysis.setSource(AnalysisSource.web);
        analysis.setStatus(AnalysisStatus.queued);
        analysis.setFilesTotal(pr.totals().to_check());
        analysis.setSettings(new HashMap<>(launch.settings()));
        analysis.setLlmEnabled(launch.llm().enabled());
        analysis.setLlmConsent(launch.llm().consent());
        analysis.setLlmProviderKind(launch.llm().enabled() && launch.llm().providerKind() != null
                ? ru.ssau.autoreview.entity.enums.LlmProviderKind.valueOf(launch.llm().providerKind()) : null);
        analysis.setVersions(new HashMap<>(Map.of("static", AnalysisWorker.ANALYZER_VERSION)));
        analysis.setRepoFullName(project.getRepoFullName());
        analysis.setPrNumber(pr.number());
        analysis.setPrTitle(pr.title() == null || pr.title().length() <= 512 ? pr.title() : pr.title().substring(0, 512));
        analysis.setHeadSha(pr.head_sha());
        analysis.setCreatedAt(now);
        project.setLastAnalysisAt(now);
        return analyses.save(analysis).getId();
    }

    /** queued → running. {@code false}, если анализ уже отменён или завершён. */
    @Transactional
    public boolean begin(UUID id) {
        var analysis = analyses.findLockedById(id).orElse(null);
        if (analysis == null || analysis.getStatus() != AnalysisStatus.queued) return false;
        analysis.setStatus(AnalysisStatus.running);
        analysis.setStage(AnalysisStage.rules);
        analysis.setStartedAt(Instant.now());
        return true;
    }

    @Transactional(readOnly = true)
    public boolean running(UUID id) {
        return analyses.findStatusById(id).map(status -> status == AnalysisStatus.running).orElse(false);
    }

    /**
     * Сохраняет проверенный файл, его замечания и прогресс. {@code false} — анализ больше не выполняется
     * (отменён), и ничего не записывается.
     */
    @Transactional
    public boolean saveFile(UUID id, String path, Platform platform, AnalysisSourceStorage.Stored stored,
            List<SecurityFinding> found) {
        var analysis = analyses.findLockedById(id).orElse(null);
        if (analysis == null || analysis.getStatus() != AnalysisStatus.running) return false;
        AnalysisFile file = BeanUtils.instantiateClass(AnalysisFile.class);
        file.setAnalysis(analysis);
        file.setPath(path);
        file.setPlatform(platform);
        file.setSizeBytes(stored.sizeBytes());
        file.setStatus(AnalysisFileStatus.analyzed);
        file.setSha256(stored.sha256());
        file.setStorageKey(stored.storageKey());
        file = files.save(file);
        for (SecurityFinding item : found) findings.save(finding(analysis, file, item));
        analysis.setFilesDone(analysis.getFilesDone() + 1);
        return true;
    }

    /** Ключи подавлений проекта анализа ({@link #key}); пусто для анализа без проекта (FR-61). */
    @Transactional(readOnly = true)
    public Set<String> suppressedKeys(UUID id) {
        var analysis = analyses.findById(id).orElse(null);
        if (analysis == null || analysis.getProject() == null) return Set.of();
        var keys = new HashSet<String>();
        for (Object[] row : suppressions.findKeysByProjectId(analysis.getProject().getId())) {
            keys.add(key(String.valueOf(row[0]), String.valueOf(row[1])));
        }
        return keys;
    }

    /** Непроверенные отметки «Исправлено» из прошлых завершённых анализов того же проекта и PR. */
    @Transactional(readOnly = true)
    public List<FixMark> uncheckedFixes(UUID id) {
        var analysis = analyses.findById(id).orElse(null);
        if (analysis == null || analysis.getProject() == null || analysis.getPrNumber() == null) return List.of();
        return feedback.findUncheckedFixes(analysis.getProject().getId(), analysis.getPrNumber(), id, FeedbackType.fixed,
                        AnalysisStatus.completed, Instant.now()).stream()
                .map(fix -> new FixMark(fix.getId(), fix.getRuleId(), fix.getPath(), fix.getFingerprint())).toList();
    }

    /**
     * Результат проверки отметок «Исправлено» текущим анализом. Уже проверенная отметка и отметка, которую
     * успели сменить на другой тип, не меняются.
     */
    @Transactional
    public void recordFixes(UUID id, Collection<UUID> confirmed, Collection<UUID> foundAgain) {
        if (confirmed.isEmpty() && foundAgain.isEmpty()) return;
        var analysis = analyses.getReferenceById(id);
        Instant now = Instant.now();
        var ids = new HashSet<UUID>(confirmed);
        ids.addAll(foundAgain);
        for (Feedback mark : feedback.findAllById(ids)) {
            if (mark.getType() != FeedbackType.fixed || mark.getFixStatus() != null) continue;
            mark.setFixStatus(foundAgain.contains(mark.getId()) ? FixCheck.found_again : FixCheck.confirmed);
            mark.setFixCheckedAt(now);
            mark.setFixCheckedAnalysis(analysis);
        }
    }

    /** Ключ подавления и отметки: правило и отпечаток замечания. */
    static String key(String ruleId, String fingerprint) {
        return ruleId + "\n" + fingerprint;
    }

    /** running → completed со сводкой. */
    @Transactional
    public boolean complete(UUID id, Map<String, Object> summary) {
        var analysis = analyses.findLockedById(id).orElse(null);
        if (analysis == null || analysis.getStatus() != AnalysisStatus.running) return false;
        analysis.setStatus(AnalysisStatus.completed);
        analysis.setStage(AnalysisStage.report);
        analysis.setSummary(new LinkedHashMap<>(summary));
        analysis.setFinishedAt(Instant.now());
        return true;
    }

    /**
     * Учёт LLM для анализа (NFR-10, NFR-11, NFR-14): доступность, число запросов, попадания в кэш, модель и версии
     * промптов в {@code versions.llm}. Меняется только запущенный анализ.
     */
    @Transactional
    public boolean recordLlm(UUID id, ru.ssau.autoreview.llm.LlmSession.Stats stats) {
        var analysis = analyses.findLockedById(id).orElse(null);
        if (analysis == null || analysis.getStatus() != AnalysisStatus.running) return false;
        analysis.setLlmAvailable(stats.available());
        analysis.setLlmRequests(stats.requests());
        analysis.setLlmCacheHits(stats.cacheHits());
        var versions = new LinkedHashMap<String, Object>(analysis.getVersions() == null ? Map.of() : analysis.getVersions());
        versions.put("llm", stats.versions());
        analysis.setVersions(versions);
        return true;
    }

    /** queued/running → failed с кодом ошибки. Отменённый или завершённый анализ не меняется. */
    @Transactional
    public boolean fail(UUID id, String code, String message) {
        var analysis = analyses.findLockedById(id).orElse(null);
        if (analysis == null || !ACTIVE.contains(analysis.getStatus())) return false;
        analysis.setStatus(AnalysisStatus.failed);
        analysis.setErrorCode(code.length() <= 50 ? code : code.substring(0, 50));
        analysis.setErrorMessage(message);
        analysis.setFinishedAt(Instant.now());
        return true;
    }

    /**
     * Отмена своего анализа. Активный анализ становится cancelled, итоговый статус не меняется.
     * Чужой или просроченный анализ — 404.
     */
    @Transactional
    public void cancel(UUID id, UUID ownerId) {
        var analysis = analyses.findLockedOwned(id, ownerId, Instant.now()).orElseThrow(EntityNotFoundException::new);
        if (!ACTIVE.contains(analysis.getStatus())) return;
        analysis.setStatus(AnalysisStatus.cancelled);
        analysis.setFinishedAt(Instant.now());
    }

    /** После перезапуска сервера задачи в памяти потеряны: незавершённые анализы помечаются как failed. */
    @Transactional
    public int failInterrupted() {
        int count = 0;
        for (Analysis analysis : analyses.findAllByStatusIn(ACTIVE)) {
            if (fail(analysis.getId(), "analysis_interrupted",
                    "Проверка прервана перезапуском сервера. Запустите её снова.")) count++;
        }
        return count;
    }

    private Finding finding(Analysis analysis, AnalysisFile file, SecurityFinding item) {
        Finding finding = BeanUtils.instantiateClass(Finding.class);
        finding.setAnalysis(analysis);
        finding.setFile(file);
        finding.setRule(rules.getReferenceById(item.ruleId()));
        finding.setSeverity(item.severity());
        double confidence = Math.max(0, Math.min(1, item.confidence()));
        finding.setConfidence(BigDecimal.valueOf(confidence).setScale(2, RoundingMode.HALF_UP));
        finding.setVerified(item.verified());
        finding.setLineStart(item.lineStart());
        finding.setLineEnd(Math.max(item.lineStart(), item.lineEnd()));
        finding.setColumnStart(item.columnStart() == null ? 0 : item.columnStart());
        finding.setComplexity(item.complexity());
        String snippet = item.snippet() == null ? "" : item.snippet();
        finding.setSnippet(snippet.length() <= SNIPPET_LIMIT ? snippet : snippet.substring(0, SNIPPET_LIMIT));
        finding.setMessage(item.message());
        finding.setRecommendation(item.recommendation() == null ? "" : item.recommendation());
        finding.setSuggestedFix(item.suggestedFix());
        finding.setSuppressed(item.suppressed());
        finding.setSuppressionReason(item.reason());
        finding.setFoundAgain(Boolean.TRUE.equals(item.foundAgain()));
        finding.setFingerprint(fingerprint(item.ruleId(), file.getPath(), snippet));
        finding.setCreatedAt(Instant.now());
        return finding;
    }

    /** Отпечаток не зависит от номера строки: замечание узнаётся, если код выше сдвинулся. */
    static String fingerprint(String ruleId, String path, String snippet) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            String normalized = snippet.strip().replaceAll("\\s+", " ");
            return HexFormat.of().formatHex(digest.digest((ruleId + "\n" + path + "\n" + normalized)
                    .getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** Анализы, у которых пора удалить сохранённый исходный код (не больше {@code limit} за раз). */
    @Transactional(readOnly = true)
    public List<UUID> codeExpired(Instant cutoff, int limit) {
        return analyses.findCodeExpired(EnumSet.of(AnalysisStatus.completed, AnalysisStatus.failed, AnalysisStatus.cancelled),
                cutoff, org.springframework.data.domain.PageRequest.of(0, limit));
    }

    @Transactional
    public void markCodeDeleted(UUID id, Instant at) {
        analyses.markCodeDeleted(id, at);
    }
}
