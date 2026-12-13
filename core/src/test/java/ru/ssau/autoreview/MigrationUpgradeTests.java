package ru.ssau.autoreview;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

@Tag("postgres")
class MigrationUpgradeTests {
    @Test
    void upgradesV1ProjectWithoutLosingRepositoryOrSummary() throws Exception {
        try (Schema schema = new Schema()) {
            schema.sql("insert into users(id,github_id,login) values ('11111111-1111-4111-8111-111111111111',1,'migration')");
            schema.sql("insert into projects(owner_id,name,repo_url) values ('11111111-1111-4111-8111-111111111111','Legacy','https://github.com/acme/repository.git')");
            schema.latest().migrate();
            assertEquals("acme/repository", schema.string("select repo_full_name from projects"));
            assertEquals("https://github.com/acme/repository.git", schema.string("select repo_url from projects"));
            assertEquals("30", schema.string("select count(*) from rules"));
            assertEquals("6", schema.string("select count(*) from rules where category='Accessibility'"));
            assertEquals("1", schema.string("select count(*) from information_schema.columns where table_schema=current_schema() and table_name='analyses' and column_name='summary'"));
            // Literal Spring placeholders in catalogue examples must survive Flyway parsing.
            assertTrue(schema.string("select docs::text from rules where id='SEC-001'").contains("${jwt.secret}"));
        }
    }

    @Test
    void unmappableProjectRollsMigrationBackWithoutDeletingData() throws Exception {
        try (Schema schema = new Schema()) {
            schema.sql("insert into users(id,github_id,login) values ('11111111-1111-4111-8111-111111111111',1,'migration')");
            schema.sql("insert into projects(owner_id,name) values ('11111111-1111-4111-8111-111111111111','Unmapped')");
            assertThrows(org.flywaydb.core.api.FlywayException.class, () -> schema.latest().migrate());
            assertEquals("1", schema.string("select count(*) from projects"));
            assertEquals("0", schema.string("select count(*) from information_schema.columns where table_schema=current_schema() and table_name='projects' and column_name='repo_full_name'"));
        }
    }

    private static class Schema implements AutoCloseable {
        private final String name = "migration_" + UUID.randomUUID().toString().replace("-", "");
        private final String url = System.getenv("TEST_DB_URL");
        private final String user = System.getenv("TEST_DB_USERNAME");
        private final String password = System.getenv().getOrDefault("TEST_DB_PASSWORD", "");
        private final Connection connection;

        Schema() throws Exception {
            if (url == null || user == null) throw new IllegalStateException("TEST_DB_URL and TEST_DB_USERNAME are required");
            connection = DriverManager.getConnection(url, user, password);
            try {
                sql("create schema " + name);
                sql("set search_path to " + name);
                Flyway.configure().dataSource(url, user, password).schemas(name).defaultSchema(name)
                        .target("1").load().migrate();
            } catch (Exception exception) {
                close();
                throw exception;
            }
        }

        Flyway latest() {
            return Flyway.configure().dataSource(url, user, password).schemas(name).defaultSchema(name).load();
        }

        void sql(String sql) throws Exception {
            try (var statement = connection.createStatement()) { statement.execute(sql); }
        }

        String string(String sql) throws Exception {
            try (var statement = connection.createStatement(); var rows = statement.executeQuery(sql)) {
                assertTrue(rows.next());
                return rows.getString(1);
            }
        }

        public void close() throws Exception {
            try { sql("drop schema if exists " + name + " cascade"); }
            finally { connection.close(); }
        }
    }
}
