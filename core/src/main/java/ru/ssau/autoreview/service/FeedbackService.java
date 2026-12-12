package ru.ssau.autoreview.service;

import jakarta.persistence.EntityNotFoundException;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import ru.ssau.autoreview.dto.analysis.AnalysisReport.Mark;
import ru.ssau.autoreview.entity.Feedback;
import ru.ssau.autoreview.entity.Finding;
import ru.ssau.autoreview.entity.Suppression;
import ru.ssau.autoreview.entity.enums.AnalysisStatus;
import ru.ssau.autoreview.entity.enums.FeedbackType;
import ru.ssau.autoreview.repository.FeedbackRepository;
import ru.ssau.autoreview.repository.FindingRepository;
import ru.ssau.autoreview.repository.SuppressionRepository;
import ru.ssau.autoreview.repository.UserRepository;

/**
 * Отметки владельца к замечаниям (FR-60, UC-7) и подавления проекта (FR-61). Требования: вики «Требования к отметкам
 * замечаний и подавлению» (#113).
 *
 * <p>Отметка {@code false_positive} создаёт подавление по проекту, правилу и отпечатку замечания; смена отметки
 * на {@code fixed} или её снятие удаляет подавление, созданное этой отметкой. Подавление, созданное другой отметкой
 * (замечание с тем же отпечатком в другом анализе), не трогается. Чужое или просроченное замечание — 404,
 * незавершённый анализ — 409.
 */
@Service
@RequiredArgsConstructor
public class FeedbackService {
    public static final int COMMENT_LIMIT = 500;

    private final FindingRepository findings;
    private final FeedbackRepository feedback;
    private final SuppressionRepository suppressions;
    private final UserRepository users;

    @Transactional
    public Mark mark(UUID findingId, UUID ownerId, FeedbackType type, String comment) {
        if (type == null) throw new IllegalArgumentException("type");
        String text = comment == null || comment.isBlank() ? null : comment.strip();
        if (text != null && text.length() > COMMENT_LIMIT) throw new IllegalArgumentException("comment");
        Finding finding = owned(findingId, ownerId);
        Feedback mark = feedback.findByFinding_Id(findingId).orElse(null);
        FeedbackType previous = mark == null ? null : mark.getType();
        if (mark == null) {
            mark = BeanUtils.instantiateClass(Feedback.class);
            mark.setFinding(finding);
        }
        if (previous != type) {
            // Новый тип — результат прошлой проверки «Исправлено» больше не относится к отметке.
            mark.setFixStatus(null);
            mark.setFixCheckedAt(null);
            mark.setFixCheckedAnalysis(null);
        }
        mark.setType(type);
        mark.setComment(text);
        mark.setAuthor(users.getReferenceById(ownerId));
        mark = feedback.saveAndFlush(mark);
        if (previous == FeedbackType.false_positive && type != FeedbackType.false_positive) unsuppress(mark);
        if (type == FeedbackType.false_positive) suppress(finding, mark, ownerId);
        return mark(mark);
    }

    @Transactional
    public void unmark(UUID findingId, UUID ownerId) {
        owned(findingId, ownerId);
        feedback.findByFinding_Id(findingId).ifPresent(mark -> {
            unsuppress(mark);
            feedback.delete(mark);
        });
    }

    public static Mark mark(Feedback mark) {
        return new Mark(mark.getType(), mark.getComment(), mark.getUpdatedAt(), mark.getFixStatus());
    }

    private Finding owned(UUID findingId, UUID ownerId) {
        Finding finding = findings.findByIdAndAnalysis_Owner_IdAndAnalysis_ExpiresAtAfter(findingId, ownerId, Instant.now())
                .orElseThrow(EntityNotFoundException::new);
        if (finding.getAnalysis().getStatus() != AnalysisStatus.completed) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return finding;
    }

    private void suppress(Finding finding, Feedback mark, UUID ownerId) {
        var project = finding.getAnalysis().getProject();
        if (project == null) return; // анализ без проекта (CLI, PR-бот): подавление не сохраняется
        String ruleId = finding.getRule().getId();
        var existing = suppressions.findByProject_IdAndRule_IdAndFingerprint(project.getId(), ruleId, finding.getFingerprint())
                .orElse(null);
        if (existing != null && existing.getSourceFeedback() != null
                && !existing.getSourceFeedback().getId().equals(mark.getId())) return;
        Suppression suppression = existing != null ? existing : BeanUtils.instantiateClass(Suppression.class);
        suppression.setProject(project);
        suppression.setRule(finding.getRule());
        suppression.setFingerprint(finding.getFingerprint());
        suppression.setSourceFeedback(mark);
        suppression.setComment(mark.getComment());
        suppression.setFilePath(finding.getFile().getPath());
        suppression.setSnippet(finding.getSnippet());
        suppression.setCreatedBy(users.getReferenceById(ownerId));
        suppressions.save(suppression);
    }

    private void unsuppress(Feedback mark) {
        if (mark.getId() == null) return;
        suppressions.findBySourceFeedback_Id(mark.getId()).ifPresent(suppressions::delete);
    }
}
