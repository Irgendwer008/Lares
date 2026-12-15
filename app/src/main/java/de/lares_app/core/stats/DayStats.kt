/*
 * Lares – blocks distracting apps and websites; loosening needs a guardian code.
 * Copyright (C) 2026 Lares contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package de.lares_app.core.stats

import de.lares_app.core.policy.Decision
import de.lares_app.core.policy.PolicyEngine
import de.lares_app.core.policy.Rule
import de.lares_app.core.policy.RuleGroup
import de.lares_app.core.policy.Schedule
import de.lares_app.core.policy.WindowMode
import java.time.DayOfWeek

/**
 * Usage statistics of one stats day (= one usage period, so a day starts at the reset time). Only
 * time counted toward limits and timers is recorded – the same time the usage bars show.
 *
 * @property usedMillis time in which anything was counted (each second once, even if a rule and its
 *   group both counted it).
 * @property blocks how often a block screen was shown.
 * @property owners time per rule / group ([PolicyEngine.ownerKey]: "r12" / "g3").
 */
data class DayStats(
    val dayStartMillis: Long,
    val usedMillis: Long = 0,
    val blocks: Int = 0,
    val owners: Map<String, Long> = emptyMap(),
) {
    /**
     * Adds [millis] for everything [decision] counts (also "private" rules / groups – they're only
     * hidden when shown). @return the new stats, or null if nothing was counted.
     */
    fun plus(decision: Decision.Allow, millis: Long): DayStats? {
        if (millis <= 0) return null
        val counted = ownersOf(decision)
        if (counted.isEmpty()) return null
        return copy(
            usedMillis = usedMillis + millis,
            owners = owners.toMutableMap().apply { counted.forEach { merge(it, millis, Long::plus) } },
        )
    }

    fun plusBlock(): DayStats = copy(blocks = blocks + 1)

    companion object {
        /** The rules / groups whose time [decision] counts (window budgets belong to their owner). */
        fun ownersOf(decision: Decision.Allow): Set<String> = buildSet {
            decision.countedRuleIds.forEach { add(PolicyEngine.ownerKey(it, null)) }
            decision.countedGroupIds.forEach { add(PolicyEngine.ownerKey(0, it)) }
            decision.countedWindowKeys.forEach { add(it.substringBefore('|')) }
        }
    }
}

/** One stats day as shown (from the database); [allowedMillis] 0 = no limits / timers that day (or not known). */
data class StatsDay(val dayStartMillis: Long, val usedMillis: Long, val blocks: Int, val allowedMillis: Long = 0)

/**
 * The allowed time of a day: for every active rule outside a group and every active group, its
 * daily limit, or – with a schedule – the "outside" timer plus the timers of that weekday's
 * windows (a shared timer once). Always blocked, free windows and full blocks allow nothing.
 */
object Allowance {
    fun of(rules: List<Rule>, groups: List<RuleGroup>, schedules: Map<Long, Schedule>, day: DayOfWeek): Long {
        val groupIds = groups.map { it.id }.toSet()
        val owners = groups.filter { it.enabled }.map { it.limitMinutesPerDay to it.scheduleId } +
            rules.filter { it.enabled && (it.groupId == null || it.groupId !in groupIds) }.map { it.limitMinutesPerDay to it.scheduleId }
        return owners.sumOf { (limit, scheduleId) ->
            if (scheduleId != null) schedules[scheduleId]?.let { minutesOn(it, day) * 60_000L } ?: 0L else (limit ?: 0) * 60_000L
        }
    }

    private fun minutesOn(s: Schedule, day: DayOfWeek): Long {
        val outside = if (s.outside == WindowMode.TIMER) s.outsideMinutes.toLong() else 0L
        val timers = s.windows.filter { it.dayOfWeek == day && it.mode == WindowMode.TIMER }
        val single = timers.filter { it.shareGroup == null }.sumOf { it.minutes.toLong() }
        val shared = timers.filter { it.shareGroup != null }.groupBy { it.shareGroup }.values.sumOf { g -> s.budgetMinutes(g.first()).toLong() }
        return outside + single + shared
    }
}

/** Time of one rule / group on one stats day (for the split bars). */
data class OwnerDay(val dayStartMillis: Long, val owner: String, val kind: OwnerKind, val label: String, val usedMillis: Long)

/** Time of one rule / group over a range of days, with the name it had when last recorded. */
data class OwnerUsage(val owner: String, val kind: OwnerKind, val label: String, val usedMillis: Long)

/** What [OwnerUsage.label] is: an app's package name, a website, or a group's name. */
enum class OwnerKind { APP, WEBSITE, GROUP }

/** A week compared with the week before (weekly summary, stats card). */
data class WeekComparison(val usedMillis: Long, val blocks: Int, val previousUsedMillis: Long) {
    /** Change in percent (rounded), or null if the week before had no time. */
    val changePercent: Int?
        get() = if (previousUsedMillis <= 0) null else Math.round((usedMillis - previousUsedMillis) * 100.0 / previousUsedMillis).toInt()

    companion object {
        /** The last 7 of [days] (sorted by start, newest last) against the 7 before. */
        fun of(days: List<StatsDay>, todayStartMillis: Long, dayMillis: Long = 24 * 3_600_000L): WeekComparison {
            val weekStart = todayStartMillis - 6 * dayMillis - dayMillis / 2 // tolerant of 23 / 25 h days
            val previousStart = weekStart - 7 * dayMillis
            val week = days.filter { it.dayStartMillis >= weekStart }
            val previous = days.filter { it.dayStartMillis in previousStart until weekStart }
            return WeekComparison(week.sumOf { it.usedMillis }, week.sumOf { it.blocks }, previous.sumOf { it.usedMillis })
        }
    }
}
