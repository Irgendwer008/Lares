/*
 * Lares – blocks distracting apps and websites; loosening needs a guardian code.
 * Copyright (C) 2026 Lares contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package de.lares_app.platform

import de.lares_app.core.data.AppSettings
import de.lares_app.core.data.AppState
import de.lares_app.core.policy.Decision
import de.lares_app.platform.db.GroupDao
import de.lares_app.platform.db.GroupUsageEntity
import de.lares_app.platform.db.RuleDao
import de.lares_app.platform.db.RuleEntity
import de.lares_app.platform.db.RuleGroupEntity
import de.lares_app.platform.db.ScheduleDao
import de.lares_app.platform.db.ScheduleEntity
import de.lares_app.platform.db.StatsDao
import de.lares_app.platform.db.StatsDayEntity
import de.lares_app.platform.db.StatsOwnerEntity
import de.lares_app.platform.db.UsageDao
import de.lares_app.platform.db.UsageEntity
import de.lares_app.platform.db.WindowUsageEntity
import de.lares_app.testing.FakeClock
import de.lares_app.testing.FakeScheduleStore
import de.lares_app.testing.FakeStateStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId

/** The stats path end to end: counting → flush → what the card / widgets read. */
class UsageRepositoryStatsTest {
    private val rules = listOf(RuleEntity(1, "APP", "com.instagram.android", 30, true, 0))

    private val usageDao = object : UsageDao {
        override suspend fun period(periodStart: Long) = emptyList<UsageEntity>()
        override suspend fun upsert(usage: UsageEntity) {}
        override suspend fun deleteOlderThan(beforeMillis: Long) {}
    }
    private val groupDao = object : GroupDao {
        override fun observeAll() = MutableStateFlow(emptyList<RuleGroupEntity>())
        override suspend fun all() = emptyList<RuleGroupEntity>()
        override suspend fun get(id: Long): RuleGroupEntity? = null
        override suspend fun insert(group: RuleGroupEntity): Long = 0
        override suspend fun update(group: RuleGroupEntity) {}
        override suspend fun deleteMembers(id: Long) {}
        override suspend fun delete(id: Long) {}
        override suspend fun usage(periodStart: Long) = emptyList<GroupUsageEntity>()
        override suspend fun upsertUsage(usage: GroupUsageEntity) {}
        override suspend fun deleteUsageOlderThan(beforeMillis: Long) {}
    }
    private val ruleDao = object : RuleDao {
        override fun observeAll() = MutableStateFlow(rules)
        override suspend fun all() = rules
        override suspend fun get(id: Long) = rules.firstOrNull { it.id == id }
        override suspend fun insert(rule: RuleEntity): Long = 0
        override suspend fun update(rule: RuleEntity) {}
        override suspend fun delete(id: Long) {}
    }
    private val scheduleDao = object : ScheduleDao {
        override fun observeAll() = MutableStateFlow(emptyList<ScheduleEntity>())
        override suspend fun all() = emptyList<ScheduleEntity>()
        override suspend fun get(id: Long): ScheduleEntity? = null
        override suspend fun insert(schedule: ScheduleEntity): Long = 0
        override suspend fun update(schedule: ScheduleEntity) {}
        override suspend fun delete(id: Long) {}
        override suspend fun windowUsage() = emptyList<WindowUsageEntity>()
        override suspend fun upsertWindowUsage(usage: WindowUsageEntity) {}
        override suspend fun deleteWindowUsageBefore(beforeEpochDay: Long) {}
    }
    private val days = MutableStateFlow<Map<Long, StatsDayEntity>>(emptyMap())
    private val owners = MutableStateFlow<Map<Pair<Long, String>, StatsOwnerEntity>>(emptyMap())
    private val statsDao = object : StatsDao {
        override fun observeDays(fromMillis: Long) = days.map { m -> m.values.filter { it.dayStartMillis >= fromMillis }.sortedBy { it.dayStartMillis } }
        override suspend fun days(fromMillis: Long) = observeDays(fromMillis).first()
        override suspend fun day(dayStartMillis: Long) = days.value[dayStartMillis]
        override suspend fun owners(dayStartMillis: Long) = owners.value.values.filter { it.dayStartMillis == dayStartMillis }
        override fun observeOwners(fromMillis: Long) = owners.map { m -> m.values.filter { it.dayStartMillis >= fromMillis } }
        override suspend fun ownersFrom(fromMillis: Long) = owners.value.values.filter { it.dayStartMillis >= fromMillis }
        override suspend fun upsertDay(day: StatsDayEntity) {
            days.value = days.value + (day.dayStartMillis to day)
        }
        override suspend fun upsertOwners(owners: List<StatsOwnerEntity>) {
            this@UsageRepositoryStatsTest.owners.value = this@UsageRepositoryStatsTest.owners.value + owners.associateBy { it.dayStartMillis to it.owner }
        }
        override suspend fun deleteDays() {
            days.value = emptyMap()
        }
        override suspend fun deleteOwners() {
            owners.value = emptyMap()
        }
    }

    @Test fun countedTimeReachesTheStats() = runTest {
        val clock = FakeClock()
        val store = FakeStateStore(AppState(settings = AppSettings(setupComplete = true)))
        val usage = UsageRepository(usageDao, groupDao, ruleDao, scheduleDao, statsDao, FakeScheduleStore(), store, clock) { ZoneId.of("Europe/Berlin") }
        repeat(90) {
            usage.add(Decision.Allow(countedRuleIds = setOf(1L), remainingMillis = 1), 1_000)
            clock.advance(1_000)
        }
        usage.flush()
        val recorded = StatsRepository(statsDao).days(0).first()
        assertEquals(90_000L, recorded.single().usedMillis)
        assertEquals(30 * 60_000L, recorded.single().allowedMillis) // the rule's 30-minute limit
        assertEquals(90_000L, StatsRepository(statsDao).owners(0).first().single().usedMillis)
    }

    @Test fun privateRulesAreStillRecorded() = runTest {
        val clock = FakeClock()
        val store = FakeStateStore(AppState(settings = AppSettings(setupComplete = true, statsExcludedOwners = setOf("r1"))))
        val usage = UsageRepository(usageDao, groupDao, ruleDao, scheduleDao, statsDao, FakeScheduleStore(), store, clock) { ZoneId.of("Europe/Berlin") }
        repeat(30) {
            usage.add(Decision.Allow(countedRuleIds = setOf(1L), remainingMillis = 1), 1_000)
            clock.advance(1_000)
        }
        usage.recordBlock()
        // Hidden only when shown: the history has all of it (unhiding shows everything again).
        assertEquals(30_000L, StatsRepository(statsDao).days(0).first().single().usedMillis)
        assertEquals(1, StatsRepository(statsDao).days(0).first().single().blocks)
        assertEquals("r1", StatsRepository(statsDao).owners(0).first().single().owner)
    }
}
