package ru.ssau.autoreview;

import java.time.Instant;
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
import ru.ssau.autoreview.entity.Project;
import ru.ssau.autoreview.entity.User;
import ru.ssau.autoreview.repository.ProjectRepository;
import ru.ssau.autoreview.service.ProjectNameTakenException;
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
