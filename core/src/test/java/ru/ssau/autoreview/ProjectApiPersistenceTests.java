package ru.ssau.autoreview;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import ru.ssau.autoreview.entity.Analysis;
import ru.ssau.autoreview.entity.Project;
import ru.ssau.autoreview.entity.User;
import ru.ssau.autoreview.entity.enums.AnalysisSource;
import ru.ssau.autoreview.dto.project.ProjectItem;
import ru.ssau.autoreview.repository.ProjectRepository;
import ru.ssau.autoreview.service.ProjectNameTakenException;
import ru.ssau.autoreview.service.ProjectService;
import ru.ssau.autoreview.service.ProjectWriter;
import static org.junit.jupiter.api.Assertions.*;

/** Запросы списка и создания проектов на настоящем PostgreSQL (профиль test, TEST_DB_URL). */
@SpringBootTest
@ActiveProfiles("test")
@Tag("postgres")
@Transactional
class ProjectApiPersistenceTests {
    @Autowired private EntityManager entityManager;
    @Autowired private ProjectRepository projects;
    @Autowired private ProjectService service;
    @Autowired private ProjectWriter writer;

    private User user(String login) {
        User user = BeanUtils.instantiateClass(User.class);
        user.setGithubId(ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE));
        user.setLogin(login);
        entityManager.persist(user);
        return user;
    }

    private Project project(User owner, String name, Instant lastAnalysisAt) {
        Project project = BeanUtils.instantiateClass(Project.class);
        project.setOwner(owner);
        project.setName(name);
        project.setRepoFullName("acme/" + name.replaceAll("[^A-Za-z0-9]", "-"));
        project.setLastAnalysisAt(lastAnalysisAt);
        entityManager.persist(project);
        return project;
    }

    @Test
    void searchIsCaseInsensitiveTreatsWildcardsLiterallyAndHidesForeignProjects() {
        User owner = user("owner"), stranger = user("stranger");
        project(owner, "Shop-Backend", Instant.parse("2026-10-01T00:00:00Z"));
        project(owner, "shop_web", null);
        project(owner, "shopXweb", null);
        project(stranger, "shop-foreign", null);
        entityManager.flush();

        var all = projects.searchByOwner(owner.getId(), "%shop%", PageRequest.of(0, 50));
        assertEquals(3, all.getTotalElements());
        assertEquals("Shop-Backend", all.getContent().getFirst().getName(), "проверенные недавно — сверху");

        var literal = projects.searchByOwner(owner.getId(), "%shop\\_%", PageRequest.of(0, 50));
        assertEquals(List.of("shop_web"), literal.map(Project::getName).getContent());
    }

    @Test
    void listReturnsTheLatestVisibleAnalysisPerProject() {
        var owner = user("owner-latest");
        var stranger = user("stranger-latest");
        var now = Instant.now();
        var shop = project(owner, "shop", now);
        var empty = project(owner, "empty", null);
        var other = project(owner, "other", now.minus(1, ChronoUnit.DAYS));

        analysis(shop, owner, now.minus(9, ChronoUnit.DAYS), now.plus(1, ChronoUnit.DAYS));
        var latest = analysis(shop, owner, now.minus(8, ChronoUnit.DAYS), now.plus(1, ChronoUnit.DAYS));
        analysis(shop, owner, now.minus(7, ChronoUnit.DAYS), now.minus(1, ChronoUnit.DAYS));
        analysis(shop, stranger, now.minus(6, ChronoUnit.DAYS), now.plus(1, ChronoUnit.DAYS));
        var otherAnalysis = analysis(other, owner, now.minus(1, ChronoUnit.DAYS), now.plus(1, ChronoUnit.DAYS));
        entityManager.flush();

        var items = service.list(owner.getId(), null, 1, 50).items();
        assertEquals(List.of(shop.getId(), other.getId(), empty.getId()), items.stream().map(ProjectItem::id).toList());
        assertEquals(latest.getId(), items.get(0).lastAnalysisId());
        assertEquals(otherAnalysis.getId(), items.get(1).lastAnalysisId());
        assertNull(items.get(2).lastAnalysisId());
        assertEquals(latest.getId(), service.list(owner.getId(), "shop", 1, 10).items().getFirst().lastAnalysisId());
    }

    private Analysis analysis(Project project, User owner, Instant createdAt, Instant expiresAt) {
        var analysis = BeanUtils.instantiateClass(Analysis.class);
        analysis.setSource(AnalysisSource.web);
        analysis.setOwner(owner);
        analysis.setProject(project);
        analysis.setRepoFullName(project.getRepoFullName());
        analysis.setPrNumber(128);
        analysis.setHeadSha("a".repeat(40));
        analysis.setCreatedAt(createdAt);
        analysis.setExpiresAt(expiresAt);
        entityManager.persist(analysis);
        return analysis;
    }

    @Test
    void writerRejectsDuplicateNameIgnoringCase() {
        User owner = user("writer");
        entityManager.flush();
        var created = writer.insert(owner.getId(), "Shop", "acme/shop");
        assertNotNull(created.id());
        assertNotNull(created.createdAt());
        assertNull(created.lastAnalysisAt());
        assertThrows(ProjectNameTakenException.class, () -> writer.insert(owner.getId(), "SHOP", "acme/shop-2"));
        assertTrue(projects.existsByOwner_IdAndNameIgnoreCase(owner.getId(), "shop"));
    }
}
