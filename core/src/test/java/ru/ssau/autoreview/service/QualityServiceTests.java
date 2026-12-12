package ru.ssau.autoreview.service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class QualityServiceTests {
    @Test void csvRowEscapesQuotesSeparatorsAndFormulas() {
        assertEquals("a,\"b,c\",\"say \"\"hi\"\"\",\r\n", QualityService.row("a", "b,c", "say \"hi\"", null));
        assertEquals("'=1+1,'+x,'-y,'@z,-5\r\n", QualityService.row("=1+1", "+x", "-y", "@z", -5));
        assertEquals("\"'=HYPERLINK(\"\"u\"\")\"\r\n", QualityService.row("=HYPERLINK(\"u\")"));
        assertEquals("\"line\nbreak\"\r\n", QualityService.row("line\nbreak"));
    }

    @Test void falsePositiveRateIsNullWithoutMarks() {
        assertNull(QualityService.rate(0, 0));
        assertEquals(0.333, QualityService.rate(1, 2));
        assertEquals(1.0, QualityService.rate(3, 0));
    }

    @Test void periodDefaultsToNinetyDaysAndRejectsInvalidRanges() {
        var period = QualityService.Period.of(null, LocalDate.of(2026, 12, 12));
        assertEquals(LocalDate.of(2026, 9, 14), period.from());
        assertEquals(LocalDate.of(2026, 12, 13).atStartOfDay(ZoneOffset.UTC).toInstant(), period.end());
        assertThrows(IllegalArgumentException.class,
                () -> QualityService.Period.of(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 1)));
        assertThrows(IllegalArgumentException.class,
                () -> QualityService.Period.of(LocalDate.of(2025, 1, 1), LocalDate.of(2026, 12, 1)));
    }

    @Test void queueFilterValidatesValues() {
        var filter = new QualityService.QueueFilter(null, " rel-007 ", null, 1, 50);
        assertEquals("false_positive", filter.type());
        assertEquals("REL-007", filter.ruleId());
        assertEquals("new", filter.status());
        assertThrows(IllegalArgumentException.class, () -> new QualityService.QueueFilter("bad", null, null, 1, 50));
        assertThrows(IllegalArgumentException.class, () -> new QualityService.QueueFilter(null, null, "bad", 1, 50));
        assertThrows(IllegalArgumentException.class, () -> new QualityService.QueueFilter(null, null, null, 0, 50));
        assertThrows(IllegalArgumentException.class, () -> new QualityService.QueueFilter(null, null, null, 1, 101));
    }

    @Test void nativeTimestampsAreConvertedToInstant() {
        var time = OffsetDateTime.of(2026, 12, 12, 10, 0, 0, 0, ZoneOffset.ofHours(4));
        assertEquals(time.toInstant(), QualityService.instant(time));
        assertEquals(time.toInstant(), QualityService.instant(java.sql.Timestamp.from(time.toInstant())));
        assertNull(QualityService.instant(null));
    }
}
