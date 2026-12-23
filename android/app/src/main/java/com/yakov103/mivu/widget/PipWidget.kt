package com.yakov103.mivu.widget

import android.content.Context
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.yakov103.mivu.R
import com.yakov103.mivu.quick.QuickAction
import java.time.ZoneId
import kotlin.math.roundToInt

// Port of ios/MivuWidgets/PipWidget.swift.

/** Pip himself on the home screen: his mood and one line follow the day, with the calorie ring beside him. */
object PipWidget {
    fun views(context: Context, stored: WidgetSnapshot?, now: Long): RemoteViews = RemoteViews(mapOf(
        SizeF(110f, 110f) to layout(context, stored, now, pipDp = 56f),
        SizeF(150f, 150f) to layout(context, stored, now),
        // A phone's 2 × 2 is taller than iOS's square, so Pip grows into it.
        SizeF(175f, 190f) to layout(context, stored, now, pipDp = 112f),
    ))

    /** A launcher's smallest square holds a small Pip and his line, without room for the ring. */
    internal fun layout(context: Context, stored: WidgetSnapshot?, now: Long, pipDp: Float = 92f) =
        RemoteViews(context.packageName, R.layout.widget_pip).apply {
            setOnClickPendingIntent(android.R.id.background, CaloriesWidget.open(context, QuickAction.Today, 21))
            speakAppLanguage(context)
            showTexts(context, R.id.widget_kcal to R.string.widget_kcal)
            val snapshot = stored?.takeIf { it.hasDiary }?.at(now)
            val mood = PipMood.choose(snapshot, now, ZoneId.systemDefault())
            val compact = pipDp < 92f
            val shown = { visible: Boolean -> if (visible) View.VISIBLE else View.GONE }
            setImageViewResource(R.id.widget_pip, mood.pose)
            setViewLayoutHeight(R.id.widget_pip, pipDp, TypedValue.COMPLEX_UNIT_DIP)
            showLine(context, mood, if (compact) 12f else 15f) // two lines hold his longest one
            capText(context, R.id.widget_setup_body, 12f)
            setViewVisibility(R.id.widget_setup, shown(snapshot == null))
            setViewVisibility(R.id.widget_line, shown(snapshot != null))
            setViewVisibility(R.id.widget_ring, shown(!compact && snapshot?.target != null))
            setViewVisibility(R.id.widget_figure, shown(!compact && snapshot != null && snapshot.target == null))
            if (snapshot == null) return@apply
            for (id in listOf(R.id.widget_ring_eaten, R.id.widget_eaten)) setTextViewText(id, CaloriesWidget.kcal(context, snapshot.eaten))
            for (id in listOf(R.id.widget_ring, R.id.widget_figure)) setContentDescription(id, spokenCalories(context, snapshot))
            setProgressBar(R.id.widget_ring_bar, 1000, (snapshot.ringFraction * 1000).roundToInt(), false)
        }
}
