/*
 * Lares – blocks distracting apps and websites; loosening needs a guardian code.
 * Copyright (C) 2026 Lares contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package de.lares_app.core.data

import de.lares_app.core.alerts.AlertChannelConfig
import de.lares_app.core.policy.PendingReset
import de.lares_app.core.policy.ResetSchedule
import de.lares_app.core.policy.TimedSession
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalTime

@Serializable
enum class BlockingMode { ACCESSIBILITY, USAGE_STATS }

@Serializable
enum class UnlockMethod { PASSWORD, TOTP }

/** Colors of the app: the Lares theme, or Material You (wallpaper colors, Android 12+). */
@Serializable
enum class AppTheme { LARES, WALLPAPER }

/** Tamper protections, each individually toggleable (disabling = loosening). */
@Serializable
enum class Protection { UNINSTALL, SETTINGS_GUARD, GUARDIAN_ALERTS }

@Serializable
data class AppSettings(
    val setupComplete: Boolean = false,
    /** null until chosen during onboarding. */
    val blockingMode: BlockingMode? = null,
    val websiteBlocking: Boolean = false,
    val protections: Set<Protection> = emptySet(),
    val resetMinuteOfDay: Int = 0,
    val pendingResetMinuteOfDay: Int? = null,
    val pendingResetEffectiveFromMillis: Long? = null,
    /** Guardian notification channels (secrets encrypted, see AlertChannelConfig). */
    val alertChannels: List<AlertChannelConfig> = emptyList(),
    /** Countdown overlay in the last 5 minutes of a limit. */
    val limitTimer: Boolean = true,
    /** Optional notifications before a limit ends (need the notification permission on Android 13+). */
    val warnFiveMinutes: Boolean = false,
    val warnOneMinute: Boolean = false,
    /** Asked on the first setup screen; purely cosmetic (no code needed). */
    val theme: AppTheme = AppTheme.LARES,
    /** Rules export includes the TOTP package (only when the method is TOTP and the package exists). */
    val exportIncludesTotp: Boolean = true,
    /** The main-screen hint "website blocking is off" was dismissed (shown again after it's switched on and off). */
    val websiteHintDismissed: Boolean = false,
    /** The first setup is complete, but its last page ("All set") is still to be shown / closed. */
    val finishInfoPending: Boolean = false,
    /** Usage stats are recorded and shown (main screen, stats page, widgets). Off deletes the history. */
    val statsEnabled: Boolean = true,
    /**
     * "Private" rules / groups ([de.lares_app.core.policy.PolicyEngine.ownerKey]): recorded in full,
     * but never shown by name (stats page, "Time left" widget); the totals include them.
     */
    val statsExcludedOwners: Set<String> = emptySet(),
    /** The version (code) opened last – "What's new" shows the versions after it (null: before 1.3). */
    val lastSeenVersionCode: Int? = null,
    /** The guardian gets a weekly summary of the stats through the notification channels. */
    val weeklySummary: Boolean = false,
    /** When the last weekly summary was sent (or the summary was switched on / rescheduled), wall clock. */
    val lastWeeklySummaryMillis: Long? = null,
    /** Weekday of the weekly summary (ISO 1 = Monday … 7 = Sunday). */
    val weeklySummaryDay: Int = 7,
    /** Time of the weekly summary, minutes after midnight (local time). */
    val weeklySummaryMinute: Int = 18 * 60,
    /**
     * Up to 1.1 only loosening rule changes needed the code; since 1.2 every rule change does by
     * default. True = the old behavior (tightening free). Changing it needs the code.
     */
    val onlyLooseningNeedsCode: Boolean = false,
) {
    /** Website blocking needs the Accessibility service, so it works only in Accessibility mode. */
    val websiteBlockingAvailable: Boolean
        get() = blockingMode != BlockingMode.USAGE_STATS

    /** Switched on and available (in Usage access mode the switch is kept, but has no effect). */
    val websiteBlockingActive: Boolean
        get() = websiteBlocking && websiteBlockingAvailable

    val resetSchedule: ResetSchedule
        get() = ResetSchedule(
            resetTime = LocalTime.ofSecondOfDay(resetMinuteOfDay * 60L),
            pending = if (pendingResetMinuteOfDay != null && pendingResetEffectiveFromMillis != null) {
                PendingReset(
                    LocalTime.ofSecondOfDay(pendingResetMinuteOfDay * 60L),
                    Instant.ofEpochMilli(pendingResetEffectiveFromMillis),
                )
            } else {
                null
            },
        )

    fun withResetSchedule(schedule: ResetSchedule): AppSettings = copy(
        resetMinuteOfDay = schedule.resetTime.toSecondOfDay() / 60,
        pendingResetMinuteOfDay = schedule.pending?.resetTime?.let { it.toSecondOfDay() / 60 },
        pendingResetEffectiveFromMillis = schedule.pending?.effectiveFrom?.toEpochMilli(),
    )
}

/** Credentials and unlock state. Secrets are only stored as hashes or Keystore-encrypted. */
@Serializable
data class UnlockState(
    val method: UnlockMethod? = null,
    val passwordHash: String? = null,
    /** TOTP secret, encrypted with a Keystore key (see [SecretCipher]). */
    val totpSecretEncrypted: String? = null,
    val totpLastCounter: Long = Long.MIN_VALUE,
    /** Highest TOTP time step seen at any unlock attempt (no replay after setting the clock back). */
    val totpMaxSeenCounter: Long = Long.MIN_VALUE,
    /**
     * The TOTP secret encrypted with the recovery code ([de.lares_app.core.unlock.TotpTransfer]),
     * for moving it to another phone via the rules export. Null for passwords and for TOTP set up
     * before this existed (change the code once to create it).
     */
    val totpTransfer: String? = null,
    val recoveryHash: String? = null,
    /** Set after the recovery code was used: the guardian must set up a new code. */
    val reSetupRequired: Boolean = false,
    val failedAttempts: Int = 0,
    val lockout: TimedSession? = null,
    val pause: TimedSession? = null,
    val unlockedSession: TimedSession? = null,
) {
    val isSetUp: Boolean get() = method != null
}

/** The usage period currently counted (advanced monotonically, see ResetSchedule.advance). */
@Serializable
data class TrackedPeriod(
    val startMillis: Long,
    val endMillis: Long,
    /**
     * Clock anchor for the clock-forward check: elapsedRealtime and boot at the moment
     * [anchorWallMillis] was read. Kept across periods within one boot (names from 1.0, when this
     * was taken anew for every period – which delayed the next reset if a period was first noticed
     * late, e.g. phone unused around midnight).
     */
    val startElapsedMillis: Long? = null,
    val startBootId: Int? = null,
    /** Wall-clock time at the anchor (null in data from 1.0 – then a new anchor is taken). */
    val anchorWallMillis: Long? = null,
) {
    /** Whether the anchor is usable in this boot. */
    fun hasAnchor(bootId: Int): Boolean = anchorWallMillis != null && startElapsedMillis != null && startBootId == bootId

    /** The current time as the monotonic clock sees it since the anchor, or null if unknown. */
    fun trustedNowMillis(nowElapsedMillis: Long, bootId: Int): Long? =
        if (hasAnchor(bootId)) anchorWallMillis!! + (nowElapsedMillis - startElapsedMillis!!) else null
}

@Serializable
data class AppState(
    val settings: AppSettings = AppSettings(),
    val unlock: UnlockState = UnlockState(),
    val trackedPeriod: TrackedPeriod? = null,
)

/** Persistent, atomically updated app state (DataStore in production, in-memory in tests). */
interface StateStore {
    val state: Flow<AppState>

    suspend fun current(): AppState

    /** Applies [transform] atomically and returns the new state. */
    suspend fun update(transform: (AppState) -> AppState): AppState
}

/** Encrypts small secrets with a key that never leaves the device (Android Keystore). */
interface SecretCipher {
    fun encrypt(plain: ByteArray): String

    fun decrypt(encoded: String): ByteArray
}

/** Thrown when a loosening change is attempted while the app isn't unlocked. */
class CodeRequiredException : IllegalStateException("This change loosens restrictions and needs the guardian code")
