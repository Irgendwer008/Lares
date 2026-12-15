/*
 * Lares – blocks distracting apps and websites; loosening needs a guardian code.
 * Copyright (C) 2026 Lares contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package de.lares_app.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.clip
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.lares_app.R
import de.lares_app.core.policy.PolicyEngine
import de.lares_app.core.policy.RuleType
import de.lares_app.core.data.SetupIssue
import de.lares_app.core.policy.RuleGroup
import de.lares_app.core.policy.WindowMode
import de.lares_app.ui.theme.LaresColors
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** @param onAddRule opens "add rule"; with a group id the new rules become members of that group. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onAddRule: (groupId: Long?) -> Unit,
    onOpenSettings: (SettingsHighlight?) -> Unit,
    onOpenSchedules: () -> Unit,
    onOpenStats: () -> Unit,
    vm: HomeViewModel = hiltViewModel(),
) {
    val schedules by vm.schedules.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalScheduleChoice provides ScheduleChoice(schedules.orEmpty(), onOpenSchedules)) {
        HomeContentScreen(onAddRule, onOpenSettings, onOpenStats, vm)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeContentScreen(
    onAddRule: (groupId: Long?) -> Unit,
    onOpenSettings: (SettingsHighlight?) -> Unit,
    onOpenStats: () -> Unit,
    vm: HomeViewModel,
) {
    val content by vm.content.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    val setupIssues by vm.setupIssues.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showAccessibilityDisclosure by remember { mutableStateOf(false) }
    // Permissions are granted in the system settings: re-check whenever the screen comes back.
    LifecycleResumeEffect(Unit) {
        vm.refreshPermissions()
        onPauseOrDispose { }
    }
    val openIssue: (SetupIssue) -> Unit = { issue ->
        when (issue) {
            SetupIssue.NO_BLOCKING_MODE -> onOpenSettings(SettingsHighlight.BLOCKING_MODE)
            // Play policy: explain and ask for consent before sending the user to the accessibility settings.
            SetupIssue.ACCESSIBILITY -> showAccessibilityDisclosure = true
            else -> vm.intentFor(issue)?.let { intent ->
                runCatching { context.startActivity(intent) }.onFailure { runCatching { context.startActivity(vm.appDetailsIntent(issue)) } }
            }
        }
    }
    val session by vm.session.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var showUnlock by rememberSaveable { mutableStateOf(false) }
    var showPause by remember { mutableStateOf(false) }
    // By id, saveable: the dialogs stay open when "Manage schedules" is opened from them and on rotation.
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editingGroupId by rememberSaveable { mutableStateOf<Long?>(null) }
    val allItems = content.standalone + content.groups.flatMap { it.members }
    val selected = selectedId?.let { id -> allItems.firstOrNull { it.rule.id == id } }
    val editingGroup = editingGroupId?.let { id -> content.groups.firstOrNull { it.group.id == id }?.group }

    val needsCodeText = stringResource(R.string.home_needs_code)
    val enterCodeText = stringResource(R.string.home_unlock)
    LaunchedEffect(Unit) {
        vm.events.collect { event ->
            when (event) {
                HomeEvent.NeedsCode -> {
                    val result = snackbar.showSnackbar(needsCodeText, actionLabel = enterCodeText, withDismissAction = true)
                    if (result == SnackbarResult.ActionPerformed) showUnlock = true
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    // "Lares" wordmark (docs/Logo_long.svg) instead of plain text.
                    Image(
                        painterResource(R.drawable.logo_wordmark),
                        contentDescription = stringResource(R.string.app_name),
                        colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.height(26.dp).aspectRatio(WORDMARK_ASPECT),
                    )
                },
                actions = {
                    IconButton(onClick = { onOpenSettings(null) }) {
                        Icon(painterResource(R.drawable.ic_menu), contentDescription = stringResource(R.string.settings_title))
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { onAddRule(null) },
                icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                text = { Text(stringResource(R.string.home_add_rule)) },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val (required, recommended) = setupIssues.partition { it.required }
        // The info boxes (setup issues, website hint, status).
        val tiles: List<@Composable (Modifier) -> Unit> = buildList {
            if (required.isNotEmpty()) {
                add { m ->
                    SetupIssuesCard(R.string.setup_issues_title, required, MaterialTheme.colorScheme.errorContainer, openIssue, vm::dontKillMyAppUrl, m)
                }
            }
            if (recommended.isNotEmpty()) {
                add { m ->
                    SetupIssuesCard(R.string.setup_recommendations_title, recommended, MaterialTheme.colorScheme.primaryContainer, openIssue, vm::dontKillMyAppUrl, m)
                }
            }
            if (content.websiteHint) {
                add { m ->
                    WebsiteHintCard(
                        unavailable = content.websiteBlocking == WebsiteBlockingState.UNAVAILABLE,
                        onEnable = vm::enableWebsiteBlocking,
                        onChangeMode = { onOpenSettings(SettingsHighlight.BLOCKING_MODE) },
                        onDismiss = vm::dismissWebsiteHint,
                        modifier = m,
                    )
                }
            }
            add { m ->
                StatusCard(
                    session = session,
                    everyChangeNeedsCode = content.everyChangeNeedsCode,
                    onUnlock = { showUnlock = true },
                    onLock = vm::lock,
                    onPause = { showPause = true },
                    onEndPause = vm::endPause,
                    modifier = m,
                )
            }
        }
        val rules: LazyListScope.(groupColumns: Int) -> Unit = { groupColumns ->
            if (content.isEmpty) {
                item { EmptyState() }
            }
            if (content.groups.isNotEmpty()) item { SectionHeader(stringResource(R.string.home_groups)) }
            val groupCard: @Composable (GroupItem) -> Unit = { item ->
                GroupCard(
                    item = item,
                    websiteBlocking = content.websiteBlocking,
                    onToggle = { vm.setGroupEnabled(item.group.id, it) },
                    onEdit = { editingGroupId = item.group.id },
                    onAddMember = { onAddRule(item.group.id) },
                    onMemberClick = { selectedId = it.rule.id },
                )
            }
            if (groupColumns > 1) {
                // Very wide screens: the group cards in columns that stack downward on their own
                // (in reading order: 1st left, 2nd right, …) – expanding a card only moves the
                // cards below it in the same column, along with its expand animation.
                item(key = "groups") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        repeat(groupColumns) { column ->
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                content.groups.filterIndexed { i, _ -> i % groupColumns == column }.forEach { item ->
                                    key(item.group.id) { groupCard(item) }
                                }
                            }
                        }
                    }
                }
            } else {
                items(content.groups, key = { "g" + it.group.id }) { item -> groupCard(item) }
            }
            if (content.standalone.isNotEmpty()) item { SectionHeader(stringResource(R.string.home_single_rules)) }
            // One compact card for all single rules, styled like the group cards.
            if (content.standalone.isNotEmpty()) {
                item(key = "single-rules") {
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.outlinedCardColors(), border = CardDefaults.outlinedCardBorder()) {
                        content.standalone.forEachIndexed { index, item ->
                            if (index > 0) HorizontalDivider()
                            RuleRow(item, content.websiteBlocking, onClick = { selectedId = item.rule.id }, onToggle = { vm.setEnabled(item.rule.id, it) })
                        }
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            if (maxWidth >= WIDE_LAYOUT) {
                // Wide screens (tablets, landscape): the info boxes stack down a left column, the
                // rules fill the rest – each side scrolls on its own.
                val sideWidth = (maxWidth * 0.36f).coerceIn(300.dp, 420.dp)
                Row(Modifier.fillMaxSize()) {
                    LazyColumn(
                        modifier = Modifier.width(sideWidth).fillMaxHeight(),
                        contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(tiles.size) { i -> LaresColors { InfoTiles(listOf(tiles[i]), fixedColumns = 1) } }
                        // Stats below the info boxes.
                        stats?.let { card -> item(key = "stats") { StatsCardView(card, onOpenStats) } }
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        contentPadding = PaddingValues(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) { rules(if (this@BoxWithConstraints.maxWidth >= TWO_COLUMN_RULES) 2 else 1) }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // One below the other on phones, side by side from 600 dp.
                    // The info boxes keep the Lares colors, also with wallpaper colors.
                    item(key = "info-tiles") { LaresColors { InfoTiles(tiles) } }
                    // Stats between the info boxes and the rules.
                    stats?.let { card -> item(key = "stats") { StatsCardView(card, onOpenStats) } }
                    rules(1)
                }
            }
        }
    }

    if (showUnlock) UnlockDialog(onDismiss = { showUnlock = false })
    // After an update: what's new in this version.
    val whatsNew by vm.whatsNewEntries.collectAsStateWithLifecycle()
    if (whatsNew.isNotEmpty()) WhatsNewDialog(whatsNew, onDismiss = vm::dismissWhatsNew)
    if (showAccessibilityDisclosure) {
        AlertDialog(
            onDismissRequest = { showAccessibilityDisclosure = false },
            title = { Text(stringResource(R.string.accessibility_disclosure_title)) },
            text = { Text(stringResource(R.string.accessibility_disclosure_body), modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(onClick = {
                    showAccessibilityDisclosure = false
                    vm.intentFor(SetupIssue.ACCESSIBILITY)?.let { runCatching { context.startActivity(it) } }
                }) { Text(stringResource(R.string.accessibility_disclosure_agree)) }
            },
            dismissButton = { TextButton(onClick = { showAccessibilityDisclosure = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (showPause) {
        PauseDialog(
            onStart = { minutes ->
                vm.startPause(minutes)
                showPause = false
            },
            onDismiss = { showPause = false },
        )
    }
    editingGroup?.let { group ->
        val owner = PolicyEngine.ownerKey(0, group.id)
        val wasPrivate = owner in content.statsExcludedOwners
        GroupDialog(
            initial = group,
            isPrivate = wasPrivate.takeIf { content.statsEnabled },
            onSave = { name, limit, schedule, private ->
                if (name != group.name || limit != group.limitMinutesPerDay || schedule != group.scheduleId) {
                    vm.updateGroup(group.copy(name = name, limitMinutesPerDay = limit, scheduleId = schedule))
                }
                if (private != wasPrivate) vm.setPrivate(owner, private)
                editingGroupId = null
            },
            onDelete = {
                vm.deleteGroup(group.id)
                editingGroupId = null
            },
            onDismiss = { editingGroupId = null },
        )
    }
    selected?.let { item ->
        val group = content.groups.firstOrNull { it.group.id == item.rule.groupId }?.group
        if (group != null) {
            MemberDialog(
                item = item,
                group = group,
                hint = ruleHint(content.everyChangeNeedsCode),
                onTakeOut = {
                    vm.setGroup(item.rule.id, null)
                    selectedId = null
                },
                onRemove = {
                    vm.remove(item.rule.id)
                    selectedId = null
                },
                onDismiss = { selectedId = null },
            )
        } else {
            val owner = PolicyEngine.ownerKey(item.rule.id, null)
            val wasPrivate = owner in content.statsExcludedOwners
            RuleDialog(
                item = item,
                groups = content.groups.map { it.group },
                hint = ruleHint(content.everyChangeNeedsCode),
                isPrivate = wasPrivate.takeIf { content.statsEnabled },
                onDismiss = { selectedId = null },
                onSave = { limit, enabled, schedule, private ->
                    val r = item.rule
                    if (limit != r.limitMinutesPerDay || enabled != r.enabled || schedule != r.scheduleId) vm.updateRule(r.id, limit, enabled, schedule)
                    if (private != wasPrivate) vm.setPrivate(owner, private)
                    selectedId = null
                },
                onMoveToGroup = { groupId ->
                    vm.setGroup(item.rule.id, groupId)
                    selectedId = null
                },
                onRemove = {
                    vm.remove(item.rule.id)
                    selectedId = null
                },
            )
        }
    }
}

/** Which changes need the code, shown in the rule dialogs. */
private fun ruleHint(everyChangeNeedsCode: Boolean): Int =
    if (everyChangeNeedsCode) R.string.rule_dialog_hint_all else R.string.rule_dialog_hint

@Composable
private fun SectionHeader(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp, start = 4.dp))
}

// ---- Setup issues ----------------------------------------------------------------------------------

/** Box with one entry per missing permission / choice (required ones in red, recommendations calmer). */
@Composable
private fun SetupIssuesCard(
    title: Int,
    issues: List<SetupIssue>,
    container: Color,
    onFix: (SetupIssue) -> Unit,
    dontKillMyAppUrl: () -> String,
    modifier: Modifier = Modifier,
) {
    val uri = LocalUriHandler.current
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = container)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            issues.forEach { issue ->
                val (title, body, action) = when (issue) {
                    SetupIssue.NO_BLOCKING_MODE -> Triple(R.string.issue_mode_title, R.string.issue_mode_body, R.string.issue_mode_action)
                    SetupIssue.ACCESSIBILITY -> Triple(R.string.issue_accessibility_title, R.string.issue_accessibility_body, R.string.issue_open_settings)
                    SetupIssue.USAGE_ACCESS -> Triple(R.string.issue_usage_title, R.string.issue_usage_body, R.string.issue_open_settings)
                    SetupIssue.OVERLAY -> Triple(R.string.issue_overlay_title, R.string.issue_overlay_body, R.string.issue_open_settings)
                    SetupIssue.DEVICE_ADMIN -> Triple(R.string.issue_admin_title, R.string.issue_admin_body, R.string.issue_admin_action)
                    SetupIssue.BATTERY_OPTIMIZATION -> Triple(R.string.issue_battery_title, R.string.issue_battery_body, R.string.issue_open_settings)
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(body), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CardOutlinedButton(onClick = { onFix(issue) }) { Text(stringResource(action)) }
                        if (issue == SetupIssue.BATTERY_OPTIMIZATION) {
                            TextButton(onClick = { runCatching { uri.openUri(dontKillMyAppUrl()) } }) {
                                Text(stringResource(R.string.issue_battery_more))
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---- Status ----------------------------------------------------------------------------------------

@Composable
private fun StatusCard(
    session: SessionInfo,
    everyChangeNeedsCode: Boolean,
    onUnlock: () -> Unit,
    onLock: () -> Unit,
    onPause: () -> Unit,
    onEndPause: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        session.unlockedRemainingMillis?.let { remaining ->
            SessionCard(
                title = stringResource(R.string.home_status_unlocked_title),
                body = stringResource(R.string.home_status_unlocked_body),
                remaining = remaining,
                action = stringResource(R.string.home_lock),
                onAction = onLock,
                container = MaterialTheme.colorScheme.secondaryContainer,
                secondaryAction = if (session.pauseRemainingMillis == null) stringResource(R.string.home_pause) else null,
                onSecondaryAction = onPause,
                // The last card fills the rest of the tile (same height as its neighbours on wide screens).
                modifier = if (session.pauseRemainingMillis == null) Modifier.weight(1f) else Modifier,
            )
        }
        session.pauseRemainingMillis?.let { remaining ->
            SessionCard(
                title = stringResource(R.string.home_status_paused_title),
                body = null,
                remaining = remaining,
                action = stringResource(R.string.home_end_pause),
                onAction = onEndPause,
                container = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = if (session.isUnlocked) Modifier.weight(1f) else Modifier, // last card while unlocked
            )
        }
        if (!session.isUnlocked) {
            Card(Modifier.fillMaxWidth().weight(1f)) { // always the last card
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(painterResource(R.drawable.ic_lock), contentDescription = null)
                        Text(stringResource(R.string.home_status_protected_title), style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        stringResource(if (everyChangeNeedsCode) R.string.home_status_protected_body_all else R.string.home_status_protected_body),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(onClick = onUnlock) { Text(stringResource(R.string.home_unlock)) }
                }
            }
        }
    }
}

@Composable
private fun SessionCard(
    title: String,
    body: String?,
    remaining: Long,
    action: String,
    onAction: () -> Unit,
    container: Color,
    modifier: Modifier = Modifier,
    secondaryAction: String? = null,
    onSecondaryAction: () -> Unit = {},
) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = container)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            body?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            Text(stringResource(R.string.home_time_left, formatCountdown(remaining)), style = MaterialTheme.typography.headlineSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAction) { Text(action) }
                secondaryAction?.let { CardOutlinedButton(onClick = onSecondaryAction) { Text(it) } }
            }
        }
    }
}

// ---- Groups ----------------------------------------------------------------------------------------

@Composable
fun groupLimitLabel(limitMinutes: Int?, scheduleId: Long? = null): String =
    if (scheduleId != null) {
        scheduleName(scheduleId)
    } else if (limitMinutes == null) {
        stringResource(R.string.rule_always_blocked)
    } else {
        pluralStringResource(R.plurals.group_limit_minutes, limitMinutes, limitMinutes)
    }

@Composable
private fun GroupCard(
    item: GroupItem,
    websiteBlocking: WebsiteBlockingState,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onAddMember: () -> Unit,
    onMemberClick: (RuleItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val group = item.group
    // Collapsed by default; remembered per group (also across rotation).
    var expanded by rememberSaveable(group.id) { mutableStateOf(false) }
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
    Card(modifier.fillMaxWidth(), colors = CardDefaults.outlinedCardColors(), border = CardDefaults.outlinedCardBorder()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = stringResource(if (expanded) R.string.group_collapse else R.string.group_expand)) { expanded = !expanded }
                .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(R.drawable.ic_expand_more),
                contentDescription = null,
                modifier = Modifier.padding(end = 8.dp).rotate(rotation),
            )
            Column(Modifier.weight(1f)) {
                Text(group.name, style = MaterialTheme.typography.titleMedium)
                if (item.members.any { it.rule.type == RuleType.WEBSITE }) WebsiteWarning(websiteBlocking, inGroup = true)
                val limit = groupLimitLabel(group.limitMinutesPerDay, group.scheduleId)
                val count = pluralStringResource(R.plurals.group_member_count, item.members.size, item.members.size)
                val limitMinutes = group.limitMinutesPerDay
                val scheduleId = group.scheduleId
                if (group.enabled && scheduleId != null && item.schedule != null) {
                    ScheduleStatusLine(scheduleId, item.schedule, Modifier.padding(top = 4.dp), trailing = count)
                } else if (group.enabled && limitMinutes != null) {
                    // Shared limit as a bar ("12 / 30 min"), member count next to it.
                    Row(
                        Modifier.padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        UsageBar(item.usedMillis, limitMinutes, Modifier.weight(1f))
                        Text(count, style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    Text(
                        if (group.enabled) {
                            stringResource(R.string.group_summary, limit, count)
                        } else {
                            stringResource(R.string.group_summary_disabled, limit, count, stringResource(R.string.rule_disabled))
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            IconButton(onClick = onEdit) {
                Icon(painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.group_edit))
            }
            Switch(checked = group.enabled, onCheckedChange = onToggle, modifier = Modifier.semantics { contentDescription = group.name })
        }
        AnimatedVisibility(visible = expanded) {
            GroupCardContent(item, websiteBlocking, onEdit, onAddMember, onMemberClick)
        }
    }
}

@Composable
private fun GroupCardContent(
    item: GroupItem,
    websiteBlocking: WebsiteBlockingState,
    onEdit: () -> Unit,
    onAddMember: () -> Unit,
    onMemberClick: (RuleItem) -> Unit,
) {
    Column {
        if (item.members.isEmpty()) {
            Text(
                stringResource(R.string.group_empty),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        } else {
            HorizontalDivider()
            item.members.forEach { member ->
                ListItem(
                    colors = clearListItemColors(),
                    headlineContent = { Text(member.displayName()) },
                    supportingContent = if (member.rule.type == RuleType.WEBSITE && websiteBlocking != WebsiteBlockingState.ON) {
                        { WebsiteWarning(websiteBlocking, inGroup = false) }
                    } else {
                        null
                    },
                    leadingContent = { RuleIcon(member, size = 32) },
                    modifier = Modifier.clickable { onMemberClick(member) },
                )
            }
        }
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            TextButton(onClick = onAddMember) { Text(stringResource(R.string.group_add_member)) }
            TextButton(onClick = onEdit) { Text(stringResource(R.string.group_edit)) }
        }
    }
}

/** Edit a group (new groups are created in the "Group" tab of the add screen). */
@Composable
private fun GroupDialog(
    initial: RuleGroup,
    isPrivate: Boolean?,
    onSave: (String, Int?, Long?, Boolean) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initial.name) }
    var private by rememberSaveable { mutableStateOf(isPrivate == true) }
    val limit = rememberLimitState(initial.limitMinutesPerDay, initial.scheduleId)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.group_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text(stringResource(R.string.group_name_label)) },
                    placeholder = { Text(stringResource(R.string.group_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LimitSelector(limit)
                if (isPrivate != null) PrivateSwitch(private) { private = it }
                Text(stringResource(R.string.group_explanation), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = onDelete) { Text(stringResource(R.string.group_delete), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, limit.limit, limit.schedule, private) }, enabled = name.isNotBlank() && limit.isValid) {
                Text(stringResource(R.string.rule_dialog_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun MemberDialog(item: RuleItem, group: RuleGroup, hint: Int, onTakeOut: () -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { RuleIcon(item) },
        title = { Text(item.displayName()) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.member_info, group.name, groupLimitLabel(group.limitMinutesPerDay, group.scheduleId)))
                TextButton(onClick = onTakeOut) { Text(stringResource(R.string.member_take_out)) }
                TextButton(onClick = onRemove) { Text(stringResource(R.string.rule_dialog_remove), color = MaterialTheme.colorScheme.error) }
                Text(stringResource(hint), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

// ---- Standalone rules ------------------------------------------------------------------------------

@Composable
private fun RuleRow(item: RuleItem, websiteBlocking: WebsiteBlockingState, onClick: () -> Unit, onToggle: (Boolean) -> Unit) {
    val limit = limitLabel(item.rule.limitMinutesPerDay, item.rule.scheduleId)
    val disabled = stringResource(R.string.rule_disabled)
    ListItem(
        colors = clearListItemColors(),
        headlineContent = { Text(item.displayName()) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val limitMinutes = item.rule.limitMinutesPerDay
                val scheduleId = item.rule.scheduleId
                if (item.rule.enabled && scheduleId != null && item.schedule != null) {
                    ScheduleStatusLine(scheduleId, item.schedule, Modifier.padding(top = 2.dp))
                } else if (item.rule.enabled && limitMinutes != null) {
                    UsageBar(item.usedMillis, limitMinutes, Modifier.padding(top = 2.dp))
                } else {
                    Text(
                        if (item.rule.enabled) limit else stringResource(R.string.rule_supporting_disabled, limit, disabled),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (item.rule.type == RuleType.WEBSITE) WebsiteWarning(websiteBlocking, inGroup = false)
            }
        },
        leadingContent = { RuleIcon(item, size = 32) },
        trailingContent = {
            val name = item.displayName().text
            Switch(checked = item.rule.enabled, onCheckedChange = onToggle, modifier = Modifier.semantics { contentDescription = name })
        },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** "Not blocked": website rules have no effect while website blocking is off / unavailable. */
@Composable
private fun WebsiteWarning(state: WebsiteBlockingState, inGroup: Boolean) {
    if (state == WebsiteBlockingState.ON) return
    val text = when {
        state == WebsiteBlockingState.UNAVAILABLE && inGroup -> R.string.group_websites_unavailable
        state == WebsiteBlockingState.UNAVAILABLE -> R.string.rule_website_unavailable
        inGroup -> R.string.group_websites_off
        else -> R.string.rule_website_off
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(
            painterResource(R.drawable.ic_warning),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(16.dp),
        )
        Text(stringResource(text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
fun RuleIcon(item: RuleItem, size: Int = 40) {
    val icon = item.icon
    if (icon != null) {
        Image(icon, contentDescription = null, modifier = Modifier.size(size.dp))
    } else {
        LetterIcon(item.label, size = size.dp, brandColor = item.brandColor)
    }
}

@Composable
private fun RuleDialog(
    item: RuleItem,
    groups: List<RuleGroup>,
    hint: Int,
    isPrivate: Boolean?,
    onDismiss: () -> Unit,
    onSave: (Int?, Boolean, Long?, Boolean) -> Unit,
    onMoveToGroup: (Long) -> Unit,
    onRemove: () -> Unit,
) {
    val limit = rememberLimitState(item.rule.limitMinutesPerDay, item.rule.scheduleId)
    var enabled by remember { mutableStateOf(item.rule.enabled) }
    var private by rememberSaveable { mutableStateOf(isPrivate == true) }
    var pickGroup by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { RuleIcon(item) },
        title = { Text(item.displayName()) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LimitSelector(limit)
                Row(
                    Modifier.fillMaxWidth().toggleable(value = enabled, role = Role.Switch, onValueChange = { enabled = it }),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(stringResource(R.string.rule_dialog_enabled))
                    Switch(checked = enabled, onCheckedChange = null)
                }
                if (isPrivate != null) PrivateSwitch(private) { private = it }
                Text(stringResource(hint), style = MaterialTheme.typography.bodySmall)
                if (groups.isNotEmpty()) {
                    TextButton(onClick = { pickGroup = true }) { Text(stringResource(R.string.rule_add_to_group)) }
                }
                TextButton(onClick = onRemove) {
                    Text(stringResource(R.string.rule_dialog_remove), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(limit.limit, enabled, limit.schedule, private) }, enabled = limit.isValid) {
                Text(stringResource(R.string.rule_dialog_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
    if (pickGroup) {
        var choice by remember { mutableLongStateOf(groups.first().id) }
        AlertDialog(
            onDismissRequest = { pickGroup = false },
            title = { Text(stringResource(R.string.rule_add_to_group)) },
            text = {
                Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                    groups.forEach { g ->
                        RadioRow(stringResource(R.string.rule_group_choice, g.name, groupLimitLabel(g.limitMinutesPerDay, g.scheduleId)), choice == g.id) { choice = g.id }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { onMoveToGroup(choice) }) { Text(stringResource(R.string.rule_dialog_save)) } },
            dismissButton = { TextButton(onClick = { pickGroup = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Width / height of the wordmark drawable (viewport of `logo_wordmark.xml`). */
private const val WORDMARK_ASPECT = 289.3f / 87.91f


/**
 * Used vs. allowed time today as a bar with "12 / 30 min" inside (instead of a text line).
 * Light fill so the label stays readable over filled and empty parts; red once the limit is reached.
 */
@Composable
private fun UsageBar(usedMillis: Long, limitMinutes: Int, modifier: Modifier = Modifier) {
    val usedMinutes = (usedMillis / 60_000L).toInt().coerceAtMost(limitMinutes.coerceAtLeast(0))
    val fraction = if (limitMinutes <= 0) 1f else (usedMillis / (limitMinutes * 60_000f)).coerceIn(0f, 1f)
    val reached = fraction >= 1f
    val description = pluralStringResource(R.plurals.usage_today, limitMinutes, usedMinutes, limitMinutes)
    Box(
        modifier
            .fillMaxWidth()
            .height(18.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clearAndSetSemantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .fillMaxWidth(fraction)
                .background(if (reached) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer),
        )
        Text(
            stringResource(R.string.usage_bar, usedMinutes, limitMinutes),
            style = MaterialTheme.typography.labelSmall,
            color = if (reached) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

/** "Schedule “School” · Blocked until 17:00", with a usage bar while a timer runs. */
@Composable
private fun ScheduleStatusLine(scheduleId: Long, status: ScheduleStatus, modifier: Modifier = Modifier, trailing: String? = null) {
    val until = status.until?.let { untilText(it) }
    val state = when (status.mode) {
        WindowMode.BLOCK -> until?.let { stringResource(R.string.schedule_status_blocked_until, it) } ?: stringResource(R.string.schedule_status_blocked)
        WindowMode.FREE -> until?.let { stringResource(R.string.schedule_status_free_until, it) } ?: stringResource(R.string.schedule_status_free)
        WindowMode.TIMER -> until?.let { stringResource(R.string.schedule_status_timer_until, it) } ?: stringResource(R.string.schedule_status_timer)
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(scheduleName(scheduleId) + " · " + state, style = MaterialTheme.typography.bodySmall)
        if (status.mode == WindowMode.TIMER || trailing != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (status.mode == WindowMode.TIMER) UsageBar(status.usedMillis, status.budgetMinutes, Modifier.weight(1f))
                trailing?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/** A time today ("17:00"), otherwise with the weekday ("Tue 07:00"). */
@Composable
private fun untilText(time: LocalDateTime): String {
    val context = LocalContext.current
    val millis = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val flags = if (time.toLocalDate() == LocalDate.now()) {
        DateUtils.FORMAT_SHOW_TIME
    } else {
        DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
    }
    return DateUtils.formatDateTime(context, millis, flags)
}

/** No rules yet: logo, short explanation and a hint to the "Add" button. */
@Composable
private fun EmptyState() {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            painterResource(R.drawable.ic_lares),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(width = 39.dp, height = 48.dp), // the L's proportions
        )
        Text(stringResource(R.string.home_empty_title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            stringResource(R.string.home_empty_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** From this width the main screen shows the info boxes in a column on the left. */
private val WIDE_LAYOUT = 840.dp

/** From this width the group cards sit in two columns next to the info column. */
private val TWO_COLUMN_RULES = 1200.dp

/**
 * Info boxes as tiles: one column on phones, 2 from 600 dp width (unfolded foldables, small
 * tablets in portrait; wider screens use the side column instead). Tiles in a row get equal width
 * and height; a short last row keeps the tile width instead of stretching.
 * @param fixedColumns fixed number of columns (null: by width).
 */
@Composable
private fun InfoTiles(tiles: List<@Composable (Modifier) -> Unit>, fixedColumns: Int? = null) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = fixedColumns ?: when {
            maxWidth >= 1200.dp -> 3
            maxWidth >= 600.dp -> 2
            else -> 1
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tiles.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { tile -> tile(Modifier.weight(1f).fillMaxHeight()) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Info box: website blocking is off (or unavailable in Usage access mode) – can be dismissed. */
@Composable
private fun WebsiteHintCard(
    unavailable: Boolean,
    onEnable: () -> Unit,
    onChangeMode: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.website_hint_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(if (unavailable) R.string.website_hint_body_unavailable else R.string.website_hint_body),
                style = MaterialTheme.typography.bodyMedium,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (unavailable) {
                    CardOutlinedButton(onClick = onChangeMode) { Text(stringResource(R.string.website_blocking_change_mode)) }
                } else {
                    CardOutlinedButton(onClick = onEnable) { Text(stringResource(R.string.website_hint_turn_on)) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.website_hint_dismiss)) }
            }
        }
    }
}

/** Outlined button that stands out on a colored card: border and text in the card's text color. */
@Composable
private fun CardOutlinedButton(onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    val color = LocalContentColor.current
    OutlinedButton(
        onClick = onClick,
        border = BorderStroke(1.5.dp, color),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
        content = content,
    )
}

/** "Private": not recorded in the usage stats (changing it needs the guardian code). */
@Composable
private fun PrivateSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.rule_private))
            Text(stringResource(R.string.rule_private_desc), style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

