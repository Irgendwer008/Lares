/*
 * Lares – blocks distracting apps and websites; loosening needs a guardian code.
 * Copyright (C) 2026 Lares contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package de.lares_app.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.get
import androidx.core.graphics.scale
import de.lares_app.core.policy.Rule
import de.lares_app.core.policy.RuleGroup
import de.lares_app.core.policy.PolicyEngine
import de.lares_app.core.policy.RuleTemplates
import de.lares_app.core.policy.RuleType
import de.lares_app.core.stats.OwnerDay
import de.lares_app.core.stats.OwnerKind
import de.lares_app.platform.AppCatalog
import java.time.LocalDate

/** One part of a bar: a rule / group ([key] = owner), "other" ([OTHER]) or private ones ([PRIVATE]). */
data class ChartSegment(val key: String, val millis: Long) {
    companion object {
        const val OTHER = "other"
        const val PRIVATE = "private"
    }
}

/** How a rule / group looks in the split bars: its color, the app icon (apps) or its first letter. */
data class OwnerLook(val name: String, val color: Int, val icon: Bitmap?, val letter: String)

/** At most this many rules / groups get their own part of a bar; the rest is "other". */
private const val MAX_SEGMENTS = 4

/** A bar's parts, and the share of its time they cover (less than 1 when disabled rules / groups are left out). */
data class BarSplit(val segments: List<ChartSegment>, val shownFraction: Float = 1f)

/**
 * Rules / groups that are switched off now – left out of the diagrams (their bar part is dropped
 * and the bar shrinks by it). A rule inside a group counts under the group.
 */
internal fun disabledOwners(rules: List<Rule>, groups: List<RuleGroup>): Set<String> = buildSet {
    groups.filter { !it.enabled }.forEach { add(PolicyEngine.ownerKey(0, it.id)) }
    rules.filter { !it.enabled && it.groupId == null }.forEach { add(PolicyEngine.ownerKey(it.id, null)) }
}

/**
 * Splits each day's time into its rules / groups (most first). Private rules / groups become one
 * neutral part without name or icon; [hidden] ones (switched off) are left out. The parts are
 * scaled to the day's time.
 */
internal fun segmentsByDate(
    rows: List<OwnerDay>,
    private: Set<String>,
    hidden: Set<String> = emptySet(),
    dateOf: (Long) -> LocalDate,
): Map<LocalDate, BarSplit> =
    rows.groupBy { dateOf(it.dayStartMillis) }.mapValues { (_, day) -> segments(day.map { it.owner to it.usedMillis }, private, hidden) }

/** The same for several days together (a weekly bar). */
internal fun segments(ownerTimes: List<Pair<String, Long>>, private: Set<String>, hidden: Set<String> = emptySet()): BarSplit {
    val all = ownerTimes.sumOf { it.second }
    val shownTimes = ownerTimes.filter { it.first !in hidden }
    val byOwner = shownTimes.groupBy({ if (it.first in private) ChartSegment.PRIVATE else it.first }, { it.second })
        .mapValues { it.value.sum() }.filterValues { it > 0 }
    val named = byOwner.filterKeys { it != ChartSegment.PRIVATE }.entries.sortedByDescending { it.value }
    val top = named.take(MAX_SEGMENTS).map { ChartSegment(it.key, it.value) }
    val rest = named.drop(MAX_SEGMENTS).sumOf { it.value }
    val parts = top + listOfNotNull(
        rest.takeIf { it > 0 }?.let { ChartSegment(ChartSegment.OTHER, it) },
        byOwner[ChartSegment.PRIVATE]?.let { ChartSegment(ChartSegment.PRIVATE, it) },
    )
    return BarSplit(parts, if (all > 0) shownTimes.sumOf { it.second }.toFloat() / all else 1f)
}

/**
 * Colors and icons of the rules / groups in [rows] (private ones are left out): a template's brand
 * color, otherwise the app icon's average color, otherwise a color from the name (like the letter
 * icons).
 */
internal suspend fun ownerLooks(rows: List<OwnerDay>, private: Set<String>, catalog: AppCatalog, iconPx: Int): Map<String, OwnerLook> {
    val newest = rows.filter { it.owner !in private }.groupBy { it.owner }.mapValues { (_, r) -> r.maxBy { it.dayStartMillis } }
    return newest.mapValues { (_, row) ->
        val app = if (row.kind == OwnerKind.APP) catalog.describeOrFallback(row.label) else null
        val name = app?.label ?: row.label
        val icon = app?.icon?.asAndroidBitmap()?.let { runCatching { it.scale(iconPx, iconPx) }.getOrNull() }
        val brand = when (row.kind) {
            OwnerKind.APP -> RuleTemplates.colorFor(RuleType.APP, row.label)
            OwnerKind.WEBSITE -> RuleTemplates.colorFor(RuleType.WEBSITE, row.label)
            OwnerKind.GROUP -> null
        }
        val color = brand?.toInt()
            ?: icon?.let { averageColor(it) }
            ?: LetterPalette[(name.lowercase().hashCode() and Int.MAX_VALUE) % LetterPalette.size].toArgb()
        OwnerLook(name, color, icon, name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?")
    }
}

/** Average color of an icon (opaque), by scaling it down to one pixel. */
private fun averageColor(bitmap: Bitmap): Int? = runCatching {
    val pixel = bitmap.scale(1, 1)[0, 0]
    pixel or (0xFF shl 24)
}.getOrNull()
