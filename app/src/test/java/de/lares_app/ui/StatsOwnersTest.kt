/*
 * Lares – blocks distracting apps and websites; loosening needs a guardian code.
 * Copyright (C) 2026 Lares contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package de.lares_app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class StatsOwnersTest {
    private val min = 60_000L

    @Test
    fun `disabled owners are left out and the bar shrinks by their share`() {
        val split = segments(listOf("r1" to 30 * min, "g2" to 10 * min), private = emptySet(), hidden = setOf("g2"))
        assertEquals(listOf(ChartSegment("r1", 30 * min)), split.segments)
        assertEquals(0.75f, split.shownFraction, 0.001f)
    }

    @Test
    fun `private owners merge into one part, small ones into other`() {
        val times = listOf("r1" to 50L, "r2" to 40L, "r3" to 30L, "r4" to 20L, "r5" to 10L, "r6" to 5L, "r7" to 7L)
        val split = segments(times, private = setOf("r7"))
        assertEquals(listOf("r1", "r2", "r3", "r4", ChartSegment.OTHER, ChartSegment.PRIVATE), split.segments.map { it.key })
        assertEquals(15L, split.segments.first { it.key == ChartSegment.OTHER }.millis)
        assertEquals(1f, split.shownFraction, 0.001f)
    }
}
