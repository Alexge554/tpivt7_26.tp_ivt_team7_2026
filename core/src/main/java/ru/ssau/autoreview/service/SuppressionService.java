package ru.ssau.autoreview.service;

import jakarta.persistence.EntityNotFoundException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.ssau.autoreview.dto.feedback.SuppressionList;
import ru.ssau.autoreview.entity.Suppression;
import ru.ssau.autoreview.repository.ProjectRepository;
import ru.ssau.autoreview.repository.SuppressionRepository;

/**
 * Подавления проекта для раздела настроек «Подавленные замечания» (#114). Видит и возвращает только владелец
 * проекта; чужой проект или подавление — 404. Возврат удаляет подавление, отметка на исходном замечании остаётся.
 */
@Service
@RequiredArgsConstructor
public class SuppressionService {
    private final ProjectRepository projects;
    private final SuppressionRepository suppressions;

    @Transactional(readOnly = true)
    public SuppressionList list(UUID projectId, UUID ownerId) {
        projects.findByIdAndOwner_Id(projectId, ownerId).orElseThrow(EntityNotFoundException::new);
        var items = suppressions.findAllByProject_IdOrderByCreatedAtDesc(projectId).stream().map(SuppressionService::item).toList();
        return new SuppressionList(items, items.size());
    }

    @Transactional
    public void restore(UUID suppressionId, UUID ownerId) {
        suppressions.delete(suppressions.findByIdAndProject_Owner_Id(suppressionId, ownerId)
                .orElseThrow(EntityNotFoundException::new));
    }

    private static SuppressionList.Item item(Suppression s) {
        var rule = s.getRule();
        var author = s.getCreatedBy() == null ? null
                : new SuppressionList.Author(s.getCreatedBy().getLogin(), s.getCreatedBy().getAvatarUrl());
        var mark = s.getSourceFeedback();
        var source = mark == null ? null : new SuppressionList.Source(mark.getFinding().getAnalysis().getId(),
                mark.getFinding().getId(), mark.getFinding().getAnalysis().getPrNumber());
        return new SuppressionList.Item(s.getId(), rule.getId(), rule.getTitle(), rule.getCategory(), s.getFilePath(),
                s.getSnippet(), s.getComment(), author, s.getCreatedAt(), source);
    }
}
