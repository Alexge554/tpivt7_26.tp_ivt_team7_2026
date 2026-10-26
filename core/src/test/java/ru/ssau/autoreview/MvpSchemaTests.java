package ru.ssau.autoreview;

import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Tag("postgres")
@Transactional
class MvpSchemaTests {
    @Autowired JdbcTemplate jdbc;

    private UUID project() {
        UUID owner = UUID.randomUUID();
        UUID project = UUID.randomUUID();
        jdbc.update("insert into users(id,github_id,login) values (?,?,?)", owner,
                Math.abs(owner.getLeastSignificantBits() / 2) + 1, "schema-test");
        jdbc.update("insert into projects(id,owner_id,name,repo_full_name) values (?,?,?,?)",
                project, owner, "Schema", "acme/repo");
        return project;
    }

    @Test
    void webAnalysisAcceptsProjectAndPrAndDefaultsToNoLlm() {
        UUID project = project();
        UUID owner = jdbc.queryForObject("select owner_id from projects where id=?", UUID.class, project);
        UUID analysis = jdbc.queryForObject("""
                insert into analyses(project_id,owner_id,source,settings,repo_full_name,pr_number,head_sha)
                values (?,?,'web','{}','acme/repo',1,repeat('a',40)) returning id
                """, UUID.class, project, owner);
        assertEquals(false, jdbc.queryForObject("select llm_enabled from analyses where id=?", Boolean.class, analysis));
    }

    @Test
    void webAnalysisWithoutProjectIsRejected() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                insert into analyses(source,settings,repo_full_name,pr_number,head_sha)
                values ('web','{}','acme/repo',1,repeat('a',40))
                """));
    }

    @Test
    void repositoryBindingCannotBeChangedWithSql() {
        UUID project = project();
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "update projects set repo_full_name='acme/other' where id=?", project));
    }

    @Test
    void expiredBeforeCreationSessionIsRejected() {
        UUID project = project();
        UUID owner = jdbc.queryForObject("select owner_id from projects where id=?", UUID.class, project);
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                insert into sessions(user_id,token_hash,created_at,expires_at)
                values (?,repeat('b',64),now(),now()-interval '1 day')
                """, owner));
    }

    @Test
    void catalogueContainsTwentyTwoStaticAndTwoLlmRules() {
        assertEquals(22, jdbc.queryForObject("select count(*) from rules where check_type='static'", Integer.class));
        assertEquals(2, jdbc.queryForObject("select count(*) from rules where check_type='llm'", Integer.class));
        assertEquals(2, jdbc.queryForObject("select count(*) from rules where check_type='llm' and id in ('SEC-003','REL-002')", Integer.class));
    }
}
