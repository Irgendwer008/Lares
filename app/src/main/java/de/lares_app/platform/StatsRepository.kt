/*
 * Lares – blocks distracting apps and websites; loosening needs a guardian code.
 * Copyright (C) 2026 Lares contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package de.lares_app.platform

import de.lares_app.core.stats.OwnerDay
import de.lares_app.core.stats.OwnerKind
import de.lares_app.core.stats.OwnerUsage
import de.lares_app.core.stats.StatsDay
import de.lares_app.platform.db.StatsDao
import de.lares_app.platform.db.StatsOwnerEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Reads the usage stats (recorded by [UsageRepository]); everything stays on the phone. */
class StatsRepository(private val dao: StatsDao) {

    /** Stats days starting at or after [fromMillis], oldest first (days without use are missing). */
    fun days(fromMillis: Long): Flow<List<StatsDay>> =
        dao.observeDays(fromMillis).map { list -> list.map { StatsDay(it.dayStartMillis, it.usedMillis, it.blocks, it.allowedMillis) } }

    suspend fun daysOnce(fromMillis: Long): List<StatsDay> = dao.days(fromMillis).map { StatsDay(it.dayStartMillis, it.usedMillis, it.blocks, it.allowedMillis) }

    /** Time per rule / group and day since [fromMillis] (for the bars split by rule / group). */
    fun ownerDays(fromMillis: Long): Flow<List<OwnerDay>> = dao.observeOwners(fromMillis).map { list -> list.map { it.toOwnerDay() } }

    suspend fun ownerDaysOnce(fromMillis: Long): List<OwnerDay> = dao.ownersFrom(fromMillis).map { it.toOwnerDay() }

    private fun StatsOwnerEntity.toOwnerDay() =
        OwnerDay(dayStartMillis, owner, runCatching { OwnerKind.valueOf(kind) }.getOrDefault(OwnerKind.APP), label, usedMillis)

    /** Time per rule / group since [fromMillis], most first (the newest name of each). */
    fun owners(fromMillis: Long): Flow<List<OwnerUsage>> = dao.observeOwners(fromMillis).map { list ->
        list.groupBy { it.owner }.map { (owner, rows) ->
            val newest = rows.maxBy { it.dayStartMillis }
            OwnerUsage(owner, runCatching { OwnerKind.valueOf(newest.kind) }.getOrDefault(OwnerKind.APP), newest.label, rows.sumOf { it.usedMillis })
        }.sortedByDescending { it.usedMillis }
    }
}
