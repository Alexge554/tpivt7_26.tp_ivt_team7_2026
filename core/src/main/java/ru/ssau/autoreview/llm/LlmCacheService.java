package ru.ssau.autoreview.llm;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.ssau.autoreview.entity.LlmCache;
import ru.ssau.autoreview.entity.enums.LlmPurpose;
import ru.ssau.autoreview.repository.LlmCacheRepository;
import ru.ssau.autoreview.repository.RuleRepository;

/**
 * Кэш проверенных ответов модели в {@code llm_cache} (FR-25): повторный анализ того же кода даёт тот же
 * результат и не тратит запросы (NFR-16). Ключ — SHA-256 от хэша отправленного кода, правила, назначения,
 * версии промпта, версии системных инструкций и модели. Срок хранения 30 дней.
 *
 * <p>Сбой БД при чтении или записи кэша анализ не прерывает: запись считается промахом.
 */
@Service
public class LlmCacheService {
    public static final Duration TTL = Duration.ofDays(30);
    private static final Logger log = LoggerFactory.getLogger(LlmCacheService.class);
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final LlmCacheRepository cache;
    private final RuleRepository rules;
    private final ObjectMapper mapper;
    private final Clock clock;

    @Autowired
    public LlmCacheService(LlmCacheRepository cache, RuleRepository rules, ObjectMapper mapper) {
        this(cache, rules, mapper, Clock.systemUTC());
    }

    LlmCacheService(LlmCacheRepository cache, RuleRepository rules, ObjectMapper mapper, Clock clock) {
        this.cache = cache;
        this.rules = rules;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** Что идентифицирует ответ в кэше. */
    public record Key(String fragmentHash, String ruleId, LlmPurpose purpose, String promptVersion,
            String systemVersion, String model) {
        public String value() {
            return sha256(String.join("\n", fragmentHash, ruleId, purpose.name(), promptVersion, systemVersion, model));
        }
    }

    @Transactional
    public Optional<JsonNode> find(Key key) {
        Instant now = clock.instant();
        try {
            var hit = cache.findByCacheKeyAndExpiresAtAfter(key.value(), now);
            if (hit.isEmpty()) return Optional.empty();
            cache.recordHit(key.value(), now);
            return Optional.of(mapper.valueToTree(hit.get().getResponse()));
        } catch (DataAccessException exception) {
            log.warn("LLM cache read failed: {}", exception.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** Сохраняет проверенный ответ. Устаревшая запись с тем же ключом перезаписывается. */
    public void store(Key key, JsonNode answer) {
        Instant now = clock.instant();
        String value = key.value();
        try {
            Map<String, Object> response = mapper.convertValue(answer, MAP);
            var existing = cache.findById(value).orElse(null);
            if (existing != null && existing.getExpiresAt().isAfter(now)) return; // уже сохранён другим анализом
            LlmCache entry = existing != null ? existing
                    : new LlmCache(value, rules.getReferenceById(key.ruleId()), key.purpose(), key.promptVersion(),
                            key.model(), response, 0, now, null, now.plus(TTL));
            entry.setResponse(response);
            entry.setPromptVersion(key.promptVersion());
            entry.setModel(key.model());
            entry.setHitCount(0);
            entry.setLastHitAt(null);
            entry.setExpiresAt(now.plus(TTL));
            cache.saveAndFlush(entry);
        } catch (DataIntegrityViolationException exception) {
            // Параллельный анализ уже сохранил ответ с этим ключом.
        } catch (DataAccessException exception) {
            log.warn("LLM cache write failed: {}", exception.getClass().getSimpleName());
        }
    }

    static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
