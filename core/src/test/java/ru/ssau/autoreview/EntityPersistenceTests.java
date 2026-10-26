package ru.ssau.autoreview;

import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import ru.ssau.autoreview.dto.auth.GithubProfile;
import ru.ssau.autoreview.entity.*;
import ru.ssau.autoreview.entity.enums.*;
import ru.ssau.autoreview.repository.LlmCacheRepository;
import ru.ssau.autoreview.repository.UserRepository;
import ru.ssau.autoreview.service.GithubUserService;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
@Tag("postgres")
@ActiveProfiles("test")
class EntityPersistenceTests {

    @Autowired private EntityManager entityManager;
    @Autowired private GithubUserService githubUsers;
    @Autowired private LlmCacheRepository cacheRepository;
    @Autowired private UserRepository userRepository;

    @Test
    void databaseGeneratedValuesAreAvailableAfterInsertAndUpdate() {
        User user = testUser();
        Project project = BeanUtils.instantiateClass(Project.class);
        project.setOwner(user);
        project.setRepoFullName("acme/test");
        project.setName("Generated values");
        entityManager.persist(project);

        Finding finding = testFinding();
        Feedback feedback = BeanUtils.instantiateClass(Feedback.class);
        feedback.setFinding(finding);
        feedback.setAuthor(user);
        feedback.setType(FeedbackType.fixed);
        entityManager.persist(feedback);

        PrComment comment = BeanUtils.instantiateClass(PrComment.class);
        comment.setRepoFullName("review/test");
        comment.setPrNumber(1);
        comment.setKind(PrCommentKind.summary);
        comment.setGithubCommentId(testGithubId());
        comment.setLastAnalysis(finding.getAnalysis());
        entityManager.persist(comment);
        entityManager.flush();

        assertNotNull(project.getUpdatedAt());
        assertNotNull(feedback.getUpdatedAt());
        assertNotNull(comment.getUpdatedAt());
        assertEquals((short) 1, finding.getSeverityRank());

        // now() is constant within a PostgreSQL transaction. Deliberately stale
        // in-memory values prove that UPDATE retrieves the database values again.
        project.setUpdatedAt(Instant.EPOCH);
        feedback.setUpdatedAt(Instant.EPOCH);
        comment.setUpdatedAt(Instant.EPOCH);
        finding.setSeverityRank((short) 99);
        project.setName("Updated project");
        feedback.setComment("Updated feedback");
        comment.setRepoFullName("review/updated");
        finding.setSeverity(Severity.LOW);
        entityManager.flush();

        assertTrue(project.getUpdatedAt().isAfter(Instant.EPOCH));
        assertTrue(feedback.getUpdatedAt().isAfter(Instant.EPOCH));
        assertTrue(comment.getUpdatedAt().isAfter(Instant.EPOCH));
        assertEquals((short) 4, finding.getSeverityRank());
        assertEquals("Updated project", entityManager.createNativeQuery(
                "select name from projects where id = :id", String.class)
                .setParameter("id", project.getId()).getSingleResult());
    }

    @Test
    void equalityWithDetachedProxiesDoesNotInitializeThem() {
        User user = testUser();
        Rule rule = testRule();
        WebhookDelivery delivery = BeanUtils.instantiateClass(WebhookDelivery.class);
        delivery.setDeliveryId(UUID.randomUUID());
        delivery.setEvent("ping");
        entityManager.persist(delivery);
        entityManager.flush();
        entityManager.clear();

        User userProxy = entityManager.getReference(User.class, user.getId());
        Rule ruleProxy = entityManager.getReference(Rule.class, rule.getId());
        WebhookDelivery deliveryProxy = entityManager.getReference(
                WebhookDelivery.class, delivery.getDeliveryId());
        entityManager.clear();

        assertProxyIdentity(user, userProxy);
        assertProxyIdentity(rule, ruleProxy);
        assertProxyIdentity(delivery, deliveryProxy);
    }

    @Test
    void hashSetSurvivesActualPersistenceAndProfileUpdate() {
        User user = new User(null, testGithubId(), "identity-test", null, null, null, null);
        Set<User> users = new HashSet<>();
        users.add(user);
        int hashBeforeSave = user.hashCode();

        entityManager.persist(user);
        entityManager.flush();
        assertNotNull(user.getId());
        user.setLogin("identity-updated");
        user.setLastLoginAt(Instant.now());
        entityManager.flush();

        assertEquals(hashBeforeSave, user.hashCode());
        assertTrue(users.contains(user));
        assertTrue(users.remove(user));
    }

    @Test
    void cacheBulkUpdateRefreshesReadsAndPreservesPendingChanges() {
        User user = testUser();
        LlmCache cache = BeanUtils.instantiateClass(LlmCache.class);
        cache.setCacheKey("a".repeat(64));
        cache.setRule(testRule());
        cache.setPurpose(LlmPurpose.verify);
        cache.setPromptVersion("v1");
        cache.setModel("test-model");
        cache.setResponse(Map.of("verified", true));
        entityManager.persist(cache);
        entityManager.flush();
        user.setName("Pending profile change");
        Instant now = Instant.now();

        assertEquals(1, cacheRepository.recordHit(cache.getCacheKey(), now));
        assertFalse(entityManager.contains(cache));
        LlmCache reloaded = cacheRepository.findByCacheKeyAndExpiresAtAfter(cache.getCacheKey(), now)
                .orElseThrow();
        assertEquals(1, reloaded.getHitCount());
        assertNotNull(reloaded.getLastHitAt());
        assertEquals("Pending profile change", userRepository.findById(user.getId())
                .orElseThrow().getName());
        assertEquals(0, cacheRepository.recordHit(cache.getCacheKey(), cache.getExpiresAt()));
    }

    private Finding testFinding() {
        Analysis analysis = BeanUtils.instantiateClass(Analysis.class);
        analysis.setSource(AnalysisSource.cli);
        analysis.setLlmEnabled(false);
        entityManager.persist(analysis);

        AnalysisFile file = BeanUtils.instantiateClass(AnalysisFile.class);
        file.setAnalysis(analysis);
        file.setPath("Test.java");
        file.setPlatform(Platform.java);
        file.setStatus(AnalysisFileStatus.analyzed);
        entityManager.persist(file);

        Finding finding = BeanUtils.instantiateClass(Finding.class);
        finding.setAnalysis(analysis);
        finding.setFile(file);
        finding.setRule(testRule());
        finding.setSeverity(Severity.CRITICAL);
        finding.setLineStart(1);
        finding.setLineEnd(1);
        finding.setSnippet("test code");
        finding.setMessage("Test finding");
        finding.setRecommendation("Test recommendation");
        finding.setFingerprint("b".repeat(64));
        entityManager.persist(finding);
        return finding;
    }

    private Rule testRule() {
        Rule rule = BeanUtils.instantiateClass(Rule.class);
        rule.setId("SEC-999");
        rule.setTitle("Test rule");
        rule.setCategory(RuleCategory.Security);
        rule.setPlatforms(new Platform[] { Platform.java });
        rule.setDefaultSeverity(Severity.HIGH);
        rule.setStage((short) 1);
        rule.setSpecVersion("test");
        entityManager.persist(rule);
        return rule;
    }

    private User testUser() {
        return githubUsers.registerOrUpdate(
                new GithubProfile(testGithubId(), "persistence-test", null, null));
    }

    private long testGithubId() {
        return 8_000_000_000_000_000_000L
                + (UUID.randomUUID().getLeastSignificantBits() & 0x0000FFFFFFFFFFFFL);
    }

    private static void assertProxyIdentity(Object entity, Object proxy) {
        assertFalse(Hibernate.isInitialized(proxy));
        assertEquals(entity, proxy);
        assertEquals(proxy, entity);
        assertEquals(entity.hashCode(), proxy.hashCode());
        assertFalse(Hibernate.isInitialized(proxy));
    }
}
