/*
 * Lares – blocks distracting apps and websites; loosening needs a guardian code.
 * Copyright (C) 2026 Lares contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package de.lares_app.core.stats

import de.lares_app.core.policy.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DayStatsTest {
    private val hour = 3_600_000L
    private val day = 24 * hour

    @Test fun countsEachSecondOnceButEveryOwner() {
        // A rule and its group's window budget both count the same second.
        val d = DayStats(0).plus(Decision.Allow(countedRuleIds = setOf(1L), countedWindowKeys = setOf("g3|7/w1@2026-12-14")), 1_000)!!
        assertEquals(1_000L, d.usedMillis)
        assertEquals(mapOf("r1" to 1_000L, "g3" to 1_000L), d.owners)
        assertNull(d.plus(Decision.Allow(), 1_000)) // nothing counted (e.g. a free window)
        assertEquals(1, d.plusBlock().blocks)
    }

    @Test fun weekComparison() {
        val today = 20 * day
        val days = (6..20).map { StatsDay(it * day, if (it > 13) hour else 2 * hour, blocks = 1) }
        val week = WeekComparison.of(days, today)
        assertEquals(7 * hour, week.usedMillis)
        assertEquals(7, week.blocks)
        assertEquals(14 * hour, week.previousUsedMillis)
        assertEquals(-50, week.changePercent)
        assertNull(WeekComparison.of(days.filter { it.dayStartMillis > 13 * day }, today).changePercent)
    }
}
