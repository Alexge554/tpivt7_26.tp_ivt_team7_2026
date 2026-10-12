package ru.ssau.autoreview;

import java.lang.reflect.Field;
import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import jakarta.persistence.Id;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.BeanUtils;
import ru.ssau.autoreview.entity.*;

import static org.junit.jupiter.api.Assertions.*;

class EntityIdentityTests {

    static Stream<Class<?>> entities() {
        return Stream.of(User.class, UserSession.class, Project.class, Analysis.class,
                AnalysisFile.class, Finding.class, Feedback.class, Suppression.class,
                Fix.class, Rule.class, LlmCache.class, WebhookDelivery.class, PrComment.class);
    }

    @ParameterizedTest
    @MethodSource("entities")
    void distinctNewEntitiesDoNotCompareEqual(Class<?> type) {
        Object first = BeanUtils.instantiateClass(type);
        Object second = BeanUtils.instantiateClass(type);

        assertEquals(first, first);
        assertNotEquals(first, second);
        assertNotEquals(second, first);
        assertNotEquals(first, null);
    }

    @ParameterizedTest
    @MethodSource("entities")
    void sameIdentityIgnoresOtherProperties(Class<?> type) throws Exception {
        Object first = BeanUtils.instantiateClass(type);
        Object second = BeanUtils.instantiateClass(type);
        assignIdentifier(first, 1);
        assignIdentifier(second, 1);
        changeState(second);

        assertEquals(first, second);
        assertEquals(second, first);
        assertEquals(first.hashCode(), second.hashCode());
    }

    @ParameterizedTest
    @MethodSource("entities")
    void differentIdentitiesDoNotCompareEqual(Class<?> type) throws Exception {
        Object first = BeanUtils.instantiateClass(type);
        Object second = BeanUtils.instantiateClass(type);
        assignIdentifier(first, 1);
        assignIdentifier(second, 2);

        assertNotEquals(first, second);
    }

    @ParameterizedTest
    @MethodSource("entities")
    void hashSetSurvivesIdentifierAssignmentAndStateChanges(Class<?> type) throws Exception {
        Object entity = BeanUtils.instantiateClass(type);
        Set<Object> set = new HashSet<>();
        set.add(entity);
        int initialHash = entity.hashCode();

        assignIdentifier(entity, 1);
        changeState(entity);

        assertEquals(initialHash, entity.hashCode());
        assertTrue(set.contains(entity));
        assertTrue(set.remove(entity));
    }

    @Test
    void sameUuidDoesNotMakeDifferentEntityTypesEqual() throws Exception {
        User user = BeanUtils.instantiateClass(User.class);
        Project project = BeanUtils.instantiateClass(Project.class);
        assignIdentifier(user, 1);
        assignIdentifier(project, 1);

        assertNotEquals(user, project);
        assertNotEquals(project, user);
    }

    private static void assignIdentifier(Object entity, int value) throws Exception {
        for (Field field : entity.getClass().getDeclaredFields()) {
            if (field.isAnnotationPresent(Id.class)) {
                field.setAccessible(true);
                field.set(entity, field.getType() == UUID.class
                        ? new UUID(0, value) : "identity-" + value);
                return;
            }
        }
        throw new IllegalArgumentException("Entity has no identifier");
    }

    private static void changeState(Object entity) throws Exception {
        if (entity instanceof AnalysisFile file) {
            file.setPath("changed/path.java");
            file.setSizeBytes(123);
            return;
        }
        if (entity instanceof Rule rule) {
            rule.setTitle("Changed title");
            rule.setDocs(Map.of("what", "Changed documentation"));
            return;
        }
        for (Field field : entity.getClass().getDeclaredFields()) {
            if (field.getType() == Instant.class) {
                field.setAccessible(true);
                field.set(entity, Instant.EPOCH);
                return;
            }
        }
        throw new IllegalArgumentException("Entity has no mutable timestamp");
    }
}
