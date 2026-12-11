package ru.ssau.autoreview.service;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import ru.ssau.autoreview.dto.github.RepositoryItem;
import ru.ssau.autoreview.dto.project.CreateProjectRequest;
import ru.ssau.autoreview.dto.project.ProjectItem;
import ru.ssau.autoreview.dto.project.ProjectList;
import ru.ssau.autoreview.entity.Project;
import ru.ssau.autoreview.entity.User;
import ru.ssau.autoreview.github.GithubRepositoryClient;
import ru.ssau.autoreview.repository.AnalysisRepository;
import ru.ssau.autoreview.repository.AnalysisRepository.LatestProjectAnalysis;
import ru.ssau.autoreview.repository.ProjectRepository;
import ru.ssau.autoreview.repository.UserRepository;

@Service
@RequiredArgsConstructor
public class ProjectService {
    static final int DEFAULT_PAGE_SIZE = 50;
    static final int MAX_PAGE_SIZE = 100;
    static final int MAX_QUERY_LENGTH = 100;

    private final ProjectRepository projects;
    private final AnalysisRepository analyses;
    private final UserRepository users;
    private final GithubRepositoryClient github;
    private final ProjectWriter writer;

    /** Свои проекты: недавно проверенные сверху, затем без анализов — новые сверху. */
    public ProjectList list(UUID userId, String query, int page, int pageSize) {
        if (page < 1) throw new IllegalArgumentException("page должен быть не меньше 1");
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) throw new IllegalArgumentException("page_size — от 1 до 100");
        String needle = query == null ? "" : query.strip();
        if (needle.length() > MAX_QUERY_LENGTH) throw new IllegalArgumentException("Поисковый запрос слишком длинный");
        var pageable = PageRequest.of(page - 1, pageSize);
        Page<Project> result = needle.isEmpty()
                ? projects.findAllByOwner_IdOrderByLastAnalysisAtDesc(userId, pageable)
                : projects.searchByOwner(userId, likePattern(needle), pageable);
        List<UUID> projectIds = result.getContent().stream().map(Project::getId).toList();
        Map<UUID, UUID> latest = projectIds.isEmpty() ? Map.of()
                : analyses.findLatestForProjects(userId, projectIds, Instant.now()).stream()
                        .collect(Collectors.toMap(LatestProjectAnalysis::getProjectId, LatestProjectAnalysis::getAnalysisId));
        var items = result.map(project -> ProjectItem.of(project, latest.get(project.getId()))).getContent();
        return new ProjectList(items, result.getTotalElements(), page, pageSize);
    }

    /**
     * Создаёт проект. Порядок: дубль названия → доступ к репозиторию в GitHub (вне транзакции БД) →
     * сохранение с повторной проверкой дубля. Гонку двух одинаковых запросов ловит уникальный индекс.
     */
    public ProjectItem create(UUID userId, CreateProjectRequest request) {
        String name = request.name().strip();
        if (name.isEmpty()) throw new IllegalArgumentException("Введите название проекта");
        if (projects.existsByOwner_IdAndNameIgnoreCase(userId, name)) throw new ProjectNameTakenException();
        User user = users.findById(userId).orElseThrow(() -> new EntityNotFoundException("Пользователь не найден"));
        RepositoryItem repository = github.verify(request.repoFullName(), user.getLogin(), user.getGithubId());
        try {
            return writer.insert(userId, name, repository.fullName());
        } catch (DataIntegrityViolationException exception) {
            throw new ProjectNameTakenException();
        }
    }

    static String likePattern(String query) {
        String escaped = query.toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + escaped + "%";
    }
}
