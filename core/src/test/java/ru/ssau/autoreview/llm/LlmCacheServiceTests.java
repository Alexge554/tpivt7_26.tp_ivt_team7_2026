package ru.ssau.autoreview.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import ru.ssau.autoreview.entity.LlmCache;
import ru.ssau.autoreview.entity.Rule;
import ru.ssau.autoreview.entity.enums.LlmPurpose;
import ru.ssau.autoreview.repository.LlmCacheRepository;
import ru.ssau.autoreview.repository.RuleRepository;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LlmCacheServiceTests {
    static final ObjectMapper MAPPER = new ObjectMapper();
    final Instant now = Instant.parse("2026-12-06T10:00:00Z");
    final LlmCacheRepository repository = mock(LlmCacheRepository.class);
    final RuleRepository rules = mock(RuleRepository.class);
    final LlmCacheService service = new LlmCacheService(repository, rules, MAPPER, Clock.fixed(now, ZoneOffset.UTC));
    final LlmCacheService.Key key = new LlmCacheService.Key("hash", "SEC-004", LlmPurpose.verify, "v1.s1", "system.v1", "deepseek-flash");
    final Rule rule = BeanUtils.instantiateClass(Rule.class);

    LlmCache entry(Instant expires) {
        return new LlmCache(key.value(), rule, LlmPurpose.verify, "v1.s1", "deepseek-flash",
                new HashMap<>(Map.of("verdict", "problem", "confidence", 0.9)), 0, now.minus(Duration.ofDays(1)), null, expires);
    }

    @Test void hitReturnsStoredAnswerAndRecordsHit() {
        when(repository.findByCacheKeyAndExpiresAtAfter(key.value(), now)).thenReturn(Optional.of(entry(now.plus(Duration.ofDays(1)))));
        var answer = service.find(key).orElseThrow();
        assertEquals("problem", answer.path("verdict").asText());
        assertEquals(0.9, answer.path("confidence").asDouble());
        verify(repository).recordHit(key.value(), now);
    }

    @Test void missReturnsEmpty() {
        when(repository.findByCacheKeyAndExpiresAtAfter(anyString(), any())).thenReturn(Optional.empty());
        assertTrue(service.find(key).isEmpty());
        verify(repository, never()).recordHit(anyString(), any());
    }

    @Test void storeCreatesEntryForThirtyDays() throws Exception {
        when(repository.findById(key.value())).thenReturn(Optional.empty());
        when(rules.getReferenceById("SEC-004")).thenReturn(rule);
        service.store(key, MAPPER.readTree("{\"verdict\":\"not_problem\",\"confidence\":0.7}"));
        var saved = ArgumentCaptor.forClass(LlmCache.class);
        verify(repository).saveAndFlush(saved.capture());
        assertEquals(key.value(), saved.getValue().getCacheKey());
        assertEquals("not_problem", saved.getValue().getResponse().get("verdict"));
        assertEquals("v1.s1", saved.getValue().getPromptVersion());
        assertEquals("deepseek-flash", saved.getValue().getModel());
        assertEquals(LlmPurpose.verify, saved.getValue().getPurpose());
        assertEquals(now.plus(Duration.ofDays(30)), saved.getValue().getExpiresAt());
    }

    @Test void validEntryIsNotOverwritten() throws Exception {
        when(repository.findById(key.value())).thenReturn(Optional.of(entry(now.plus(Duration.ofDays(3)))));
        service.store(key, MAPPER.readTree("{\"verdict\":\"not_problem\"}"));
        verify(repository, never()).saveAndFlush(any());
    }

    @Test void expiredEntryIsReplaced() throws Exception {
        var old = entry(now.minus(Duration.ofDays(1)));
        when(repository.findById(key.value())).thenReturn(Optional.of(old));
        service.store(key, MAPPER.readTree("{\"verdict\":\"not_problem\"}"));
        verify(repository).saveAndFlush(old);
        assertEquals("not_problem", old.getResponse().get("verdict"));
        assertEquals(now.plus(Duration.ofDays(30)), old.getExpiresAt());
    }

    @Test void databaseErrorsDoNotBreakAnalysis() throws Exception {
        when(repository.findByCacheKeyAndExpiresAtAfter(anyString(), any())).thenThrow(new DataAccessResourceFailureException("down"));
        assertTrue(service.find(key).isEmpty());
        when(repository.findById(anyString())).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate"));
        assertDoesNotThrow(() -> service.store(key, MAPPER.readTree("{\"verdict\":\"problem\"}")));
    }
}
