/*
 * Lares – blocks distracting apps and websites; loosening needs a guardian code.
 * Copyright (C) 2026 Lares contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package de.lares_app.platform

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.android.EntryPointAccessors
import java.util.concurrent.TimeUnit

/**
 * Checks the permissions every 15 minutes, also while no blocking service runs (e.g. the
 * Accessibility service was turned off and nothing else of Lares is active), and sends the
 * guardian's weekly summary when it's due.
 */
class ProtectionCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val entry = EntryPointAccessors.fromApplication(applicationContext, WorkerEntryPoint::class.java)
        entry.protectionMonitor().checkPermissionsNow()
        // The guardian's weekly summary rides along (sent when due; a failure is retried next time).
        runCatching { entry.weeklySummary().sendIfDue() }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<ProtectionCheckWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("protection_check", ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
