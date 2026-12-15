/*
 * Lares – blocks distracting apps and websites; loosening needs a guardian code.
 * Copyright (C) 2026 Lares contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package de.lares_app.core.data

import de.lares_app.core.policy.ChangeKind
import de.lares_app.core.policy.ChangePolicy
import de.lares_app.core.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** Settings changes with the tighten/loosen policy applied. */
class SettingsRepository(
    private val store: StateStore,
    private val gate: UnlockGate,
    private val clock: Clock,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    val settings: Flow<AppSettings> = store.state.map { it.settings }

    /** Choosing the mode the first time is free; switching it later is loosening. */
    suspend fun setBlockingMode(mode: BlockingMode) {
        val old = store.current().settings.blockingMode
        if (old == mode) return
        gate.check(if (old == null) ChangeKind.NONE else ChangeKind.LOOSENING)
        store.update { it.copy(settings = it.settings.copy(blockingMode = mode)) }
    }

    suspend fun setWebsiteBlocking(enabled: Boolean) {
        if (enabled && !store.current().settings.websiteBlockingAvailable) return // Usage access mode
        val old = store.current().settings.websiteBlocking
        gate.check(ChangePolicy.classifyToggle(old, enabled))
        // Switched on: the "website blocking is off" hint may show again if it's switched off later.
        store.update { it.copy(settings = it.settings.copy(websiteBlocking = enabled, websiteHintDismissed = it.settings.websiteHintDismissed && !enabled)) }
    }

    /** Whether the rules export includes the encrypted authenticator code (not loosening either way). */
    /** Either direction needs the code (it decides what the code protects). */
    suspend fun setOnlyLooseningNeedsCode(enabled: Boolean) {
        if (store.current().settings.onlyLooseningNeedsCode == enabled) return
        gate.check(ChangeKind.LOOSENING)
        store.update { it.copy(settings = it.settings.copy(onlyLooseningNeedsCode = enabled)) }
    }

    /**
     * Usage stats on / off. Off deletes the history (the caller clears it), so it always needs the
     * code; on is like a rule change (needs the code unless "only loosening needs the code").
     */
    suspend fun setStatsEnabled(enabled: Boolean) {
        val current = store.current().settings
        if (current.statsEnabled == enabled) return
        if (enabled) gate.checkRuleChange(ChangeKind.TIGHTENING) else gate.check(ChangeKind.LOOSENING)
        // Without stats there's nothing to summarize: the weekly summary goes off with them.
        store.update { it.copy(settings = it.settings.copy(statsEnabled = enabled, weeklySummary = it.settings.weeklySummary && enabled)) }
    }

    /**
     * "Private" rules / groups: still recorded in full, but never shown by name (stats page,
     * "Time left" widget). Always needs the code – the list is the guardian's to keep.
     */
    suspend fun setStatsExcludedOwners(owners: Set<String>) {
        val current = store.current().settings.statsExcludedOwners
        if (current == owners) return
        gate.check(ChangeKind.LOOSENING)
        store.update { it.copy(settings = it.settings.copy(statsExcludedOwners = owners)) }
    }

    /** Marks one rule / group as private or not (from its dialog). */
    suspend fun setStatsPrivate(owner: String, private: Boolean) {
        val current = store.current().settings.statsExcludedOwners
        setStatsExcludedOwners(if (private) current + owner else current - owner)
    }

    /** Weekly summary for the guardian: on is free, off needs the code (the guardian loses information). */
    suspend fun setWeeklySummary(enabled: Boolean, nowMillis: Long) {
        val current = store.current().settings
        if (current.weeklySummary == enabled) return
        gate.check(if (enabled) ChangeKind.TIGHTENING else ChangeKind.LOOSENING)
        store.update {
            it.copy(
                settings = it.settings.copy(
                    weeklySummary = enabled,
                    // The first summary comes a week after switching it on.
                    lastWeeklySummaryMillis = if (enabled) nowMillis else it.settings.lastWeeklySummaryMillis,
                ),
            )
        }
    }

    /**
     * Day and time of the weekly summary. Needs the code (it could postpone the next summary by
     * almost a week); the next one comes at the new time, not right away.
     */
    suspend fun setWeeklySummaryTime(day: Int, minute: Int, nowMillis: Long) {
        require(day in 1..7 && minute in 0 until 24 * 60)
        val current = store.current().settings
        if (current.weeklySummaryDay == day && current.weeklySummaryMinute == minute) return
        gate.check(ChangeKind.LOOSENING)
        store.update {
            it.copy(settings = it.settings.copy(weeklySummaryDay = day, weeklySummaryMinute = minute, lastWeeklySummaryMillis = nowMillis))
        }
    }

    /** A weekly summary was sent. */
    suspend fun weeklySummarySent(atMillis: Long) {
        store.update { it.copy(settings = it.settings.copy(lastWeeklySummaryMillis = atMillis)) }
    }

    suspend fun setExportIncludesTotp(enabled: Boolean) {
        store.update { it.copy(settings = it.settings.copy(exportIncludesTotp = enabled)) }
    }

    /** Hides the main-screen hint "website blocking is off" (cosmetic – no code). */
    /** The last setup page ("All set") – purely informational, no code needed. */
    suspend fun setFinishInfoPending(pending: Boolean) {
        store.update { it.copy(settings = it.settings.copy(finishInfoPending = pending)) }
    }

    suspend fun dismissWebsiteHint() {
        store.update { it.copy(settings = it.settings.copy(websiteHintDismissed = true)) }
    }

    suspend fun setProtection(protection: Protection, enabled: Boolean) {
        val current = store.current().settings.protections
        gate.check(ChangePolicy.classifyToggle(protection in current, enabled))
        store.update {
            val set = it.settings.protections
            it.copy(settings = it.settings.copy(protections = if (enabled) set + protection else set - protection))
        }
    }

    /** Countdown overlay and warnings only inform – switching them is never loosening. */
    suspend fun setLimitTimer(enabled: Boolean) {
        store.update { it.copy(settings = it.settings.copy(limitTimer = enabled)) }
    }

    /** Purely cosmetic – never loosening. */
    suspend fun setTheme(theme: AppTheme) {
        store.update { it.copy(settings = it.settings.copy(theme = theme)) }
    }

    suspend fun setWarnings(fiveMinutes: Boolean, oneMinute: Boolean) {
        store.update { it.copy(settings = it.settings.copy(warnFiveMinutes = fiveMinutes, warnOneMinute = oneMinute)) }
    }

    /** Needs the code (either direction can grant a fresh quota); takes effect after the next reset. */
    suspend fun setResetTime(time: LocalTime) {
        val settings = store.current().settings
        val now = Instant.ofEpochMilli(clock.wallMillis())
        val schedule = settings.resetSchedule.settle(now, zone())
        // Back to the time that is still in effect = cancelling a pending change: nothing is
        // loosened (the pending change never applied), so no code is needed.
        val pending = schedule.pending
        val cancelsPending = pending != null && now < pending.effectiveFrom && time.withSecond(0).withNano(0) == schedule.resetTime
        if (!cancelsPending) gate.check(ChangePolicy.classifyResetTime(schedule.pending?.resetTime ?: schedule.resetTime, time))
        val updated = schedule.requestChange(time.withSecond(0).withNano(0), now, zone())
        store.update { it.copy(settings = it.settings.withResetSchedule(updated)) }
    }
}
