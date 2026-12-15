/*
 * Lares – blocks distracting apps and websites; loosening needs a guardian code.
 * Copyright (C) 2026 Lares contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package de.lares_app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.lares_app.R
import de.lares_app.platform.WhatsNewEntry

/** The full changelog (GitHub Pages renders docs/changelog.md). */
const val CHANGELOG_URL = "https://irgendwer008.github.io/Lares/changelog.html"

/** "What's new": the highlights of one or more versions (newest first), "All changes", "Got it". */
@Composable
fun WhatsNewDialog(entries: List<WhatsNewEntry>, onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (entries.size == 1) {
                    stringResource(R.string.whats_new_title_version, entries.single().versionName)
                } else {
                    stringResource(R.string.whats_new_title)
                },
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (entry in entries) {
                    if (entries.size > 1) {
                        Text(stringResource(R.string.whats_new_version, entry.versionName), style = MaterialTheme.typography.titleSmall)
                    }
                    for (line in entry.lines) Text(line, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.whats_new_ok)) } },
        dismissButton = {
            TextButton(onClick = { runCatching { uriHandler.openUri(CHANGELOG_URL) } }) { Text(stringResource(R.string.whats_new_all)) }
        },
    )
}
