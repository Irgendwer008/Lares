/*
 * Lares – blocks distracting apps and websites; loosening needs a guardian code.
 * Copyright (C) 2026 Lares contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package de.lares_app.platform

import de.lares_app.core.alerts.AlertChannelRepository
import de.lares_app.core.alerts.AlertSender
import de.lares_app.core.data.Protection
import de.lares_app.core.data.SettingsRepository
import de.lares_app.core.data.StateStore
import de.lares_app.core.stats.WeekComparison
import de.lares_app.core.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The guardian's weekly summary: once a week (7 days after the last one, or after switching it
 * on) the week's usage time, its change against the week before and how often something was
 * blocked go to every notification channel – totals only, no app names. Triggered by
 * [ProtectionCheckWorker] every 15 minutes; a failed send is retried then.
 */
class WeeklySummary(
    private val store: StateStore,
    private val settings: SettingsRepository,
    private val stats: StatsRepository,
    private val usage: UsageRepository,
    private val channels: AlertChannelRepository,
    private val sender: AlertSender,
    private val messages: AlertMessages,
    private val clock: Clock,
) {
    private val mutex = Mutex()

    suspend fun sendIfDue() = mutex.withLock {
        val s = store.current().settings
        if (!s.weeklySummary || !s.statsEnabled || Protection.GUARDIAN_ALERTS !in s.protections || s.alertChannels.isEmpty()) return@withLock
        val now = clock.wallMillis()
        val last = s.lastWeeklySummaryMillis
        if (last == null) {
            settings.weeklySummarySent(now) // switched on by an older path: start counting now
            return@withLock
        }
        if (last > now + DAY_MILLIS) {
            // Recorded with the clock set ahead: start over now – otherwise no summary would be due
            // until that date.
            settings.weeklySummarySent(now)
            return@withLock
        }
        if (last >= lastDue(now, s.weeklySummaryDay, s.weeklySummaryMinute, zone())) return@withLock
        usage.refreshPeriod()
        usage.flush()
        val today = usage.usage.value?.periodStartMillis ?: return@withLock
        val week = WeekComparison.of(stats.daysOnce(today - 14 * DAY_MILLIS - DAY_MILLIS), today)
        // Sent to every channel; once at least one got it, the week counts as reported.
        val sent = withContext(NonCancellable) {
            s.alertChannels.count { channel ->
                val (title, text) = messages.weekly(channel.language, week)
                sender.send(channels.draftOf(channel), title, text).isSuccess
            }
        }
        if (sent > 0) settings.weeklySummarySent(now)
    }

    private fun zone(): ZoneId = ZoneId.systemDefault()

    companion object {
        private const val DAY_MILLIS = 24 * 3_600_000L

        /** The latest moment (≤ [nowMillis]) the summary was due: [day] (ISO) at [minute] local time. */
        internal fun lastDue(nowMillis: Long, day: Int, minute: Int, zone: ZoneId): Long {
            val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
            var due = now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.of(day)))
                .atTime(LocalTime.of(minute / 60, minute % 60)).atZone(zone)
            if (due.isAfter(now)) due = due.minusWeeks(1)
            return due.toInstant().toEpochMilli()
        }
    }
}
