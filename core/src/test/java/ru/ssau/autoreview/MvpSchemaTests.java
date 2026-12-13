package ru.ssau.autoreview;

import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.web.servlet.MockMvc;
import jakarta.servlet.http.Cookie;
import ru.ssau.autoreview.service.RuleCatalogueService;
import ru.ssau.autoreview.service.UserSessionService;
import ru.ssau.autoreview.dto.rules.RuleItem;
import ru.ssau.autoreview.entity.enums.CheckType;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Tag("postgres")
@Transactional
class MvpSchemaTests {
    @Autowired JdbcTemplate jdbc;
    @Autowired RuleCatalogueService ruleCatalogue;
    @Autowired UserSessionService sessions;
    @Autowired MockMvc mvc;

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
        assertEquals(28, jdbc.queryForObject("select count(*) from rules where check_type='static'", Integer.class));
        assertEquals(2, jdbc.queryForObject("select count(*) from rules where check_type='llm'", Integer.class));
        assertEquals(2, jdbc.queryForObject("select count(*) from rules where check_type='llm' and id in ('SEC-003','REL-002')", Integer.class));
    }

    @Test
    void catalogueReadsAllSeededRulesInOrderWithActualAvailability() throws Exception {
        var catalogue = ruleCatalogue.list();
        assertEquals(30, catalogue.total());
        assertEquals(30, catalogue.items().size());
        assertEquals(28, catalogue.items().stream()
                .filter(rule -> rule.checkType() == CheckType.STATIC).count());
        assertEquals(java.util.Set.of("SEC-003", "REL-002"), catalogue.items().stream()
                .filter(rule -> rule.checkType() == CheckType.LLM)
                .map(RuleItem::id).collect(java.util.stream.Collectors.toSet()));
        var ids = catalogue.items().stream().map(RuleItem::id).toList();
        assertEquals(ids.stream().sorted().toList(), ids);
        for (var rule : catalogue.items()) {
            assertEquals(ru.ssau.autoreview.analysis.ImplementedRules.contains(rule.id()), rule.available(), rule.id());
            assertFalse(rule.title().isBlank());
            assertNotNull(rule.category());
            assertNotNull(rule.defaultSeverity());
            assertFalse(rule.platforms().isEmpty());
            assertEquals(jdbc.queryForObject("select enabled_by_default from rules where id=?",
                    Boolean.class, rule.id()), rule.enabledByDefault());
        }
        UUID owner = jdbc.queryForObject("select owner_id from projects where id=?", UUID.class, project());
        var session = sessions.create(owner);
        mvc.perform(get("/api/v1/rules").cookie(new Cookie("autoreview_session", session.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(30))
                .andExpect(jsonPath("$.items.length()").value(30))
                .andExpect(jsonPath("$.items[?(@.check_type == 'static')]", org.hamcrest.Matchers.hasSize(28)))
                .andExpect(jsonPath("$.items[?(@.check_type == 'llm')]", org.hamcrest.Matchers.hasSize(2)))
                .andExpect(jsonPath("$.items[?(@.available == true)]", org.hamcrest.Matchers.hasSize(28)))
                .andExpect(jsonPath("$.items[?(@.category == 'Accessibility')]", org.hamcrest.Matchers.hasSize(6)))
                .andExpect(jsonPath("$.items[?(@.id == 'MNT-001')].available", org.hamcrest.Matchers.contains(true)))
                .andExpect(jsonPath("$.items[?(@.id == 'REL-007')].available", org.hamcrest.Matchers.contains(true)))
                .andExpect(jsonPath("$.items[?(@.id == 'REL-002')].available", org.hamcrest.Matchers.contains(false)))
                .andExpect(jsonPath("$.items[?(@.id == 'PERF-001')].available", org.hamcrest.Matchers.contains(true)))
                .andExpect(jsonPath("$.items[?(@.id == 'PERF-006')].available", org.hamcrest.Matchers.contains(true)))
                .andExpect(jsonPath("$.items[?(@.id == 'SEC-006')].available", org.hamcrest.Matchers.contains(true)))
                .andExpect(jsonPath("$.items[?(@.id == 'SEC-003')].available", org.hamcrest.Matchers.contains(false)));
    }
}
