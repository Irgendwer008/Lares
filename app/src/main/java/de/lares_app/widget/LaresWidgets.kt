/*
 * Lares – blocks distracting apps and websites; loosening needs a guardian code.
 * Copyright (C) 2026 Lares contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package de.lares_app.widget

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity as actionStartActivityWithIntent
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.unit.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import de.lares_app.MainActivity
import de.lares_app.R
import de.lares_app.core.data.AppTheme
import de.lares_app.core.data.GroupStore
import de.lares_app.core.data.RuleStore
import de.lares_app.core.data.ScheduleStore
import de.lares_app.core.data.StateStore
import de.lares_app.core.policy.PolicyEngine
import de.lares_app.core.policy.RuleType
import de.lares_app.core.policy.WindowMode
import de.lares_app.core.time.Clock
import de.lares_app.platform.AppCatalog
import de.lares_app.platform.StatsRepository
import de.lares_app.platform.UsageRepository
import de.lares_app.ui.CHART_ICON_PX
import de.lares_app.ui.ChartBar
import de.lares_app.ui.ChartColors
import de.lares_app.ui.OwnerLook
import de.lares_app.ui.ScheduleStatus
import de.lares_app.ui.StatsChartRenderer
import de.lares_app.ui.dailyBars
import de.lares_app.ui.disabledOwners
import de.lares_app.ui.ownerLooks
import de.lares_app.ui.scheduleStatus
import de.lares_app.ui.segmentsByDate
import de.lares_app.ui.theme.DarkColors
import de.lares_app.ui.theme.LightColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

// ---- Data --------------------------------------------------------------------------------------

/** Hilt access for the widgets (created by the system, not Hilt). */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun stateStore(): StateStore
    fun ruleStore(): RuleStore
    fun groupStore(): GroupStore
    fun scheduleStore(): ScheduleStore
    fun usage(): UsageRepository
    fun stats(): StatsRepository
    fun catalog(): AppCatalog
    fun clock(): Clock
}

/** A rule or group with a limit or schedule: what's left of it now. */
data class WidgetLimit(
    val name: String,
    /** Daily limit (null with a schedule). */
    val limitMillis: Long?,
    val usedMillis: Long,
    val schedule: ScheduleStatus?,
) {
    /** Time left for the bar and the order (null: free, or blocked by a schedule). */
    val leftMillis: Long?
        get() = when {
            limitMillis != null -> (limitMillis - usedMillis).coerceAtLeast(0)
            schedule?.mode == WindowMode.TIMER -> (schedule.budgetMinutes * 60_000L - schedule.usedMillis).coerceAtLeast(0)
            else -> null
        }
}

enum class WidgetStatus { PROTECTED, UNLOCKED, PAUSED }

/** Everything the widgets show, loaded once per update. */
data class WidgetData(
    val laresColors: Boolean,
    val limits: List<WidgetLimit>,
    val statsEnabled: Boolean,
    val todayMillis: Long,
    val todayBlocks: Int,
    val bars: List<ChartBar>,
    val looks: Map<String, OwnerLook>,
    val status: WidgetStatus,
    val statusMinutes: Long?,
) {
    companion object {
        private const val DAY_MILLIS = 24 * 3_600_000L

        suspend fun load(context: Context): WidgetData {
            val e = EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java)
            val state = e.stateStore().current()
            val clock = e.clock()
            val usage = e.usage()
            usage.refreshPeriod()
            val snapshot = usage.usage.value
            val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(clock.wallMillis()), ZoneId.systemDefault())
            val schedules = e.scheduleStore().all().associateBy { it.id }
            val groups = e.groupStore().all()
            val groupIds = groups.map { it.id }.toSet()
            // "Private" rules / groups never appear by name on the home screen.
            val private = state.settings.statsExcludedOwners
            val limits = buildList {
                for (g in groups.filter { it.enabled && (it.limitMinutesPerDay != null || it.scheduleId != null) && PolicyEngine.ownerKey(0, it.id) !in private }) {
                    val used = snapshot?.groupMillis?.get(g.id) ?: 0
                    add(
                        WidgetLimit(
                            g.name,
                            g.limitMinutesPerDay?.takeIf { g.scheduleId == null }?.let { it * 60_000L },
                            used,
                            scheduleStatus(g.scheduleId, PolicyEngine.ownerKey(0, g.id), used, schedules, snapshot, now),
                        ),
                    )
                }
                for (r in e.ruleStore().all().filter { it.enabled && (it.groupId == null || it.groupId !in groupIds) && PolicyEngine.ownerKey(it.id, null) !in private }) {
                    if (r.limitMinutesPerDay == null && r.scheduleId == null) continue // always blocked: nothing left to show
                    val used = snapshot?.ruleMillis?.get(r.id) ?: 0
                    val name = if (r.type == RuleType.APP) e.catalog().describeOrFallback(r.target).label else r.target
                    add(
                        WidgetLimit(
                            name,
                            r.limitMinutesPerDay?.takeIf { r.scheduleId == null }?.let { it * 60_000L },
                            used,
                            scheduleStatus(r.scheduleId, PolicyEngine.ownerKey(r.id, null), used, schedules, snapshot, now),
                        ),
                    )
                }
            }.sortedWith(compareBy({ it.leftMillis == null }, { it.leftMillis ?: 0 }, { it.name.lowercase() })) // what runs out first on top
            val todayStart = snapshot?.periodStartMillis
            val statsOn = state.settings.statsEnabled && todayStart != null
            val days = if (statsOn) e.stats().daysOnce(todayStart - 7 * DAY_MILLIS) else emptyList()
            val rows = if (statsOn) e.stats().ownerDaysOnce(todayStart - 7 * DAY_MILLIS) else emptyList()
            val zone = ZoneId.systemDefault()
            val hidden = disabledOwners(e.ruleStore().all(), e.groupStore().all())
            val segs = segmentsByDate(rows, private, hidden) { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
            val bars = if (statsOn) dailyBars(days, todayStart, 7, zone, segs) else emptyList()
            val unlocked = state.unlock.unlockedSession?.remainingMillis(clock)?.takeIf { it > 0 }
            val paused = state.unlock.pause?.remainingMillis(clock)?.takeIf { it > 0 }
            return WidgetData(
                laresColors = state.settings.theme == AppTheme.LARES,
                limits = limits,
                statsEnabled = statsOn,
                todayMillis = bars.lastOrNull()?.usedMillis ?: 0,
                todayBlocks = bars.lastOrNull()?.blocks ?: 0,
                bars = bars,
                looks = if (statsOn) ownerLooks(rows.filter { it.owner !in hidden }, private, e.catalog(), CHART_ICON_PX) else emptyMap(),
                status = when {
                    paused != null -> WidgetStatus.PAUSED
                    unlocked != null -> WidgetStatus.UNLOCKED
                    else -> WidgetStatus.PROTECTED
                },
                statusMinutes = (paused ?: unlocked)?.let { (it + 59_999) / 60_000 },
            )
        }
    }
}

/** Brings all Lares widgets up to date (called about once a minute while blocking runs). */
class WidgetRefresher(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var pending: Job? = null
    private var pendingBefore: (suspend () -> Unit)? = null

    /**
     * Redraws all widgets. Calls in quick succession (several changes, switching apps fast) are
     * merged into one, [DEBOUNCE_MILLIS] after the last; a [before] (e.g. saving the latest counts)
     * of any of them runs first.
     */
    @Synchronized
    fun refresh(before: (suspend () -> Unit)? = null) {
        if (before != null) pendingBefore = before
        pending?.cancel()
        pending = scope.launch {
            delay(DEBOUNCE_MILLIS)
            val first = synchronized(this@WidgetRefresher) { pendingBefore.also { pendingBefore = null } }
            runCatching { first?.invoke() }
            // Widgets whose session is still running reload through this (Glance only recomposes
            // them); the others start a new session and load anyway.
            version.update { it + 1 }
            runCatching {
                TimeLeftWidget().updateAll(context)
                TodayWidget().updateAll(context)
                WeekWidget().updateAll(context)
            }
        }
    }

    companion object {
        private const val DEBOUNCE_MILLIS = 400L

        /** Counts the refreshes – a running widget session reloads its data when it changes. */
        internal val version = MutableStateFlow(0)
    }
}

/** The widget's data, loaded now and again on every refresh while the session runs. */
@Composable
private fun rememberWidgetData(context: Context, initial: WidgetData): WidgetData {
    val version by WidgetRefresher.version.collectAsState()
    var data by remember { mutableStateOf(initial) }
    val loadedAt = remember { version }
    LaunchedEffect(version) {
        if (version != loadedAt) data = WidgetData.load(context)
    }
    return data
}

// ---- Widgets -----------------------------------------------------------------------------------

private val SMALL = DpSize(110.dp, 48.dp)
private val MEDIUM = DpSize(180.dp, 110.dp)
private val WIDE_ROW = DpSize(180.dp, 48.dp)

/** Rules / groups with a limit or schedule: what's left; small = only the one running out first. */
class TimeLeftWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, MEDIUM))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = WidgetData.load(context)
        provideContent {
            val data = rememberWidgetData(context, initial)
            WidgetFrame(data) { TimeLeftContent(data) }
        }
    }
}

class TimeLeftWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TimeLeftWidget()
}

/** Today: time counted, times blocked, protection status. */
class TodayWidget : GlanceAppWidget() {
    // One row high by default (2 × 1); taller sizes stack the lines.
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, WIDE_ROW, MEDIUM))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = WidgetData.load(context)
        provideContent {
            val data = rememberWidgetData(context, initial)
            WidgetFrame(data) { TodayContent(data) }
        }
    }
}

class TodayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodayWidget()
}

/** The last 7 days as the stats chart (like the main screen's stats card); a tap opens the stats page. */
class WeekWidget : GlanceAppWidget() {
    // The chart is drawn as an image of exactly the widget's size.
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = WidgetData.load(context)
        provideContent {
            val data = rememberWidgetData(context, initial)
            WidgetFrame(data, openStats = true) { WeekContent(data) }
        }
    }
}

class WeekWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WeekWidget()
}

// ---- Content -----------------------------------------------------------------------------------

/** Background, padding, Lares or wallpaper colors (like the app); a tap opens Lares. */
@Composable
private fun WidgetFrame(data: WidgetData, openStats: Boolean = false, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colors = if (data.laresColors) ColorProviders(light = LightColors, dark = DarkColors) else GlanceTheme.colors
    GlanceTheme(colors = colors) {
        Box(
            GlanceModifier
                .fillMaxSize()
                .background(GlanceTheme.colors.background) // the main screen's background
                .cornerRadius(16.dp)
                .padding(12.dp)
                // The week widget opens the stats page, the others the main screen.
                .clickable(
                    if (openStats) {
                        actionStartActivityWithIntent(Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_STATS))
                    } else {
                        actionStartActivity<MainActivity>()
                    },
                ),
        ) { content() }
    }
}

@Composable
private fun Label(text: String, size: TextUnit = 12.sp, bold: Boolean = false, color: ColorProvider = GlanceTheme.colors.onSurface) =
    Text(text, style = TextStyle(color = color, fontSize = size, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal), maxLines = 1)

/** "1 h 12 min" / "12 min" (the app's wording). */
private fun duration(context: Context, millis: Long): String {
    val minutes = millis / 60_000
    return if (minutes >= 60) context.getString(R.string.stats_duration_hm, minutes / 60, minutes % 60) else context.getString(R.string.stats_duration_m, minutes)
}

private fun stateText(context: Context, limit: WidgetLimit): String {
    val left = limit.leftMillis
    val s = limit.schedule
    val until = s?.until?.let { java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date.from(it.atZone(ZoneId.systemDefault()).toInstant())) }
    return when {
        s?.mode == WindowMode.BLOCK -> until?.let { context.getString(R.string.schedule_status_blocked_until, it) } ?: context.getString(R.string.schedule_status_blocked)
        s?.mode == WindowMode.FREE -> until?.let { context.getString(R.string.schedule_status_free_until, it) } ?: context.getString(R.string.schedule_status_free)
        left == 0L -> context.getString(R.string.widget_used_up)
        left != null -> context.getString(R.string.widget_left, duration(context, left))
        else -> ""
    }
}

@Composable
private fun TimeLeftContent(data: WidgetData) {
    val context = LocalContext.current
    val small = LocalSize.current.height < MEDIUM.height
    if (data.limits.isEmpty()) {
        Label(context.getString(R.string.widget_no_limits))
        return
    }
    if (small) {
        val first = data.limits.first()
        Column {
            Label(first.name, bold = true)
            Label(stateText(context, first))
        }
        return
    }
    Column(GlanceModifier.fillMaxSize()) {
        Label(context.getString(R.string.widget_time_left_title), size = 13.sp, bold = true, color = GlanceTheme.colors.primary)
        Spacer(GlanceModifier.height(6.dp))
        LazyColumn {
            items(data.limits) { limit ->
                Column(GlanceModifier.fillMaxWidth().padding(bottom = 6.dp)) {
                    Row(GlanceModifier.fillMaxWidth()) {
                        Text(limit.name, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 12.sp), maxLines = 1, modifier = GlanceModifier.defaultWeight())
                        Label(stateText(context, limit))
                    }
                    val total = limit.limitMillis ?: limit.schedule?.takeIf { it.mode == WindowMode.TIMER }?.let { it.budgetMinutes * 60_000L }
                    val used = if (limit.limitMillis != null) limit.usedMillis else limit.schedule?.usedMillis ?: 0
                    if (total != null && total > 0) {
                        LinearProgressIndicator(
                            progress = (used.toFloat() / total).coerceIn(0f, 1f),
                            modifier = GlanceModifier.fillMaxWidth().height(4.dp),
                            color = GlanceTheme.colors.primary,
                            backgroundColor = GlanceTheme.colors.surfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TodayContent(data: WidgetData) {
    val context = LocalContext.current
    val status = when (data.status) {
        WidgetStatus.PROTECTED -> context.getString(R.string.widget_status_protected)
        WidgetStatus.UNLOCKED -> context.getString(R.string.widget_status_unlocked, data.statusMinutes ?: 0)
        WidgetStatus.PAUSED -> context.getString(R.string.widget_status_paused, data.statusMinutes ?: 0)
    }
    val blocked = context.resources.getQuantityString(R.plurals.stats_blocked_today, data.todayBlocks, data.todayBlocks)
    if (LocalSize.current.height < 100.dp) {
        // One row: time today on the left, blocks and status on the right (if there's room).
        Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.Vertical.CenterVertically) {
            Column(GlanceModifier.defaultWeight()) {
                Label(context.getString(R.string.widget_today_title), size = 11.sp, bold = true, color = GlanceTheme.colors.primary)
                Label(if (data.statsEnabled) duration(context, data.todayMillis) else context.getString(R.string.widget_stats_off), size = if (data.statsEnabled) 18.sp else 12.sp, bold = data.statsEnabled)
            }
            if (LocalSize.current.width >= 170.dp) {
                Column(horizontalAlignment = Alignment.Horizontal.End) {
                    if (data.statsEnabled) Label(blocked, size = 11.sp)
                    Label(status, size = 11.sp, color = GlanceTheme.colors.onSurfaceVariant)
                }
            }
        }
        return
    }
    Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.Vertical.CenterVertically) {
        Label(context.getString(R.string.widget_today_title), size = 13.sp, bold = true, color = GlanceTheme.colors.primary)
        if (data.statsEnabled) {
            Label(duration(context, data.todayMillis), size = 20.sp, bold = true)
            Label(blocked)
        } else {
            Label(context.getString(R.string.widget_stats_off))
        }
        Label(status, color = GlanceTheme.colors.onSurfaceVariant)
    }
}

@Composable
private fun WeekContent(data: WidgetData) {
    val context = LocalContext.current
    if (!data.statsEnabled) {
        Label(context.getString(R.string.widget_stats_off))
        return
    }
    val total = data.bars.sumOf { it.usedMillis }
    val size = LocalSize.current
    val density = context.resources.displayMetrics.density
    // Header ~22 dp, legend ~16 dp, padding 24 dp: the rest is the chart.
    val chartW = (size.width - 24.dp).value.coerceAtLeast(40f)
    val chartH = (size.height - 24.dp - 22.dp - 16.dp).value.coerceAtLeast(24f)
    val bitmap = createBitmap((chartW * density).toInt(), (chartH * density).toInt())
    val scheme = chartScheme(context, data.laresColors)
    val colors = ChartColors(
        bar = scheme.primaryContainer.toArgb(),
        barHighlighted = scheme.onSurface.toArgb(),
        line = scheme.tertiary.toArgb(),
        guide = scheme.outline.toArgb(),
        text = scheme.onSurfaceVariant.toArgb(),
        private = scheme.outlineVariant.toArgb(),
    )
    val locale = context.resources.configuration.locales[0]
    StatsChartRenderer.draw(
        android.graphics.Canvas(bitmap),
        bitmap.width.toFloat(),
        bitmap.height.toFloat(),
        data.bars,
        StatsChartRenderer.labels(data.bars, weekly = false, every = 1, locale = locale),
        colors,
        density,
        data.looks,
    ) { p -> context.getString(R.string.stats_axis_percent, p) }
    Column(GlanceModifier.fillMaxSize()) {
        Row(GlanceModifier.fillMaxWidth()) {
            Text(
                context.getString(R.string.stats_this_week),
                style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
            )
            Label(duration(context, total), bold = true)
        }
        Spacer(GlanceModifier.height(4.dp))
        Image(
            provider = ImageProvider(bitmap),
            contentDescription = context.getString(R.string.stats_legend_used) + " / " + context.getString(R.string.stats_legend_blocked),
            modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
        )
        Text(
            "▮ " + context.getString(R.string.stats_legend_used) + "   ● " + context.getString(R.string.stats_legend_blocked),
            style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 10.sp),
            maxLines = 1,
        )
    }
}

/** The colors the app uses: Lares, or wallpaper colors (Android 12+), light or dark like the phone. */
private fun chartScheme(context: Context, lares: Boolean): ColorScheme {
    val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    return when {
        !lares && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkColors
        else -> LightColors
    }
}
