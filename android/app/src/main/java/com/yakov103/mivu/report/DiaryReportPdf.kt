package com.yakov103.mivu.report

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.View
import androidx.compose.ui.text.style.TextDirection
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.shownUnit
import com.yakov103.mivu.locale
import com.yakov103.mivu.ui.contentDirection
import java.io.ByteArrayOutputStream
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToLong

// Port of ios/Mivu/Diary/DiaryReportPDF.swift, without the Pip preview in the header until the app-icon row adds Pip art.

private const val PAGE_WIDTH = 595f
private const val PAGE_HEIGHT = 842f
private const val MARGIN = 40f
private const val WIDTH = PAGE_WIDTH - 2 * MARGIN

// Print colors stay light-mode regardless of the device appearance.
private const val INK = 0xFF142023.toInt()
private const val SECONDARY = 0xFF53646B.toInt()
private const val ACCENT = 0xFF006D75.toInt()
private const val OVER = 0xFFB33143.toInt()
private const val RULE = 0xFFD5DFE1.toInt()
private const val TILE = 0xFFEAF5F3.toInt()

/** Layout B: a one-page summary for a clinician, then every saved meal grouped by day, on A4. */
fun DiaryReport.pdf(): ByteArray {
    // Footers say "Page n of N", so a first pass counts the pages.
    val (_, pages) = render(0)
    return render(pages).first
}

private fun DiaryReport.render(total: Int): Pair<ByteArray, Int> {
    val document = PdfDocument()
    var page: PdfDocument.Page? = null
    var pages = 0
    var y = MARGIN
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val rightToLeft = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
    // Before a time and an isolated name, it keeps the times in one column whatever language the name is in.
    val pageDirection = if (rightToLeft) "\u200f" else "\u200e"
    fun canvas(): Canvas = page!!.canvas
    /** Positions are written left to right and mirrored here; the weight chart is not, since time runs left to right. */
    fun place(left: Float, width: Float) = if (rightToLeft) PAGE_WIDTH - left - width else left

    fun draw(text: String, size: Float, weight: Int, color: Int, x: Float, top: Float, width: Float, alignRight: Boolean = false, shrink: Boolean = false) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color; typeface = Typeface.create(Typeface.DEFAULT, weight, false)
        }
        // Mivu's own words shrink before they are cut: some languages need more room.
        if (shrink) paint.textSize *= (width / paint.measureText(text)).coerceIn(0.75f, 1f)
        // drawText has no line breaks; a pasted multi-line meal name reads as one line.
        val shown = directed(TextUtils.ellipsize(text.lines().joinToString(" "), paint, width, TextUtils.TruncateAt.END).toString())
        val left = place(x, width) + if (alignRight != rightToLeft) width - paint.measureText(shown) else 0f
        canvas().drawText(shown, left, top - paint.ascent(), paint)
    }
    fun rect(color: Int, left: Float, top: Float, width: Float, height: Float, radius: Float = 0f) {
        fill.color = color; fill.style = Paint.Style.FILL
        canvas().drawRoundRect(RectF(left, top, left + width, top + height), radius, radius, fill)
    }
    fun newPage() {
        page?.let(document::finishPage)
        pages += 1
        page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH.toInt(), PAGE_HEIGHT.toInt(), pages).create())
        y = MARGIN
        rect(RULE, MARGIN, PAGE_HEIGHT - 28, WIDTH, 0.5f)
        draw(resources.getString(R.string.report_footer), 8f, 400, SECONDARY, MARGIN, PAGE_HEIGHT - 24, WIDTH / 2)
        draw(resources.getString(R.string.report_page, pages, total), 8f, 400, SECONDARY, MARGIN + WIDTH / 2, PAGE_HEIGHT - 24, WIDTH / 2, alignRight = true)
    }
    fun ensure(height: Float) { if (y + height > PAGE_HEIGHT - MARGIN) newPage() }
    /** Columns after the first are right-aligned numbers of equal width. */
    fun row(cells: List<String>, first: Float, colors: Map<Int, Int> = emptyMap(), header: Boolean = false) {
        ensure(16f)
        val rest = (WIDTH - first) / (cells.size - 1)
        cells.forEachIndexed { index, cell ->
            val x = if (index == 0) MARGIN else MARGIN + first + rest * (index - 1)
            draw(cell, if (header) 8.5f else 9.5f, if (header) 600 else 400, colors[index] ?: if (header) SECONDARY else INK,
                x, y, if (index == 0) first - 6 else rest, alignRight = index != 0)
        }
        y += 16
        rect(RULE, MARGIN, y - 3, WIDTH, 0.5f)
    }

    // Summary page
    newPage()
    draw("MIVU", 9f, 900, ACCENT, MARGIN, 44f, WIDTH - 90)
    draw(resources.getString(R.string.report_title), 22f, 700, INK, MARGIN, 58f, WIDTH - 90)
    draw(resources.getString(R.string.report_subtitle, profileName, rangeTitle), 10f, 400, SECONDARY, MARGIN, 90f, WIDTH, shrink = true)
    rect(RULE, MARGIN, 116f, WIDTH, 0.75f)
    y = 136f

    val tileWidth = (WIDTH - 18) / 4
    summaryTiles.forEachIndexed { index, (title, value, detail) ->
        val left = MARGIN + index * (tileWidth + 6)
        rect(TILE, place(left, tileWidth), y, tileWidth, 58f, 8f)
        draw(title, 8.5f, 600, SECONDARY, left + 8, y + 7, tileWidth - 16, shrink = true)
        draw(value, 15f, 700, INK, left + 8, y + 20, tileWidth - 16)
        draw(detail, 8.5f, 400, SECONDARY, left + 8, y + 40, tileWidth - 16, shrink = true)
    }
    y += 70

    val trend = weights.filter { it.entry.unit == weights.first().entry.unit }
    if (trend.size > 1) {
        val low = trend.minOf { it.entry.value }
        val high = trend.maxOf { it.entry.value }
        draw(resources.getString(R.string.report_weight_trend, resources.shownUnit(trend[0].entry.unit)), 8.5f, 600, SECONDARY, MARGIN, y, WIDTH); y += 14
        rect(TILE, MARGIN, y, WIDTH, 56f, 8f)
        val plot = RectF(MARGIN + 10, y + 8, MARGIN + WIDTH - 10, y + 48)
        val start = trend[0].entry.measuredAt.toEpochMilli()
        val span = maxOf(trend.last().entry.measuredAt.toEpochMilli() - start, 1000L).toFloat()
        val path = Path()
        trend.forEachIndexed { index, weight ->
            val x = plot.left + plot.width() * (weight.entry.measuredAt.toEpochMilli() - start) / span
            val py = plot.bottom - plot.height() * (if (high == low) 0.5f else ((weight.entry.value - low) / (high - low)).toFloat())
            if (index == 0) path.moveTo(x, py) else path.lineTo(x, py)
        }
        fill.color = ACCENT; fill.style = Paint.Style.STROKE; fill.strokeWidth = 1.5f; fill.strokeJoin = Paint.Join.ROUND
        canvas().drawPath(path, fill)
        y += 68
    }

    draw(resources.getString(R.string.report_daily_totals), 12f, 600, INK, MARGIN, y, WIDTH); y += 20
    row(listOf(R.string.report_day, R.string.kcal_unit, R.string.report_target, R.string.report_protein_g, R.string.report_carbs_g,
        R.string.report_fat_g, R.string.weight).map(resources::getString), 120f, header = true)
    for (day in days) {
        row(listOf(dayTitle(resources, day.localDate), whole(resources, day.totals.kcal), whole(resources, day.target?.kcal),
            whole(resources, day.totals.protein), whole(resources, day.totals.carbs), whole(resources, day.totals.fat),
            day.weight?.let { resources.getString(R.string.amount_unit, decimal(it.value), resources.shownUnit(it.unit)) } ?: "—"), 120f,
            if (day.isOver) mapOf(1 to OVER) else emptyMap())
    }
    y += 8
    draw(resources.getString(R.string.report_red_note), 8f, 400, SECONDARY, MARGIN, y, WIDTH)

    // Meal pages
    newPage()
    draw(resources.getString(R.string.meals), 16f, 700, INK, MARGIN, y, WIDTH); y += 28
    for (day in days.filter { it.meals.isNotEmpty() }) {
        ensure(40f); y += 6
        draw(dayTitle(resources, day.localDate), 11f, 600, INK, MARGIN, y, WIDTH / 2)
        draw(resources.getString(R.string.amount_kcal, whole(resources, day.totals.kcal)), 10f, 600, if (day.isOver) OVER else ACCENT, MARGIN + WIDTH / 2, y, WIDTH / 2, alignRight = true)
        y += 20
        row(listOf(R.string.meal, R.string.kcal_unit, R.string.report_protein_g, R.string.report_carbs_g, R.string.report_fat_g)
            .map(resources::getString), 275f, header = true)
        for (meal in day.meals) {
            row(listOf(if (meal.time.isEmpty()) meal.name else "$pageDirection${meal.time}  \u2068${meal.name}\u2069", whole(resources, meal.totals.kcal),
                whole(resources, meal.totals.protein), whole(resources, meal.totals.carbs), whole(resources, meal.totals.fat)), 275f)
        }
    }
    if (days.all { it.meals.isEmpty() }) draw(resources.getString(R.string.report_no_meals), 10f, 400, SECONDARY, MARGIN, y, WIDTH)

    page?.let(document::finishPage)
    val out = ByteArrayOutputStream()
    document.writeTo(out)
    document.close()
    return out.toByteArray() to pages
}

/** Text takes its own direction, so a food name reads right inside its cell; numbers and "82.4 → 81.8" read left to right. */
private fun directed(text: String) =
    if (text.startsWith("\u200e") || text.startsWith("\u200f")) text else (if (contentDirection(text) == TextDirection.Rtl) "\u200f" else "\u200e") + text

private val DiaryReport.Day.isOver get() = (totals.kcal ?: 0.0) > (target?.kcal ?: Double.POSITIVE_INFINITY)

private val DiaryReport.summaryTiles: List<Triple<String, String, String>>
    get() {
        fun average(values: List<Double>) = if (values.isEmpty()) null else values.average()
        val logged = days.filter { it.meals.isNotEmpty() }
        val target = days.lastOrNull()?.target
        val first = weights.firstOrNull()?.entry
        val last = weights.lastOrNull()?.entry
        val change = if (first != null && last != null && weights.size > 1 && first.unit == last.unit)
            resources.getString(R.string.amount_unit,
                resources.getString(R.string.signed_figure, "${if (last.value < first.value) "−" else "+"}${decimal(abs(last.value - first.value))}"),
                resources.shownUnit(last.unit)) else "—"
        val noTarget = resources.getString(R.string.report_no_target)
        return listOf(
            Triple(resources.getString(R.string.report_avg_calories), whole(resources, average(logged.mapNotNull { it.totals.kcal })),
                target?.kcal?.let { resources.getString(R.string.target, whole(resources, it)) } ?: noTarget),
            Triple(resources.getString(R.string.report_avg_protein),
                average(logged.mapNotNull { it.totals.protein })?.let { resources.getString(R.string.amount_grams, whole(resources, it)) } ?: "—",
                target?.protein?.let { resources.getString(R.string.report_target_grams, whole(resources, it)) } ?: noTarget),
            Triple(resources.getString(R.string.report_days_logged),
                resources.getString(R.string.report_days_logged_value, logged.size, calendarDayCount),
                resources.getString(R.string.report_days_logged_detail)),
            Triple(resources.getString(R.string.weight_change_title), change,
                if (first != null && last != null) "${decimal(first.value)} → ${decimal(last.value)}"
                else resources.getString(R.string.report_no_weigh_ins)),
        )
    }

private val DiaryReport.rangeTitle: String
    get() {
        val none = resources.getString(R.string.report_no_days)
        val first = from ?: return none
        val last = through ?: return none
        return if (first == last) dayTitle(resources, first)
        else resources.getString(R.string.report_date_range, dayTitle(resources, first), dayTitle(resources, last))
    }

/** [DiaryReport.number], which the CSV keeps machine-readable, with the language's decimal sign. */
private fun DiaryReport.decimal(value: Double) = number(value).replace('.', DecimalFormatSymbols.getInstance(resources.locale).decimalSeparator)

private fun whole(resources: Resources, value: Double?) =
    value?.let { NumberFormat.getIntegerInstance(resources.locale).format(it.roundToLong()) } ?: "—"

private fun dayTitle(resources: Resources, localDate: String): String {
    val date = DiaryReport.date(localDate) ?: return localDate
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(resources.locale, "EEEMMMdyyyy"), resources.locale).format(date)
}
