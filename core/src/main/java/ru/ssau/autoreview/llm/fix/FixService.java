package ru.ssau.autoreview.llm.fix;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.EntityNotFoundException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import ru.ssau.autoreview.analysis.ReliabilityAnalyzer;
import ru.ssau.autoreview.analysis.SecurityAnalyzer;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.entity.Finding;
import ru.ssau.autoreview.entity.Fix;
import ru.ssau.autoreview.entity.enums.AnalysisStatus;
import ru.ssau.autoreview.entity.enums.FixStatus;
import ru.ssau.autoreview.entity.enums.LlmPurpose;
import ru.ssau.autoreview.llm.LlmException;
import ru.ssau.autoreview.llm.LlmService;
import ru.ssau.autoreview.llm.prompt.PromptBuilder;
import ru.ssau.autoreview.llm.prompt.PromptCatalog;
import ru.ssau.autoreview.repository.FindingRepository;
import ru.ssau.autoreview.repository.FixRepository;
import ru.ssau.autoreview.service.AnalysisSourceStorage;
import ru.ssau.autoreview.service.ReliabilityAnalysisService;
import ru.ssau.autoreview.service.SecurityAnalysisService;

/**
 * Проверенное исправление замечания (UC-6, FR-35). Модель предлагает замены во фрагменте кода, сервер применяет их
 * к копии файла ({@link Patch}) и повторно запускает статическое правило. Код не исполняется (NFR-20).
 * <ul>
 *   <li>{@code verified} — после замен правило срабатывает в файле реже, чем до них;</li>
 *   <li>{@code not_fixed} — правило срабатывает столько же раз (подавление комментарием не считается);</li>
 *   <li>{@code apply_failed} — замены не удалось применить.</li>
 * </ul>
 * Каждая попытка сохраняется в {@code fixes}; проверенный патч записывается в {@code findings.suggested_fix}.
 */
@Service
public class FixService {
    private static final Logger log = LoggerFactory.getLogger(FixService.class);

    private final FindingRepository findings;
    private final FixRepository fixes;
    private final AnalysisSourceStorage sources;
    private final LlmService llm;
    private final PromptCatalog catalog;
    private final PromptBuilder builder;
    private final SecurityAnalysisService security;
    private final ReliabilityAnalysisService reliability;

    public FixService(FindingRepository findings, FixRepository fixes, AnalysisSourceStorage sources, LlmService llm,
            PromptCatalog catalog, PromptBuilder builder, SecurityAnalysisService security,
            ReliabilityAnalysisService reliability) {
        this.findings = findings;
        this.fixes = fixes;
        this.sources = sources;
        this.llm = llm;
        this.catalog = catalog;
        this.builder = builder;
        this.security = security;
        this.reliability = reliability;
    }

    /** Ответ POST /findings/{id}/fix. */
    public record Result(FixStatus status, String diff, String message) {}

    /**
     * Транзакция не открывается на время запроса к модели: замечание читается, затем сохраняется результат.
     *
     * @param consent пользователь подтвердил передачу кода облачной модели в этом запросе
     */
    public Result fix(UUID findingId, UUID owner, boolean consent) {
        Instant now = Instant.now();
        Finding finding = findings.findByIdAndAnalysis_Owner_IdAndAnalysis_ExpiresAtAfter(findingId, owner, now)
                .orElseThrow(EntityNotFoundException::new);
        var analysis = finding.getAnalysis();
        if (analysis.getStatus() != AnalysisStatus.completed) throw new ResponseStatusException(HttpStatus.CONFLICT);
        String ruleId = finding.getRule().getId();
        if (!SecurityAnalyzer.SUPPORTED_RULES.contains(ruleId) && !ReliabilityAnalyzer.SUPPORTED_RULES.contains(ruleId)
                && !ru.ssau.autoreview.analysis.PerformanceAnalyzer.SUPPORTED_RULES.contains(ruleId)) {
            throw new FixException(422, "fix_not_supported",
                    "Для правила " + ruleId + " исправление нельзя проверить повторным запуском статического анализатора.");
        }
        if (!llm.available()) {
            throw new FixException(503, LlmException.NOT_CONFIGURED, "LLM не настроена на сервере, исправления недоступны.");
        }
        if ("cloud".equals(llm.providerKind()) && !analysis.isLlmConsent() && !consent) {
            throw new FixException(409, "consent_required",
                    "Для исправления фрагмент кода будет отправлен облачному провайдеру LLM. Подтвердите согласие.");
        }
        String source = source(finding, now);
        if (source == null) {
            throw new FixException(409, "source_unavailable",
                    "Код файла больше не хранится. Запустите проверку PR снова и запросите исправление в новом отчёте.");
        }

        var template = catalog.find(ruleId, "fix")
                .orElseThrow(() -> new IllegalStateException("Нет промпта prompts/_common/fix"));
        var rule = finding.getRule();
        var info = new PromptBuilder.RuleInfo(ruleId, rule.getTitle(),
                rule.getDocs() != null && rule.getDocs().get("what") instanceof String what ? what : "");
        String path = finding.getFile().getPath();
        int lineStart = finding.getLineStart();
        var prompt = builder.build(template, info, new PromptBuilder.Input(path, source, lineStart,
                Math.max(lineStart, finding.getLineEnd()), finding.getMessage()));
        JsonNode answer;
        try {
            answer = llm.open().ask(prompt, LlmPurpose.fix).json();
        } catch (LlmException exception) {
            throw new FixException(503, exception.code(), exception.getMessage());
        }

        String explanation = answer.path("explanation").asText().strip();
        var edits = new ArrayList<Patch.Edit>();
        answer.path("edits").forEach(edit -> edits.add(new Patch.Edit(edit.path("find").asText(), edit.path("replace").asText())));
        FixStatus status;
        String diff = null;
        String message;
        try {
            var patch = Patch.apply(path, source, prompt.maskedSource(), prompt.fragment().firstLine(),
                    prompt.fragment().lastLine(), edits);
            diff = patch.diff();
            var platform = finding.getFile().getPlatform();
            int before = count(path, source, platform, ruleId);
            int after = count(path, patch.source(), platform, ruleId);
            if (before > 0 && after < before) {
                status = FixStatus.verified;
                message = "После исправления правило " + ruleId + " больше не срабатывает в этом месте. " + explanation;
            } else {
                status = FixStatus.not_fixed;
                message = "Правило " + ruleId + " по-прежнему срабатывает после исправления. " + explanation;
            }
        } catch (Patch.Failure failure) {
            status = FixStatus.apply_failed;
            message = "Исправление не применилось к коду: " + failure.getMessage();
        }

        fixes.save(new Fix(null, finding, analysis.getOwner(), status, diff, message.strip(),
                limit(llm.describe().get("model"), 100), template.promptVersion(), null));
        if (status == FixStatus.verified) {
            finding.setSuggestedFix(diff);
            findings.save(finding);
        }
        log.info("Fix for {} finished: {}", ruleId, status);
        return new Result(status, diff, message.strip());
    }

    /** Исходник, если он ещё хранится (как в карточке замечания: 7 дней после проверки). */
    private String source(Finding finding, Instant now) {
        var analysis = finding.getAnalysis();
        Instant finished = analysis.getFinishedAt() == null ? analysis.getCreatedAt() : analysis.getFinishedAt();
        if (analysis.getCodeDeletedAt() != null || !now.isBefore(finished.plus(7, ChronoUnit.DAYS))) return null;
        return sources.read(finding.getFile());
    }

    /** Срабатывания правила в файле, включая подавленные: комментарий reviewer-ignore не считается исправлением. */
    private int count(String path, String source, ru.ssau.autoreview.entity.enums.Platform platform, String ruleId) {
        var rules = Set.of(ruleId);
        var found = new ArrayList<SecurityFinding>();
        if (SecurityAnalyzer.SUPPORTED_RULES.contains(ruleId)) found.addAll(security.analyze(path, source, platform, rules));
        if (ReliabilityAnalyzer.SUPPORTED_RULES.contains(ruleId)) found.addAll(reliability.analyze(path, source, platform, rules));
        if (ru.ssau.autoreview.analysis.PerformanceAnalyzer.SUPPORTED_RULES.contains(ruleId)) {
            found.addAll(new ru.ssau.autoreview.analysis.PerformanceAnalyzer(path, source, platform, rules).analyze());
        }
        return (int) found.stream().filter(f -> ruleId.equals(f.ruleId())).count();
    }

    private static String limit(Object value, int max) {
        String text = value == null ? "unknown" : value.toString();
        return text.length() > max ? text.substring(0, max) : text;
    }
}
