package ru.ssau.autoreview;

import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import ru.ssau.autoreview.entity.*;
import ru.ssau.autoreview.entity.enums.*;
import ru.ssau.autoreview.repository.*;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class EntityRepositoryMappingTests {

    @Test
    void hibernateMappingsAndRepositoryQueriesAreValidWithoutDatabase() {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .applySetting("hibernate.connection.provider_class",
                        "org.hibernate.engine.jdbc.connections.internal.UserSuppliedConnectionProviderImpl")
                .applySetting("hibernate.hbm2ddl.auto", "none")
                .applySetting("jakarta.persistence.validation.mode", "none")
                .build();

        try {
            MetadataSources sources = new MetadataSources(registry);
            List<Class<?>> entities = List.of(
                    User.class, UserSession.class, Project.class, Analysis.class,
                    AnalysisFile.class, Finding.class, Feedback.class, Suppression.class,
                    Fix.class, Rule.class, LlmCache.class, WebhookDelivery.class, PrComment.class
            );
            entities.forEach(sources::addAnnotatedClass);

            try (SessionFactory sessionFactory = sources.buildMetadata().buildSessionFactory()) {
                EntityManager entityManager = sessionFactory.createEntityManager();
                try {
                    JpaRepositoryFactory factory = new JpaRepositoryFactory(entityManager);
                    List<Class<?>> repositories = List.of(
                            UserRepository.class, UserSessionRepository.class,
                            ProjectRepository.class, AnalysisRepository.class,
                            AnalysisFileRepository.class, FindingRepository.class,
                            FeedbackRepository.class, SuppressionRepository.class,
                            FixRepository.class, RuleRepository.class, LlmCacheRepository.class,
                            WebhookDeliveryRepository.class, PrCommentRepository.class
                    );

                    for (Class<?> repository : repositories) {
                        assertDoesNotThrow(() -> factory.getRepository(repository),
                                repository.getSimpleName());
                    }
                } finally {
                    entityManager.close();
                }
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    @Test
    void enumValuesMatchDatabaseSpecification() {
        Map<Class<? extends Enum<?>>, List<String>> expected = Map.ofEntries(
                Map.entry(AnalysisSource.class, List.of("web", "cli", "github")),
                Map.entry(AnalysisStatus.class,
                        List.of("queued", "running", "completed", "failed", "cancelled")),
                Map.entry(AnalysisStage.class, List.of("ingest", "parse", "rules", "llm", "report")),
                Map.entry(LlmProviderKind.class, List.of("cloud", "local")),
                Map.entry(Platform.class, List.of("java", "ts_backend", "react", "angular")),
                Map.entry(AnalysisFileStatus.class, List.of("analyzed", "skipped")),
                Map.entry(FileSkipReason.class,
                        List.of("file_too_large", "parse_error", "unsupported_encoding", "excluded")),
                Map.entry(Severity.class, List.of("CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO")),
                Map.entry(RuleCategory.class,
                        List.of("Security", "Reliability", "Performance", "Maintainability", "Accessibility")),
                Map.entry(FeedbackType.class, List.of("false_positive", "fixed")),
                Map.entry(FixStatus.class, List.of("verified", "not_fixed", "apply_failed")),
                Map.entry(LlmPurpose.class, List.of("verify", "llm_rule", "explain", "fix")),
                Map.entry(PrCommentKind.class, List.of("inline", "summary"))
        );

        expected.forEach((enumType, names) -> assertEquals(names,
                Arrays.stream(enumType.getEnumConstants()).map(Enum::name).toList(),
                enumType.getSimpleName()));
    }
}
