/*
 * Lares – blocks distracting apps and websites; loosening needs a guardian code.
 * Copyright (C) 2026 Lares contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package de.lares_app.ui

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withClip
import de.lares_app.R
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** Colors (ARGB) of the stats chart. */
data class ChartColors(
    /** A bar without split (or the "other" part). */
    val bar: Int,
    /** Outline of the highlighted bar (today / this week). */
    val barHighlighted: Int,
    val line: Int,
    val guide: Int,
    val text: Int,
    /** Private rules / groups (no name, no icon). */
    val private: Int = guide,
)

/**
 * The stats chart – drawn the same way in the app (Compose canvas) and in the widget (bitmap):
 * bars = share of the allowed time used, split into the rules / groups behind it (their colors,
 * with the app icon or first letter where there's room); a line with dots = how often something was
 * blocked. Left axis: percent of the allowed time (dashed line at 100 %); right axis: times blocked.
 */
object StatsChartRenderer {
    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        bars: List<ChartBar>,
        labels: List<String>,
        colors: ChartColors,
        density: Float,
        looks: Map<String, OwnerLook> = emptyMap(),
        percent: (Int) -> String = { "$it %" },
    ) {
        if (bars.isEmpty() || width <= 0 || height <= 0) return
        val textSize = 10f * density
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.text
            this.textSize = textSize
        }
        val (shareTicks, blockTicks) = ticks(bars)
        val maxShare = max(1f, bars.maxOf { it.shownShare ?: 0f })
        val maxBlocks = blockTicks.last()
        val (plotLeft, plotW) = horizontal(text, width, density, shareTicks, blockTicks, percent)
        val leftPad = plotLeft
        val labelArea = textSize * 1.7f
        val top = textSize * 0.7f
        val plotH = (height - labelArea - top).coerceAtLeast(1f)
        val bottom = top + plotH
        val slot = plotW / bars.size
        fun yShare(share: Float) = bottom - share / maxShare * plotH
        fun yBlocks(blocks: Int) = bottom - blocks.toFloat() / maxBlocks * plotH

        // Grid and left axis.
        val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.guide
            strokeWidth = 1f * density
            style = Paint.Style.STROKE
        }
        val dashed = Paint(grid).apply { pathEffect = DashPathEffect(floatArrayOf(4f * density, 3f * density), 0f) }
        text.textAlign = Paint.Align.RIGHT
        for (t in shareTicks) {
            val y = yShare(t)
            if (t == 1f) canvas.drawLine(plotLeft, y, plotLeft + plotW, y, dashed)
            canvas.drawText(percent((t * 100).roundToInt()), leftPad - 3f * density, y + textSize * 0.35f, text)
        }
        canvas.drawLine(plotLeft, bottom, plotLeft + plotW, bottom, grid)
        // Right axis (times blocked), in the line's color.
        val lineText = Paint(text).apply {
            color = colors.line
            textAlign = Paint.Align.LEFT
        }
        for (t in blockTicks) canvas.drawText(t.toString(), plotLeft + plotW + 3f * density, yBlocks(t) + textSize * 0.35f, lineText)

        // Bars, split into their rules / groups.
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val letter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val barW = slot * 0.62f
        val iconSize = minOf(barW * 0.8f, 16f * density)
        bars.forEachIndexed { i, bar ->
            val share = bar.shownShare ?: 0f
            val h = (share / maxShare * plotH).coerceAtLeast(if (share > 0f) 2f * density else 0f)
            if (h <= 0f) return@forEachIndexed
            val left = plotLeft + i * slot + (slot - barW) / 2
            val total = bar.segments.sumOf { it.millis }.takeIf { it > 0 }
            canvas.withClip(left, bottom - h, left + barW, bottom) {
                if (total == null) {
                    fill.color = colors.bar
                    canvas.drawRect(left, bottom - h, left + barW, bottom, fill)
                } else {
                    var y = bottom
                    for (segment in bar.segments) {
                        val segH = h * segment.millis / total
                        val look = looks[segment.key]
                        fill.color = when (segment.key) {
                            ChartSegment.PRIVATE -> colors.private
                            ChartSegment.OTHER -> colors.bar
                            else -> look?.color ?: colors.bar
                        }
                        canvas.drawRect(left, y - segH, left + barW, y, fill)
                        // The app icon (or the first letter) where the part is big enough.
                        if (look != null && segH >= iconSize + 2f * density && barW >= iconSize) {
                            val cx = left + barW / 2
                            val cy = y - segH / 2
                            val icon = look.icon
                            if (icon != null) {
                                canvas.drawBitmap(icon, null, android.graphics.RectF(cx - iconSize / 2, cy - iconSize / 2, cx + iconSize / 2, cy + iconSize / 2), null)
                            } else {
                                letter.textSize = iconSize * 0.75f
                                canvas.drawText(look.letter, cx, cy + letter.textSize * 0.35f, letter)
                            }
                        }
                        y -= segH
                    }
                }
            }
            if (bar.highlighted) {
                val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = colors.barHighlighted
                    style = Paint.Style.STROKE
                    strokeWidth = 1.5f * density
                }
                canvas.drawRect(left, bottom - h, left + barW, bottom, outline)
            }
        }

        // Line: times blocked.
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.line
            strokeWidth = 2f * density
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
        }
        val dots = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.line }
        val path = Path()
        bars.forEachIndexed { i, bar ->
            val x = plotLeft + i * slot + slot / 2
            if (i == 0) path.moveTo(x, yBlocks(bar.blocks)) else path.lineTo(x, yBlocks(bar.blocks))
        }
        if (bars.size > 1) canvas.drawPath(path, line)
        val dotRadius = if (bars.size > 14) 2f * density else 3f * density
        bars.forEachIndexed { i, bar -> canvas.drawCircle(plotLeft + i * slot + slot / 2, yBlocks(bar.blocks), dotRadius, dots) }

        // Day / date labels.
        text.textAlign = Paint.Align.CENTER
        labels.forEachIndexed { i, label ->
            if (label.isEmpty()) return@forEachIndexed
            text.isFakeBoldText = bars.getOrNull(i)?.highlighted == true
            canvas.drawText(label, plotLeft + i * slot + slot / 2, height - textSize * 0.3f, text)
        }
    }

    /** The bar under [x] (anywhere in its column), or null outside the bars. */
    fun barAt(x: Float, width: Float, bars: List<ChartBar>, density: Float, percent: (Int) -> String = { "$it %" }): Int? {
        if (bars.isEmpty()) return null
        val text = Paint().apply { textSize = 10f * density }
        val (shareTicks, blockTicks) = ticks(bars)
        val (plotLeft, plotW) = horizontal(text, width, density, shareTicks, blockTicks, percent)
        val i = ((x - plotLeft) / (plotW / bars.size)).toInt()
        return i.takeIf { x >= plotLeft && it in bars.indices }
    }

    /** Axis labels: percent left (0, 50, 100 % and the top if a bar is higher), times blocked right. */
    private fun ticks(bars: List<ChartBar>): Pair<List<Float>, List<Int>> {
        val maxShare = max(1f, bars.maxOf { it.shownShare ?: 0f })
        val maxBlocks = max(1, bars.maxOf { it.blocks })
        val shareTicks = buildList {
            add(0f)
            add(0.5f)
            add(1f)
            if (maxShare > 1.15f) add(maxShare)
        }
        val blockTicks = if (maxBlocks >= 4) listOf(0, maxBlocks / 2, maxBlocks) else listOf(0, maxBlocks)
        return shareTicks to blockTicks
    }

    /** Left edge and width of the plot (between the two axes' labels). */
    private fun horizontal(text: Paint, width: Float, density: Float, shareTicks: List<Float>, blockTicks: List<Int>, percent: (Int) -> String): Pair<Float, Float> {
        val leftPad = shareTicks.maxOf { text.measureText(percent((it * 100).roundToInt())) } + 4f * density
        val rightPad = blockTicks.maxOf { text.measureText(it.toString()) } + 4f * density
        return leftPad to (width - leftPad - rightPad).coerceAtLeast(1f)
    }

    /** Weekday letters for daily bars, short dates for weekly ones; only every [every]-th (from the newest). */
    fun labels(bars: List<ChartBar>, weekly: Boolean, every: Int, locale: Locale): List<String> {
        val dates = DateTimeFormatter.ofPattern("d.M.", locale)
        return bars.mapIndexed { i, bar ->
            if ((bars.size - 1 - i) % every != 0) "" else if (weekly) bar.date.format(dates) else bar.date.dayOfWeek.getDisplayName(TextStyle.NARROW, locale)
        }
    }
}

/** The stats chart in the app, with a description for TalkBack. */
@Composable
fun StatsChart(
    bars: List<ChartBar>,
    modifier: Modifier = Modifier,
    labelEvery: Int = 1,
    weekly: Boolean = false,
    looks: Map<String, OwnerLook> = emptyMap(),
    /** Tapping a bar selects it (outlined instead of today); null: not tappable. */
    selected: Int? = null,
    onSelect: ((Int?) -> Unit)? = null,
) {
    val locale = currentLocale()
    val density = LocalDensity.current.density
    val colors = ChartColors(
        bar = MaterialTheme.colorScheme.primaryContainer.toArgb(),
        barHighlighted = MaterialTheme.colorScheme.onSurface.toArgb(),
        line = MaterialTheme.colorScheme.tertiary.toArgb(),
        guide = MaterialTheme.colorScheme.outline.toArgb(),
        text = MaterialTheme.colorScheme.onSurfaceVariant.toArgb(),
        private = MaterialTheme.colorScheme.outlineVariant.toArgb(),
    )
    val percentFormat = stringResource(R.string.stats_axis_percent)
    val shown = if (selected != null) bars.mapIndexed { i, b -> b.copy(highlighted = i == selected) } else bars
    val labels = StatsChartRenderer.labels(shown, weekly, labelEvery, locale)
    val description = chartDescription(bars, weekly)
    val tap = if (onSelect != null) {
        Modifier.pointerInput(bars, selected) {
            detectTapGestures { offset ->
                val i = StatsChartRenderer.barAt(offset.x, size.width.toFloat(), bars, density) { p -> percentFormat.format(p) }
                onSelect(if (i == selected) null else i) // tapping the selected bar again clears it
            }
        }
    } else {
        Modifier
    }
    ComposeCanvas(modifier.then(tap).semantics { contentDescription = description }) {
        drawIntoCanvas {
            StatsChartRenderer.draw(it.nativeCanvas, size.width, size.height, shown, labels, colors, density, looks) { p -> percentFormat.format(p) }
        }
    }
}

/** "Bars: share of the allowed time used · line: times blocked". */
@Composable
fun StatsChartLegend() {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.primary))
            Text(stringResource(R.string.stats_legend_used), style = MaterialTheme.typography.labelSmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(12.dp).height(2.dp).background(MaterialTheme.colorScheme.tertiary))
            Box(Modifier.size(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiary))
            Text(stringResource(R.string.stats_legend_blocked), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun chartDescription(bars: List<ChartBar>, weekly: Boolean): String {
    val locale = currentLocale()
    val dateFormat = DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(locale)
    val parts = bars.map { bar ->
        val day = if (weekly) bar.date.format(dateFormat) else bar.date.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
        val share = bar.shownShare?.let { stringResource(R.string.stats_share, (it * 100).roundToInt()) } ?: durationText(bar.usedMillis)
        "$day: $share, " + pluralStringResource(R.plurals.stats_blocked, bar.blocks, bar.blocks)
    }
    return parts.joinToString("; ")
}

/** Which color is which rule / group in the split bars (most time first), plus "other" / "private". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OwnerLegend(bars: List<ChartBar>, looks: Map<String, OwnerLook>) {
    val totals = bars.flatMap { it.segments }.groupBy { it.key }.mapValues { (_, s) -> s.sumOf { it.millis } }.entries.sortedByDescending { it.value }
    if (totals.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for ((key, _) in totals) {
            val look = looks[key]
            val (color, name) = when (key) {
                ChartSegment.OTHER -> MaterialTheme.colorScheme.primaryContainer to stringResource(R.string.stats_legend_other)
                ChartSegment.PRIVATE -> MaterialTheme.colorScheme.outlineVariant to stringResource(R.string.stats_legend_private)
                else -> androidx.compose.ui.graphics.Color(look?.color ?: 0xFF888888.toInt()) to (look?.name ?: "?")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(color))
                Text(name, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

