package com.example.aiassistent1.presentation.formatting

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class CalendarTimeZoneClockTest {
    @Test fun clockUsesTheRequestedZoneIncludingFractionalOffsetsAndMidnight() {
        val instant = Instant.parse("2026-12-18T20:45:00Z")
        assertEquals("23:45", CalendarTimeZoneLabels.time(ZoneId.of("Europe/Moscow"), instant))
        assertEquals("00:45", CalendarTimeZoneLabels.time(ZoneId.of("Europe/Samara"), instant))
        assertEquals("02:15", CalendarTimeZoneLabels.time(ZoneId.of("Asia/Kolkata"), instant))
        assertEquals("02:30", CalendarTimeZoneLabels.time(ZoneId.of("Asia/Kathmandu"), instant))
    }

    @Test fun clockAndOffsetFollowTheSameDaylightSavingTransition() {
        val berlin = ZoneId.of("Europe/Berlin")
        val before = Instant.parse("2026-03-29T00:59:00Z")
        val after = before.plusSeconds(60)
        assertEquals("01:59", CalendarTimeZoneLabels.time(berlin, before))
        assertEquals("03:00", CalendarTimeZoneLabels.time(berlin, after))
        assertEquals("UTC+01:00", CalendarTimeZoneLabels.offset(berlin, before))
        assertEquals("UTC+02:00", CalendarTimeZoneLabels.offset(berlin, after))
    }
}
