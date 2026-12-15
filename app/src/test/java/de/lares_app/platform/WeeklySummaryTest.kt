/*
 * Lares – blocks distracting apps and websites; loosening needs a guardian code.
 * Copyright (C) 2026 Lares contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package de.lares_app.platform

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class WeeklySummaryTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun millis(t: String) = LocalDateTime.parse(t).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `due time is this week's slot once it has passed`() {
        // 2026-12-13 is a Sunday.
        assertEquals(millis("2026-12-13T18:00"), WeeklySummary.lastDue(millis("2026-12-15T09:00"), 7, 18 * 60, zone))
        assertEquals(millis("2026-12-13T18:00"), WeeklySummary.lastDue(millis("2026-12-13T18:00"), 7, 18 * 60, zone))
    }

    @Test
    fun `before the slot on its day the previous week's counts`() {
        assertEquals(millis("2026-12-06T18:00"), WeeklySummary.lastDue(millis("2026-12-13T17:59"), 7, 18 * 60, zone))
    }

    @Test
    fun `other weekdays`() {
        // Monday 08:30, asked on Wednesday.
        assertEquals(millis("2026-12-14T08:30"), WeeklySummary.lastDue(millis("2026-12-16T12:00"), 1, 8 * 60 + 30, zone))
    }
}
