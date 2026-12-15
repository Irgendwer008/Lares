/*
 * Lares – blocks distracting apps and websites; loosening needs a guardian code.
 * Copyright (C) 2026 Lares contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package de.lares_app.core.data

import de.lares_app.core.policy.RuleType
import de.lares_app.core.policy.TimedSession
import de.lares_app.testing.FakeClock
import de.lares_app.testing.FakeGroupStore
import de.lares_app.testing.FakeRuleStore
import de.lares_app.testing.FakeStateStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class RepositoriesTest {
    private val clock = FakeClock()
    private val zone = ZoneId.of("Europe/Berlin")
    private val store = FakeStateStore(AppState(unlock = UnlockState(method = UnlockMethod.PASSWORD, passwordHash = "x"), settings = AppSettings(setupComplete = true, onlyLooseningNeedsCode = true)))
    private val gate = UnlockGate(store, clock)
    private val ruleStore = FakeRuleStore()
    private val rules = RuleRepository(ruleStore, FakeGroupStore(ruleStore), gate)
    private val settings = SettingsRepository(store, gate, clock) { zone }

    private suspend fun unlockApp() {
        store.update { it.copy(unlock = it.unlock.copy(unlockedSession = TimedSession.start(60_000L, clock))) }
    }

    private suspend fun assertNeedsCode(block: suspend () -> Unit) {
        val e = runCatching { block() }.exceptionOrNull()
        assertTrue("expected CodeRequiredException, got $e", e is CodeRequiredException)
    }

    @Test fun addingRulesIsFreeAndNormalized() = runTest {
        val added = rules.add(RuleType.WEBSITE, "https://www.Reddit.com/") as AddRuleResult.Added
        assertEquals("reddit.com", ruleStore.get(added.id)!!.target)
        assertTrue(rules.add(RuleType.WEBSITE, "reddit.com") is AddRuleResult.Duplicate)
        assertEquals(AddRuleResult.InvalidTarget, rules.add(RuleType.WEBSITE, "not a url"))
        assertEquals(AddRuleResult.InvalidTarget, rules.add(RuleType.APP, "notapackage"))
        assertTrue(rules.add(RuleType.APP, " com.instagram.android ") is AddRuleResult.Added)
    }

    @Test fun looseningRulesNeedsUnlockedMode() = runTest {
        val id = (rules.add(RuleType.APP, "com.instagram.android", limitMinutesPerDay = 30) as AddRuleResult.Added).id

        rules.updateRule(id, 10, enabled = true) // tighter: fine
        rules.updateRule(id, null, enabled = true) // always-on: fine
        assertNeedsCode { rules.updateRule(id, 60, enabled = true) }
        assertNeedsCode { rules.setEnabled(id, false) }
        assertNeedsCode { rules.remove(id) }
        assertEquals(1, ruleStore.all().size)

        unlockApp()
        rules.updateRule(id, 60, enabled = true)
        rules.remove(id)
        assertTrue(ruleStore.all().isEmpty())

        clock.advance(60_000L) // edit session over
        rules.add(RuleType.APP, "com.instagram.android")
    }

    @Test fun byDefaultEveryRuleChangeNeedsTheCode() = runTest {
        unlockApp()
        val id = (rules.add(RuleType.APP, "com.instagram.android", limitMinutesPerDay = 30) as AddRuleResult.Added).id
        store.update { it.copy(unlock = it.unlock.copy(unlockedSession = null), settings = it.settings.copy(onlyLooseningNeedsCode = false)) }

        assertNeedsCode { rules.add(RuleType.APP, "com.zhiliaoapp.musically") }
        assertNeedsCode { rules.updateRule(id, 10, enabled = true) } // tighter, still needs it
        assertNeedsCode { rules.createGroupWith("Social", 20, listOf(RuleType.APP to "com.reddit.frontpage")) }
        assertNeedsCode { rules.importBackup(BackupFile(rules = listOf(BackupRule(RuleType.WEBSITE, "reddit.com")))) }
        assertEquals(1, ruleStore.all().size)
        rules.createGroup("Empty", null) // restricts nothing: free

        unlockApp()
        rules.updateRule(id, 10, enabled = true)
        assertTrue(rules.add(RuleType.APP, "com.zhiliaoapp.musically") is AddRuleResult.Added)
    }

    @Test fun switchingTheCodeModeNeedsTheCodeBothWays() = runTest {
        assertNeedsCode { settings.setOnlyLooseningNeedsCode(false) }
        unlockApp()
        settings.setOnlyLooseningNeedsCode(false)
        store.update { it.copy(unlock = it.unlock.copy(unlockedSession = null)) }
        assertNeedsCode { settings.setOnlyLooseningNeedsCode(true) }
        assertTrue(!store.current().settings.onlyLooseningNeedsCode)
    }

    @Test fun statsOnFollowsTheRuleSettingOffAlwaysNeedsTheCode() = runTest {
        // Fixture: "only loosening needs the code" is on.
        assertNeedsCode { settings.setStatsEnabled(false) } // deletes the history
        unlockApp()
        settings.setStatsEnabled(false)
        store.update { it.copy(unlock = it.unlock.copy(unlockedSession = null)) }
        settings.setStatsEnabled(true) // free with "only loosening"
        store.update { it.copy(settings = it.settings.copy(onlyLooseningNeedsCode = false, statsEnabled = false)) }
        assertNeedsCode { settings.setStatsEnabled(true) } // every change needs the code
    }

    @Test fun privateAppsListAlwaysNeedsTheCode() = runTest {
        assertNeedsCode { settings.setStatsExcludedOwners(setOf("r1")) } // even adding
        unlockApp()
        settings.setStatsPrivate("r1", private = true)
        settings.setStatsPrivate("g2", private = true)
        settings.setStatsPrivate("r1", private = false)
        assertEquals(setOf("g2"), store.current().settings.statsExcludedOwners)
    }

    @Test fun weeklySummaryOnIsFreeOffNeedsTheCodeAndGoesWithTheStats() = runTest {
        settings.setWeeklySummary(true, nowMillis = 1_000)
        assertEquals(1_000L, store.current().settings.lastWeeklySummaryMillis)
        assertNeedsCode { settings.setWeeklySummary(false, nowMillis = 2_000) }
        unlockApp()
        settings.setStatsEnabled(false)
        assertTrue(!store.current().settings.weeklySummary)
    }

    @Test fun nothingIsProtectedBeforeSetup() = runTest {
        val fresh = FakeStateStore()
        val freshStore = FakeRuleStore()
        val freshRules = RuleRepository(freshStore, FakeGroupStore(freshStore), UnlockGate(fresh, clock))
        val id = (freshRules.add(RuleType.APP, "com.instagram.android") as AddRuleResult.Added).id
        freshRules.remove(id)
    }

    @Test fun nothingIsProtectedUntilTheFirstSetupIsComplete() = runTest {
        // Code already stored, but the first setup isn't finished (e.g. the app was closed on the
        // recovery-code page): the setup pages may still change the blocking mode.
        val midSetup = FakeStateStore(AppState(unlock = UnlockState(method = UnlockMethod.PASSWORD, passwordHash = "x")))
        val s = SettingsRepository(midSetup, UnlockGate(midSetup, clock), clock)
        s.setBlockingMode(BlockingMode.ACCESSIBILITY)
        s.setBlockingMode(BlockingMode.USAGE_STATS)
        assertEquals(BlockingMode.USAGE_STATS, midSetup.current().settings.blockingMode)
    }

    @Test fun settingsPolicy() = runTest {
        settings.setBlockingMode(BlockingMode.ACCESSIBILITY) // first choice: free
        assertNeedsCode { settings.setBlockingMode(BlockingMode.USAGE_STATS) }

        settings.setWebsiteBlocking(true)
        assertNeedsCode { settings.setWebsiteBlocking(false) }

        settings.setProtection(Protection.UNINSTALL, true)
        assertNeedsCode { settings.setProtection(Protection.UNINSTALL, false) }
        settings.setProtection(Protection.GUARDIAN_ALERTS, true)
        assertNeedsCode { settings.setProtection(Protection.GUARDIAN_ALERTS, false) }
        assertEquals(setOf(Protection.UNINSTALL, Protection.GUARDIAN_ALERTS), store.current().settings.protections)

        assertNeedsCode { settings.setResetTime(LocalTime.of(4, 0)) }

        unlockApp()
        settings.setBlockingMode(BlockingMode.USAGE_STATS)
        settings.setWebsiteBlocking(false)
        settings.setWebsiteBlocking(true) // ignored: website blocking needs Accessibility mode
        settings.setProtection(Protection.UNINSTALL, false)
        assertFalse(store.current().settings.websiteBlocking)
    }

    @Test fun resetTimeChangeIsPendingUntilNextReset() = runTest {
        clock.wall = LocalDateTime.parse("2026-11-11T21:00").atZone(zone).toInstant().toEpochMilli()
        unlockApp()
        settings.setResetTime(LocalTime.of(4, 0))
        val s = store.current().settings
        assertEquals(0, s.resetMinuteOfDay)
        assertEquals(4 * 60, s.pendingResetMinuteOfDay)
        assertEquals(LocalDateTime.parse("2026-11-12T00:00").atZone(zone).toInstant().toEpochMilli(), s.pendingResetEffectiveFromMillis)
        assertEquals(LocalTime.MIDNIGHT, s.resetSchedule.resetTime)
    }

    @Test fun cancellingAPendingResetChangeNeedsNoCode() = runTest {
        clock.wall = LocalDateTime.parse("2026-11-11T21:00").atZone(zone).toInstant().toEpochMilli()
        unlockApp()
        settings.setResetTime(LocalTime.of(4, 0))
        store.update { it.copy(unlock = it.unlock.copy(unlockedSession = null)) } // locked again
        assertNeedsCode { settings.setResetTime(LocalTime.of(5, 0)) } // another change: loosening
        settings.setResetTime(LocalTime.MIDNIGHT) // back to the time in effect: free
        assertEquals(null, store.current().settings.pendingResetMinuteOfDay)
    }

    @Test fun cancellingAfterTheChangeAppliedNeedsTheCode() = runTest {
        clock.wall = LocalDateTime.parse("2026-11-11T21:00").atZone(zone).toInstant().toEpochMilli()
        unlockApp()
        settings.setResetTime(LocalTime.of(4, 0)) // applies from midnight
        store.update { it.copy(unlock = it.unlock.copy(unlockedSession = null)) }
        clock.wall = LocalDateTime.parse("2026-11-12T01:00").atZone(zone).toInstant().toEpochMilli() // transition running
        assertNeedsCode { settings.setResetTime(LocalTime.MIDNIGHT) }
    }
}
