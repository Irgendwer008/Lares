/*
 * Lares – blocks distracting apps and websites; loosening needs a guardian code.
 * Copyright (C) 2026 Lares contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package de.lares_app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.lares_app.R
import de.lares_app.core.data.GroupStore
import de.lares_app.core.data.RuleStore
import de.lares_app.core.data.StateStore
import de.lares_app.core.stats.OwnerDay
import de.lares_app.core.stats.OwnerKind
import de.lares_app.core.stats.OwnerUsage
import de.lares_app.core.stats.StatsDay
import de.lares_app.core.stats.WeekComparison
import de.lares_app.platform.AppCatalog
import de.lares_app.platform.StatsRepository
import de.lares_app.platform.UsageRepository
import kotlin.math.roundToInt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject

// ---- Model -------------------------------------------------------------------------------------

/** One bar: a day (or, for long ranges, a week starting on [date]). */
data class ChartBar(
    val date: LocalDate,
    val usedMillis: Long,
    val blocks: Int,
    val highlighted: Boolean,
    val allowedMillis: Long = 0,
    /** The rules / groups behind [usedMillis], most first (empty: not split). */
    val segments: List<ChartSegment> = emptyList(),
    /** Share of [usedMillis] that is shown (rules / groups switched off now are left out). */
    val shownFraction: Float = 1f,
) {
    /** Share of the allowed time used (1 = all of it), or null without any limits / timers. */
    val usedShare: Float? get() = if (allowedMillis > 0) usedMillis.toFloat() / allowedMillis else null

    /** [usedShare] without the rules / groups switched off now – the bar's height. */
    val shownShare: Float? get() = usedShare?.let { it * shownFraction }
}

/** The main screen's stats card: the last 7 days, today's blocks, the week compared with the one before. */
data class StatsCard(val bars: List<ChartBar>, val todayBlocks: Int, val week: WeekComparison, val looks: Map<String, OwnerLook> = emptyMap())

/** Icon size (px) for the split bars – scaled down when drawn. */
internal const val CHART_ICON_PX = 48

private const val DAY_MILLIS = 24 * 3_600_000L

/** Stats days by the local date they start on (a day starts at the reset time). */
private fun byDate(days: List<StatsDay>, zone: ZoneId): Map<LocalDate, StatsDay> =
    days.associateBy { Instant.ofEpochMilli(it.dayStartMillis).atZone(zone).toLocalDate() }

/** [count] daily bars ending today (days without use are 0). */
internal fun dailyBars(
    days: List<StatsDay>,
    todayStartMillis: Long,
    count: Int,
    zone: ZoneId = ZoneId.systemDefault(),
    segments: Map<LocalDate, BarSplit> = emptyMap(),
): List<ChartBar> {
    val dates = byDate(days, zone)
    val today = Instant.ofEpochMilli(todayStartMillis).atZone(zone).toLocalDate()
    return (count - 1 downTo 0).map { back ->
        val date = today.minusDays(back.toLong())
        val d = dates[date]
        ChartBar(date, d?.usedMillis ?: 0, d?.blocks ?: 0, highlighted = back == 0, allowedMillis = d?.allowedMillis ?: 0,
            segments = segments[date]?.segments.orEmpty(), shownFraction = segments[date]?.shownFraction ?: 1f)
    }
}

/** Weekly bars (Monday-based, or the locale's first day) from the first recorded week until this week. */
internal fun weeklyBars(
    days: List<StatsDay>,
    todayStartMillis: Long,
    firstDay: DayOfWeek,
    zone: ZoneId = ZoneId.systemDefault(),
    rows: List<OwnerDay> = emptyList(),
    private: Set<String> = emptySet(),
    hidden: Set<String> = emptySet(),
): List<ChartBar> {
    val today = Instant.ofEpochMilli(todayStartMillis).atZone(zone).toLocalDate()
    fun weekOf(date: LocalDate) = date.with(TemporalAdjusters.previousOrSame(firstDay))
    val byWeek = byDate(days, zone).entries.groupBy({ weekOf(it.key) }, { it.value })
    val thisWeek = weekOf(today)
    val rowsByWeek = rows.groupBy { weekOf(Instant.ofEpochMilli(it.dayStartMillis).atZone(zone).toLocalDate()) }
    val firstDate = byDate(days, zone).keys.minOrNull() ?: today
    var week = weekOf(firstDate)
    val bars = mutableListOf<ChartBar>()
    while (!week.isAfter(thisWeek)) {
        val list = byWeek[week].orEmpty()
        // Days without a record (nothing used, nothing blocked) still had an allowed time: count
        // them with the week's average, from the first recorded day up to today.
        val known = list.filter { it.allowedMillis > 0 }
        val from = maxOf(week, firstDate)
        val until = minOf(week.plusDays(6), today)
        val daysInWeek = (java.time.temporal.ChronoUnit.DAYS.between(from, until) + 1).coerceAtLeast(1)
        val allowed = if (known.isEmpty()) 0L else known.sumOf { it.allowedMillis } / known.size * daysInWeek
        val split = segments(rowsByWeek[week].orEmpty().map { it.owner to it.usedMillis }, private, hidden)
        bars += ChartBar(
            week,
            list.sumOf { it.usedMillis },
            list.sumOf { it.blocks },
            highlighted = week == thisWeek,
            allowedMillis = allowed,
            segments = split.segments,
            shownFraction = split.shownFraction,
        )
        week = week.plusWeeks(1)
    }
    return bars
}

// ---- Stats page view model ---------------------------------------------------------------------

enum class StatsRange(val label: Int) { WEEK(R.string.stats_range_week), MONTH(R.string.stats_range_month), ALL(R.string.stats_range_all) }

/** A rule / group with its readable name (app label for apps). */
data class StatsOwnerItem(val owner: String, val name: String, val kind: OwnerKind, val usedMillis: Long)

data class StatsPage(
    val range: StatsRange,
    val bars: List<ChartBar>,
    val totalMillis: Long,
    val blocks: Int,
    /** Average per day of the range (days since the first record for "all"). */
    val averageMillis: Long,
    val owners: List<StatsOwnerItem>,
    val looks: Map<String, OwnerLook> = emptyMap(),
    /** The tapped bar and its breakdown, or null. */
    val selection: StatsSelection? = null,
)

/** One bar's breakdown: its rules / groups (private ones together, without names). */
data class StatsSelection(val index: Int, val bar: ChartBar, val owners: List<StatsOwnerItem>, val privateMillis: Long)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class StatsViewModel @Inject constructor(
    private val stats: StatsRepository,
    usage: UsageRepository,
    private val catalog: AppCatalog,
    savedState: SavedStateHandle,
    store: StateStore,
    ruleStore: RuleStore,
    groupStore: GroupStore,
) : ViewModel() {
    /** Rules / groups switched off now: left out of the chart (still listed with their time). */
    private val disabled = combine(ruleStore.rules, groupStore.groups, ::disabledOwners).distinctUntilChanged()

    /** "Private" rules / groups: counted in the totals, but not listed by name. */
    private val privateOwners = store.state.map { it.settings.statsExcludedOwners }.distinctUntilChanged()

    private val _selected = MutableStateFlow<Int?>(null)

    private val _range = MutableStateFlow(savedState.get<String>(KEY_RANGE)?.let { runCatching { StatsRange.valueOf(it) }.getOrNull() } ?: StatsRange.WEEK)
    private val state = savedState


    /** Tap on a bar: its breakdown below the chart (null clears it). */
    fun select(index: Int?) {
        _selected.value = index
    }

    fun setRange(range: StatsRange) {
        _selected.value = null
        _range.value = range
        state[KEY_RANGE] = range.name
    }

    private val todayStart: Flow<Long> = usage.usage.map { it?.periodStartMillis }.filterNotNull().distinctUntilChanged()
        .onEach { _selected.value = null } // a new day shifts the bars: the selection would move

    /** null while loading. */
    val page: StateFlow<StatsPage?> = combine(_range, todayStart, ::Pair).flatMapLatest { (range, today) ->
        pageFlow(range, today)
    }.combine(_selected) { p, sel -> p?.withSelection(sel) }.stateIn(viewModelScope, WhileSubscribed, null)

    /** Rows of the shown range (for the breakdown of a tapped bar). */
    private var rowsInRange: List<OwnerDay> = emptyList()
    private var privateNow: Set<String> = emptySet()

    private suspend fun StatsPage.withSelection(index: Int?): StatsPage {
        val bar = index?.let { bars.getOrNull(it) } ?: return this
        val zone = ZoneId.systemDefault()
        val days = if (range == StatsRange.ALL) 7L else 1L
        val mine = rowsInRange.filter {
            val date = Instant.ofEpochMilli(it.dayStartMillis).atZone(zone).toLocalDate()
            !date.isBefore(bar.date) && date.isBefore(bar.date.plusDays(days))
        }
        val owners = mine.filter { it.owner !in privateNow }.groupBy { it.owner }.map { (owner, r) ->
            val newest = r.maxBy { it.dayStartMillis }
            OwnerUsage(owner, newest.kind, newest.label, r.sumOf { it.usedMillis }).toItem()
        }.sortedByDescending { it.usedMillis }
        return copy(selection = StatsSelection(index, bar, owners, mine.filter { it.owner in privateNow }.sumOf { it.usedMillis }))
    }

    private fun pageFlow(range: StatsRange, today: Long): Flow<StatsPage> = run {
        val from = when (range) {
            // The shown days only (half a day of tolerance for DST): the list adds up to the total.
            StatsRange.WEEK -> today - 6 * DAY_MILLIS - DAY_MILLIS / 2
            StatsRange.MONTH -> today - 29 * DAY_MILLIS - DAY_MILLIS / 2
            StatsRange.ALL -> 0L
        }
        combine(stats.days(from), stats.owners(from), stats.ownerDays(from), privateOwners, disabled) { days, allOwners, rows, private, hidden ->
            rowsInRange = rows
            privateNow = private
            val owners = allOwners.filter { it.owner !in private }
            val zone = ZoneId.systemDefault()
            val segs = segmentsByDate(rows, private, hidden) { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
            val bars = when (range) {
                StatsRange.WEEK -> dailyBars(days, today, 7, zone, segs)
                StatsRange.MONTH -> dailyBars(days, today, 30, zone, segs)
                StatsRange.ALL -> weeklyBars(days, today, java.time.temporal.WeekFields.of(java.util.Locale.getDefault()).firstDayOfWeek, zone, rows, private, hidden)
            }
            val inRange = when (range) {
                StatsRange.ALL -> days
                else -> days.filter { it.dayStartMillis > today - bars.size * DAY_MILLIS }
            }
            val dayCount = when (range) {
                StatsRange.WEEK -> 7
                StatsRange.MONTH -> 30
                StatsRange.ALL -> days.minOfOrNull { it.dayStartMillis }?.let { ((today - it) / DAY_MILLIS + 1).toInt() } ?: 1
            }
            val total = inRange.sumOf { it.usedMillis }
            StatsPage(range, bars, total, inRange.sumOf { it.blocks }, total / dayCount.coerceAtLeast(1), owners.map { it.toItem() }, ownerLooks(rows, private, catalog, CHART_ICON_PX))
        }
    }

    private suspend fun OwnerUsage.toItem() = StatsOwnerItem(
        owner = owner,
        name = if (kind == OwnerKind.APP) catalog.describeOrFallback(label).label else label,
        kind = kind,
        usedMillis = usedMillis,
    )

    companion object {
        private const val KEY_RANGE = "range"
    }
}

/** The main screen's card (null while stats are off). */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun statsCardFlow(
    enabled: Flow<Boolean>,
    privateOwners: Flow<Set<String>>,
    disabled: Flow<Set<String>>,
    usage: UsageRepository,
    stats: StatsRepository,
    catalog: AppCatalog,
): Flow<StatsCard?> =
    combine(enabled.distinctUntilChanged(), usage.usage.map { it?.periodStartMillis }.distinctUntilChanged()) { on, start -> if (on) start else null }
        .flatMapLatest { start ->
            if (start == null) {
                flowOf(null)
            } else {
                combine(
                    stats.days(start - 14 * DAY_MILLIS),
                    stats.ownerDays(start - 7 * DAY_MILLIS),
                    privateOwners.distinctUntilChanged(),
                    disabled.distinctUntilChanged(),
                ) { days, rows, private, hidden ->
                    val zone = ZoneId.systemDefault()
                    val segs = segmentsByDate(rows, private, hidden) { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
                    val bars = dailyBars(days, start, 7, zone, segs)
                    StatsCard(bars, todayBlocks = bars.last().blocks, week = WeekComparison.of(days, start), looks = ownerLooks(rows.filter { it.owner !in hidden }, private, catalog, CHART_ICON_PX))
                }
            }
        }

// ---- UI ----------------------------------------------------------------------------------------

/** "4 h 12 min" / "12 min". */
@Composable
fun durationText(millis: Long): String {
    val minutes = millis / 60_000
    return if (minutes >= 60) stringResource(R.string.stats_duration_hm, minutes / 60, minutes % 60) else stringResource(R.string.stats_duration_m, minutes)
}

/** Main screen: this week as bars, the change against last week, how often something was blocked today. */
@Composable
fun StatsCardView(card: StatsCard, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val week = card.week
    Card(modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.stats_open), onClick = onOpen)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(painterResource(R.drawable.ic_bar_chart), contentDescription = null)
                Text(stringResource(R.string.stats_this_week), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(durationText(week.usedMillis), style = MaterialTheme.typography.titleMedium)
            }
            week.changePercent?.let { change ->
                Text(
                    if (change <= 0) stringResource(R.string.stats_change_less, -change) else stringResource(R.string.stats_change_more, change),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            StatsChart(card.bars, Modifier.fillMaxWidth().height(130.dp), looks = card.looks)
            StatsChartLegend()
            OwnerLegend(card.bars, card.looks)
        }
    }
}

/** Stats page: 7 days / 30 days / everything – usage and blocks, and time per rule / group. */
@Composable
fun StatsScreen(onBack: () -> Unit, vm: StatsViewModel = hiltViewModel()) {
    val page by vm.page.collectAsStateWithLifecycle()
    InfoScaffold(stringResource(R.string.stats_title), onBack) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val p = page ?: return@BoxWithConstraints
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = readableSidePadding(maxWidth, min = 16.dp), vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (range in StatsRange.entries) {
                            FilterChip(selected = p.range == range, onClick = { vm.setRange(range) }, label = { Text(stringResource(range.label)) })
                        }
                    }
                }
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(durationText(p.totalMillis), style = MaterialTheme.typography.headlineSmall)
                            Text(stringResource(R.string.stats_average, durationText(p.averageMillis)), style = MaterialTheme.typography.bodyMedium)
                            Text(pluralStringResource(R.plurals.stats_blocked, p.blocks, p.blocks), style = MaterialTheme.typography.bodyMedium)
                            StatsChart(
                                p.bars,
                                Modifier.fillMaxWidth().height(160.dp),
                                labelEvery = if (p.range == StatsRange.MONTH) 5 else if (p.bars.size > 8) (p.bars.size + 7) / 8 else 1,
                                weekly = p.range == StatsRange.ALL,
                                looks = p.looks,
                                selected = p.selection?.index,
                                onSelect = vm::select,
                            )
                            StatsChartLegend()
                            OwnerLegend(p.bars, p.looks)
                            if (p.selection == null) {
                                Text(stringResource(R.string.stats_tap_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                p.selection?.let { sel -> item(key = "selection") { SelectionCard(sel, p.range == StatsRange.ALL, p.looks, onClose = { vm.select(null) }) } }
                if (p.owners.isNotEmpty()) {
                    item { Text(stringResource(R.string.stats_by_rule), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp)) }
                    items(p.owners, key = { it.owner }) { owner -> OwnerRow(owner, p.looks[owner.owner]) }
                } else {
                    item { Text(stringResource(R.string.stats_empty), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)) }
                }
            }
        }
    }
}

/** A rule / group with its time: app icon or the letter in its color – like on the main screen (and in the bars). */
@Composable
private fun OwnerRow(owner: StatsOwnerItem, look: OwnerLook?) {
    ListItem(
        colors = clearListItemColors(),
        leadingContent = {
            val icon = look?.icon
            if (icon != null) {
                Image(icon.asImageBitmap(), contentDescription = null, modifier = Modifier.size(32.dp))
            } else {
                LetterIcon(owner.name, size = 32.dp, brandColor = look?.color?.toLong()?.and(0xFFFFFFFFL))
            }
        },
        headlineContent = { Text(owner.name) },
        supportingContent = {
            Text(
                stringResource(
                    when (owner.kind) {
                        OwnerKind.APP -> R.string.stats_kind_app
                        OwnerKind.WEBSITE -> R.string.stats_kind_website
                        OwnerKind.GROUP -> R.string.stats_kind_group
                    },
                ),
            )
        },
        trailingContent = { Text(durationText(owner.usedMillis)) },
    )
}

/** The tapped day / week: time, share, blocks and its rules / groups. */
@Composable
private fun SelectionCard(sel: StatsSelection, weekly: Boolean, looks: Map<String, OwnerLook>, onClose: () -> Unit) {
    val locale = currentLocale()
    val bar = sel.bar
    val title = if (weekly) {
        stringResource(R.string.stats_week_of, bar.date.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(locale)))
    } else {
        bar.date.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.FULL).withLocale(locale))
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.close)) }
            }
            Text(
                listOfNotNull(
                    durationText(bar.usedMillis),
                    bar.usedShare?.let { stringResource(R.string.stats_share, (it * 100).roundToInt()) },
                    pluralStringResource(R.plurals.stats_blocked, bar.blocks, bar.blocks),
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            if (sel.owners.isEmpty() && sel.privateMillis == 0L) {
                Text(stringResource(R.string.stats_empty_day), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp))
            }
            for (owner in sel.owners) OwnerRow(owner, looks[owner.owner])
            if (sel.privateMillis > 0) {
                ListItem(
                    colors = clearListItemColors(),
                    leadingContent = { Icon(painterResource(R.drawable.ic_lock), contentDescription = null, modifier = Modifier.size(32.dp).padding(4.dp)) },
                    headlineContent = { Text(stringResource(R.string.stats_legend_private)) },
                    trailingContent = { Text(durationText(sel.privateMillis)) },
                )
            }
        }
    }
}

