/*
 * Lares – blocks distracting apps and websites; loosening needs a guardian code.
 * Copyright (C) 2026 Lares contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package de.lares_app

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import dagger.hilt.android.AndroidEntryPoint
import de.lares_app.blocking.BlockingController
import de.lares_app.blocking.UsageMonitorStarter
import de.lares_app.platform.ProtectionMonitor
import de.lares_app.ui.LaresRoot
import de.lares_app.core.data.StateStore
import de.lares_app.ui.theme.LaresTheme
import de.lares_app.ui.theme.initialTheme
import de.lares_app.widget.WidgetRefresher
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow

/** AppCompatActivity (not ComponentActivity) so per-app language works back to API 26. */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    @Inject lateinit var usageMonitor: UsageMonitorStarter

    @Inject lateinit var protection: ProtectionMonitor

    @Inject lateinit var blocking: BlockingController

    @Inject lateinit var store: StateStore

    @Inject lateinit var widgets: WidgetRefresher

    /** A screen to open right away (from a widget), e.g. [OPEN_STATS]. */
    private val openRequest = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) openRequest.value = intent?.getStringExtra(EXTRA_OPEN)
        // No password manager / autofill anywhere in Lares: the guardian's code must never be
        // offered for saving on the phone owner's device. Dialogs have their own window and
        // call DisableAutofill() themselves.
        window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        val theme = initialTheme(this, store)
        setContent {
            LaresTheme(store, theme) {
                LaresRoot(openRequest = openRequest, onOpened = { openRequest.value = null })
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Usage access mode: a background start may have been refused – starting works while visible.
        usageMonitor.ensureRunning()
        protection.checkPermissions()
        // Back in Lares: a setup issue being fixed no longer opens the settings guard.
        blocking.endSettingsGrace()
    }

    /** Already running (singleTask): a widget tap arrives here. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_OPEN)?.let { openRequest.value = it }
    }

    override fun onStop() {
        super.onStop()
        // Rules, schedules or stats may have changed: the widgets show it right away.
        widgets.refresh()
    }

    companion object {
        const val EXTRA_OPEN = "open"
        const val OPEN_STATS = "stats"
    }
}
