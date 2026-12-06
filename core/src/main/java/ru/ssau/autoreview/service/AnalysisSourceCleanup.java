package ru.ssau.autoreview.service;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Удаляет сохранённые исходники через 7 дней после завершения проверки: столько их показывает карточка замечания
 * и использует исправление. У анализа заполняется {@code code_deleted_at}; замечания и отчёт остаются.
 */
@Component
public class AnalysisSourceCleanup {
    static final Duration KEEP = Duration.ofDays(7);
    static final int BATCH = 500;
    private static final Logger log = LoggerFactory.getLogger(AnalysisSourceCleanup.class);

    private final AnalysisStore store;
    private final AnalysisSourceStorage sources;

    public AnalysisSourceCleanup(AnalysisStore store, AnalysisSourceStorage sources) {
        this.store = store;
        this.sources = sources;
    }

    @Scheduled(cron = "${autoreview.analysis.source-cleanup-cron:0 17 * * * *}")
    public void run() {
        cleanup(Instant.now());
    }

    /** Число анализов, у которых удалён код. Ошибка по одному анализу не останавливает остальные. */
    int cleanup(Instant now) {
        if (!sources.enabled()) return 0;
        int deleted = 0;
        for (UUID id : store.codeExpired(now.minus(KEEP), BATCH)) {
            try {
                sources.delete(id);
                store.markCodeDeleted(id, now);
                deleted++;
            } catch (RuntimeException exception) {
                log.warn("Could not delete sources of analysis {}: {}", id, exception.getClass().getSimpleName());
            }
        }
        if (deleted > 0) log.info("Deleted sources of {} analyses", deleted);
        return deleted;
    }
}
