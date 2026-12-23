package com.yakov103.mivu.ui.today

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.runtime.compositionLocalOf
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.DiaryMeal
import com.yakov103.mivu.diary.TimeZoneSync
import com.yakov103.mivu.locale
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import java.util.TimeZone

/** The phone's zone as state, so meal times on screen change with it. */
internal val LocalDeviceZone = compositionLocalOf { ZoneId.systemDefault().id }

/** A clock time as shown and as spoken. */
internal class MealTime(val text: String, val spoken: String)

/**
 * iOS `MealClock`: a meal's clock time where it was eaten, tagged with the city only when the phone's clock would read
 * differently. A meal saved before zones were recorded keeps the phone's clock, as it always showed.
 */
internal fun mealTime(context: Context, meal: DiaryMeal, deviceZone: String): MealTime =
    mealTime(context, meal.eatenAt, meal.timeZoneID ?: deviceZone, deviceZone)

internal fun mealTime(context: Context, at: Instant, mealZone: String, deviceZone: String): MealTime {
    val time = DateFormat.getTimeFormat(context).apply { timeZone = TimeZone.getTimeZone(mealZone) }.format(Date.from(at))
    if (!TimeZoneSync.clockDiffers(mealZone, deviceZone, at)) return MealTime(time, time)
    val city = TimeZoneSync.city(mealZone, context.resources.locale)
    return MealTime("$time · $city", context.getString(R.string.meal_time_spoken, time, city))
}
