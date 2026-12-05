package ru.ssau.autoreview.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import ru.ssau.autoreview.dto.analysis.AnalysisReport.Status;
import ru.ssau.autoreview.github.GithubPullRequestClient;
import ru.ssau.autoreview.repository.RuleRepository;

/**
 * {@code POST /api/v1/analyses} и {@code POST /api/v1/analyses/{id}/cancel}.
 *
 * <p>Порядок запуска: проверка тела → проект пользователя (чужой — 404) → актуальный PR из GitHub с проверкой
 * установки App и доступа пользователя, лимитов и наличия проверяемых файлов → запись анализа queued со снимком
 * настроек и head SHA → постановка в очередь воркера. Запросы к GitHub выполняются вне транзакции БД.
 */
@Service
@RequiredArgsConstructor
public class AnalysisLaunchService {
    private final RuleRepository rules;
    private final ProjectAccessService access;
    private final GithubPullRequestClient github;
    private final AnalysisStore store;
    private final AnalysisWorker worker;
    private final AnalysisReportService reports;
    private final ru.ssau.autoreview.llm.LlmService llm;

    record Request(UUID projectId, int pullRequestNumber, JsonNode settings) {}

    public Status start(UUID userId, JsonNode body) {
        Request request = parse(body);
        var launch = AnalysisLaunchSettings.parse(request.settings(), rules.findAll(Sort.by("id")),
                new AnalysisLaunchSettings.LlmAvailability(llm.available(), llm.providerKind()));
        var repository = access.ownedRepository(request.projectId(), userId);
        var pr = github.files(repository, request.pullRequestNumber());
        if (pr.totals().to_check() == 0) throw AnalysisLaunchException.noSupportedFiles();
        UUID id = store.create(userId, request.projectId(), pr, launch);
        worker.submit(new AnalysisWorker.Job(id, repository, pr, launch));
        return reports.status(id, userId);
    }

    public Status cancel(UUID id, UUID userId) {
        store.cancel(id, userId);
        return reports.status(id, userId);
    }

    static Request parse(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw AnalysisLaunchException.invalid(List.of(AnalysisLaunchException.field(
                    "", "invalid_type", "Тело запроса должно быть объектом")));
        }
        var fields = new ArrayList<Map<String, String>>();
        UUID projectId = null;
        JsonNode project = body.path("project_id");
        if (project.isMissingNode() || project.isNull()) {
            fields.add(AnalysisLaunchException.field("project_id", "required", "Выберите проект"));
        } else {
            try {
                if (!project.isTextual()) throw new IllegalArgumentException();
                projectId = UUID.fromString(project.textValue());
                if (!projectId.toString().equalsIgnoreCase(project.textValue())) throw new IllegalArgumentException();
            } catch (IllegalArgumentException exception) {
                fields.add(AnalysisLaunchException.field("project_id", "invalid_type", "Некорректный идентификатор проекта"));
            }
        }
        int number = 0;
        JsonNode pr = body.path("pull_request_number");
        if (pr.isMissingNode() || pr.isNull()) {
            fields.add(AnalysisLaunchException.field("pull_request_number", "required", "Выберите Pull Request"));
        } else if (!pr.isIntegralNumber() || !pr.canConvertToInt()) {
            fields.add(AnalysisLaunchException.field("pull_request_number", "invalid_type", "Номер PR должен быть целым числом"));
        } else if (pr.intValue() <= 0) {
            fields.add(AnalysisLaunchException.field("pull_request_number", "out_of_range", "Номер PR должен быть больше нуля"));
        } else {
            number = pr.intValue();
        }
        if (!fields.isEmpty()) throw AnalysisLaunchException.invalid(fields);
        return new Request(projectId, number, body.get("settings"));
    }
}
