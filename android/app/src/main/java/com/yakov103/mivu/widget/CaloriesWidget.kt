package com.yakov103.mivu.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.edit
import com.yakov103.mivu.R
import com.yakov103.mivu.locale
import com.yakov103.mivu.quick.QuickAction
import com.yakov103.mivu.quick.quickIntent
import java.text.NumberFormat
import java.time.ZoneId
import kotlin.math.roundToLong
import kotlinx.serialization.json.Json

// Port of ios/MivuWidgets/CaloriesWidget.swift (home-screen families) with platform RemoteViews.

/** The home-screen widgets: Calories here and [PipWidget]. They draw the stored [WidgetSnapshot], never the diary. */
object CaloriesWidget {
    private const val PREFS = "widget"
    private const val KEY = "caloriesSnapshot"
    private const val REDRAW_REQUEST = 20
    private const val WINDOW_MS = 10 * 60_000L

    fun stored(context: Context): WidgetSnapshot? = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        ?.let { runCatching { Json.decodeFromString(WidgetSnapshot.serializer(), it) }.getOrNull() }

    /** Stores [snapshot], redraws every placed widget and books the next change. */
    fun publish(context: Context, snapshot: WidgetSnapshot) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit(commit = true) {
            putString(KEY, Json.encodeToString(WidgetSnapshot.serializer(), snapshot))
        }
        update(context)
    }

    /**
     * Draws every placed widget from the stored snapshot, and books one inexact alarm for the next change of Pip's mood or
     * of the day; that redraw books the one after it. Six to ten a day, so Pip lives while the app is closed.
     */
    internal fun update(context: Context, now: Long = System.currentTimeMillis()) {
        val widgets = AppWidgetManager.getInstance(context)
        val alarms = context.getSystemService(AlarmManager::class.java)
        val redraw = PendingIntent.getBroadcast(context, REDRAW_REQUEST, Intent(context, CaloriesWidgetProvider::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val calories = widgets.getAppWidgetIds(ComponentName(context, CaloriesWidgetProvider::class.java))
        val pip = widgets.getAppWidgetIds(ComponentName(context, PipWidgetProvider::class.java))
        if (calories.isEmpty() && pip.isEmpty()) return alarms.cancel(redraw)
        val snapshot = stored(context)
        if (calories.isNotEmpty()) widgets.updateAppWidget(calories, views(context, snapshot, now))
        if (pip.isNotEmpty()) widgets.updateAppWidget(pip, PipWidget.views(context, snapshot, now))
        // RTC, not a wakeup: a sleeping screen shows nothing, so the redraw can wait for the phone to wake.
        PipMood.nextChange(snapshot, now, ZoneId.systemDefault())?.let { alarms.setWindow(AlarmManager.RTC, it, WINDOW_MS, redraw) } ?: alarms.cancel(redraw)
    }

    /**
     * The launcher picks the largest layout that fits. Medium needs iOS's systemMedium width (329 pt): narrower, its
     * 200 dp bar and buttons would run under Pip, so a three-cell widget keeps the small layout.
     */
    fun views(context: Context, snapshot: WidgetSnapshot?, nowMillis: Long): RemoteViews = RemoteViews(mapOf(
        SizeF(110f, 110f) to small(context, snapshot, nowMillis),
        // Pip's line stands on his head, so a shorter widget leaves it out.
        SizeF(320f, 110f) to medium(context, snapshot, nowMillis, bubble = false),
        SizeF(320f, 168f) to medium(context, snapshot, nowMillis),
    ))

    internal fun small(context: Context, snapshot: WidgetSnapshot?, nowMillis: Long) =
        layout(context, R.layout.widget_calories_small, snapshot, nowMillis, barDp = 64f)

    internal fun medium(context: Context, snapshot: WidgetSnapshot?, nowMillis: Long, bubble: Boolean = true) =
        layout(context, R.layout.widget_calories_medium, snapshot, nowMillis, barDp = 200f).apply {
            showTexts(context, R.id.widget_eyebrow to R.string.today_title, R.id.widget_snap_it to R.string.shortcut_snap_it, R.id.widget_coach to R.string.shortcut_coach)
            setOnClickPendingIntent(R.id.widget_snap_it, open(context, QuickAction.SnapIt, 22))
            setOnClickPendingIntent(R.id.widget_coach, open(context, QuickAction.OpenCoach, 23))
            setViewVisibility(R.id.widget_actions, if (snapshot?.hasDiary == true) View.VISIBLE else View.GONE)
            // At large text the figure, the bar and the buttons need its line.
            setViewVisibility(R.id.widget_eyebrow, if (context.resources.configuration.fontScale > 1.3f) View.GONE else View.VISIBLE)
            setViewVisibility(R.id.widget_bubble, if (bubble && snapshot?.hasDiary == true) View.VISIBLE else View.GONE)
            showLine(context, PipMood.choose(snapshot?.at(nowMillis), nowMillis, ZoneId.systemDefault()), 12f)
        }

    private fun layout(context: Context, id: Int, stored: WidgetSnapshot?, nowMillis: Long, barDp: Float) =
        RemoteViews(context.packageName, id).apply {
            setOnClickPendingIntent(android.R.id.background, open(context, QuickAction.Today, 21))
            speakAppLanguage(context)
            showTexts(context, R.id.widget_set_target to R.string.widget_set_target)
            val snapshot = stored?.takeIf { it.hasDiary }?.at(nowMillis)
            val shown = { visible: Boolean -> if (visible) View.VISIBLE else View.GONE }
            setImageViewResource(R.id.widget_pip, PipMood.choose(snapshot, nowMillis, ZoneId.systemDefault()).pose)
            setViewVisibility(R.id.widget_setup, shown(snapshot == null))
            setViewVisibility(R.id.widget_figure, shown(snapshot != null))
            setViewVisibility(R.id.widget_bar, shown(snapshot?.target != null))
            setViewVisibility(R.id.widget_set_target, shown(snapshot != null && snapshot.target == null))
            for (id in listOf(R.id.widget_set_target, R.id.widget_setup_body)) capText(context, id, 12f)
            if (snapshot == null) return@apply
            val target = snapshot.target
            setTextViewText(R.id.widget_eaten, kcal(context, snapshot.eaten))
            setTextViewText(R.id.widget_goal, target?.let { context.getString(R.string.of_kcal, kcal(context, it)) }
                ?: context.getString(R.string.widget_kcal_recorded))
            setContentDescription(R.id.widget_figure, spokenCalories(context, snapshot))
            // As iOS, anything eaten shows at least a 6 dp sliver.
            val fraction = maxOf(snapshot.ringFraction, if (snapshot.eaten > 0) 6 / barDp.toDouble() else 0.0)
            // A launcher reuses the bar and redraws it only when its level changes, so a new language would leave it filled from the old side.
            setProgressBar(R.id.widget_bar, 1000, 0, false)
            setProgressBar(R.id.widget_bar, 1000, (fraction * 1000).roundToLong().toInt(), false)
        }

    internal fun open(context: Context, action: QuickAction, request: Int) =
        PendingIntent.getActivity(context, request, quickIntent(context, action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    // Swift `Int(value.rounded()).formatted()`: grouped whole kilocalories.
    internal fun kcal(context: Context, value: Double) = NumberFormat.getIntegerInstance(context.resources.locale).format(value.roundToLong())
}

/**
 * A launcher draws a widget in the phone's language and direction, so the ones picked for Mivu alone are set here. Pip looks
 * at the figures beside him, so he turns with the layout, as iOS `flipsForRightToLeftLayoutDirection`.
 */
internal fun RemoteViews.speakAppLanguage(context: Context) {
    val direction = context.resources.configuration.layoutDirection
    setInt(android.R.id.background, "setLayoutDirection", direction)
    setFloat(R.id.widget_pip, "setScaleX", if (direction == View.LAYOUT_DIRECTION_RTL) -1f else 1f)
    showTexts(context, R.id.widget_setup_title to R.string.widget_setup_title, R.id.widget_setup_body to R.string.widget_setup_body)
}

internal fun RemoteViews.showTexts(context: Context, vararg texts: Pair<Int, Int>) =
    texts.forEach { (view, text) -> setTextViewText(view, context.getString(text)) }

/** Pip's line in [R.id.widget_line]. */
internal fun RemoteViews.showLine(context: Context, mood: PipMood, sp: Float) {
    setTextViewText(R.id.widget_line, context.getString(mood.line))
    capText(context, R.id.widget_line, sp)
}

/** Text beside Pip grows only as far as iOS lets widget type: past this size it cannot share a fixed widget with him. */
internal fun RemoteViews.capText(context: Context, view: Int, sp: Float) =
    setTextViewTextSize(view, TypedValue.COMPLEX_UNIT_DIP, sp * minOf(context.resources.configuration.fontScale, 1.15f))

internal fun spokenCalories(context: Context, snapshot: WidgetSnapshot): String = snapshot.target
    ?.let { context.getString(R.string.widget_calories_spoken, CaloriesWidget.kcal(context, snapshot.eaten), CaloriesWidget.kcal(context, it)) }
    ?: context.getString(R.string.widget_calories_spoken_no_target, CaloriesWidget.kcal(context, snapshot.eaten))

/**
 * Every broadcast redraws both widgets: the system's own, the booked change, and a new clock or time zone, since Pip's day
 * follows the phone's clock. It reads one small preference, never the diary, so it stays quick.
 */
class CaloriesWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) = CaloriesWidget.update(context)
}

class PipWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) = CaloriesWidget.update(context)
}
