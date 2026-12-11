package ru.ssau.autoreview.dto.project;

import java.time.Instant;
import java.util.UUID;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import ru.ssau.autoreview.entity.Project;

public record ProjectItem(
        UUID id,
        String name,
        @JsonProperty("repo_full_name") String repoFullName,
        @JsonInclude(JsonInclude.Include.ALWAYS)
        @JsonProperty("last_analysis_at") Instant lastAnalysisAt,
        @JsonInclude(JsonInclude.Include.ALWAYS)
        @JsonProperty("last_analysis_id") UUID lastAnalysisId,
        @JsonProperty("created_at") Instant createdAt) {

    public static ProjectItem of(Project project) {
        return of(project, null);
    }

    public static ProjectItem of(Project project, UUID lastAnalysisId) {
        return new ProjectItem(project.getId(), project.getName(), project.getRepoFullName(),
                project.getLastAnalysisAt(), lastAnalysisId, project.getCreatedAt());
    }
}
