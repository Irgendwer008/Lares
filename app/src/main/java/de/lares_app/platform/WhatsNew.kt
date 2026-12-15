/*
 * Lares – blocks distracting apps and websites; loosening needs a guardian code.
 * Copyright (C) 2026 Lares contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package de.lares_app.platform

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.pm.PackageInfoCompat
import de.lares_app.core.data.StateStore

/** The highlights of one version (the store "What's new" text without its link line). */
data class WhatsNewEntry(val versionCode: Int, val versionName: String, val lines: List<String>)

/**
 * "What's new" after an update: the store texts (`fastlane/…/changelogs/<versionCode>.txt`, copied
 * into the assets by the build) of every version since the one last opened, newest first. Not after
 * a fresh install – the setup marks the version as seen.
 */
class WhatsNew(private val context: Context, private val store: StateStore) {
    val currentCode: Int by lazy {
        runCatching { PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0)).toInt() }.getOrDefault(0)
    }

    /** What to show now (empty: nothing new, or still in the first setup). */
    suspend fun pending(): List<WhatsNewEntry> {
        val settings = store.current().settings
        // Updated from a version that didn't remember this yet (1.2 and older): everything since 1.2.
        val last = settings.lastSeenVersionCode ?: if (settings.setupComplete) BEFORE_TRACKING else return emptyList()
        if (last >= currentCode) return emptyList()
        val entries = versions().filter { it in (last + 1)..currentCode }.sortedDescending().mapNotNull(::entry)
        if (entries.isEmpty()) markSeen() // nothing written for this version: don't ask again
        return entries
    }

    /** The newest release notes up to this version (Settings → "What's new"). */
    fun latest(): WhatsNewEntry? = versions().filter { it <= currentCode }.maxOrNull()?.let(::entry)

    suspend fun markSeen() {
        store.update { it.copy(settings = it.settings.copy(lastSeenVersionCode = currentCode)) }
    }

    private fun localeDir(): String {
        val dirs = context.assets.list(ROOT).orEmpty().toSet()
        // The app's own language (Settings → Language) if chosen, otherwise the system's.
        val language = AppCompatDelegate.getApplicationLocales()[0]?.language ?: context.resources.configuration.locales[0].language
        return dirs.firstOrNull { it.substringBefore('-') == language } ?: FALLBACK
    }

    private fun versions(): List<Int> = context.assets.list("$ROOT/${localeDir()}").orEmpty().mapNotNull { it.removeSuffix(".txt").toIntOrNull() }

    private fun entry(code: Int): WhatsNewEntry? {
        val text = runCatching { context.assets.open("$ROOT/${localeDir()}/$code.txt").bufferedReader().use { it.readText() } }.getOrNull() ?: return null
        // The link line ("All changes: https://…") becomes the dialog's own button.
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() && "http" !in it }
        if (lines.isEmpty()) return null
        return WhatsNewEntry(code, "${code / 10_000}.${(code / 100) % 100}.${code % 100}", lines)
    }

    private companion object {
        const val ROOT = "whatsnew"
        const val FALLBACK = "en-US"

        /** 1.2.0, the last version without `AppSettings.lastSeenVersionCode`. */
        const val BEFORE_TRACKING = 10200
    }
}
