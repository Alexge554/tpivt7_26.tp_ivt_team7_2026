package ru.ssau.autoreview.entity;

import java.util.function.Function;

import org.hibernate.proxy.HibernateProxy;

/** Identity comparison that does not initialize Hibernate proxies. */
final class EntityIdentity {

    private EntityIdentity() {
    }

    static <T> boolean equals(T entity, Object other, Class<T> type,
            Function<T, ?> identifier) {
        if (entity == other) {
            return true;
        }
        if (other == null || persistentClass(entity) != persistentClass(other)) {
            return false;
        }

        Object id = identifier(entity, identifier);
        return id != null && id.equals(identifier(type.cast(other), identifier));
    }

    static int hashCode(Object entity) {
        // Stable before and after a generated identifier is assigned.
        return persistentClass(entity).hashCode();
    }

    private static Class<?> persistentClass(Object entity) {
        if (entity instanceof HibernateProxy proxy) {
            return proxy.getHibernateLazyInitializer().getPersistentClass();
        }
        return entity.getClass();
    }

    private static <T> Object identifier(T entity, Function<T, ?> identifier) {
        if (entity instanceof HibernateProxy proxy) {
            return proxy.getHibernateLazyInitializer().getInternalIdentifier();
        }
        return identifier.apply(entity);
    }
}
