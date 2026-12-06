package ru.ssau.autoreview.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AnalysisSourceCleanupTests {
    static final Instant NOW = Instant.parse("2026-12-06T12:00:00Z");
    static final UUID FIRST = UUID.fromString("c1d2e3f4-0000-4000-8000-000000000001");
    static final UUID SECOND = UUID.fromString("c1d2e3f4-0000-4000-8000-000000000002");

    final AnalysisStore store = mock(AnalysisStore.class);
    final AnalysisSourceStorage sources = mock(AnalysisSourceStorage.class);
    final AnalysisSourceCleanup cleanup = new AnalysisSourceCleanup(store, sources);

    @Test
    void deletesSourcesOlderThanSevenDaysAndMarksAnalyses() {
        when(sources.enabled()).thenReturn(true);
        when(store.codeExpired(Instant.parse("2026-11-29T12:00:00Z"), AnalysisSourceCleanup.BATCH))
                .thenReturn(List.of(FIRST, SECOND));
        doThrow(new java.io.UncheckedIOException(new java.io.IOException("busy"))).when(sources).delete(FIRST);

        assertEquals(1, cleanup.cleanup(NOW));

        verify(store, never()).markCodeDeleted(eq(FIRST), any());
        verify(sources).delete(SECOND);
        verify(store).markCodeDeleted(SECOND, NOW);
    }

    @Test
    void withoutSourceDirectoryNothingIsQueried() {
        assertEquals(0, cleanup.cleanup(NOW));
        verifyNoInteractions(store);
    }
}
