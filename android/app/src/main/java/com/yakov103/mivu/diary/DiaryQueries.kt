package com.yakov103.mivu.diary

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Ports of iOS diaryWeek (DiaryDatabaseScreenQueries.swift:43), daySummary (DiaryDatabaseMealMutations.swift:238),
// dayProjection (:224), setCompleteness (:133, here setSkipped) and ProgressAnalytics.status (ProgressAnalytics.swift:70).
// Meals are read without photo bytes.

@Serializable enum class DayStatus { @SerialName("open") Open, @SerialName("closed") Closed, @SerialName("skipped") Skipped }

/** One date of a week; [days] is empty when nothing was recorded. Several days sharing a date (zones) are combined. */
data class DiaryDaySummary(
    val days: List<TrackingDay>,
    val localDate: String,
    val mealCount: Int,
    val savedMealCount: Int,
    val pendingMealCount: Int,
    val totals: NutritionTotals,
    /** Saved meals eaten on more than one clock. */
    val isTravelDay: Boolean = false,
) {
    /** The day that entries added to this date go to. */
    val day: TrackingDay? get() = days.firstOrNull()
}

data class DayDetail(
    val day: TrackingDay,
    val meals: List<DiaryMeal>,
    val workouts: List<WorkoutSession>,
    val weight: WeightEntry?,
    val goal: GoalRecord?,
) {
    /** This tracking day's own intake; a date can hold several days. */
    val totals: NutritionTotals get() = dayNutritionTotals(meals, day.completeness == DayCompleteness.complete)
}

/** Null when there are no days (iOS returns nil), so callers can tell "nothing recorded" from "skipped". */
fun dayStatus(days: List<TrackingDay>, activeDayID: UUID?, hasSavedFood: Boolean): DayStatus? = when {
    days.isEmpty() -> null
    days.all { it.completeness == DayCompleteness.untracked } -> DayStatus.Skipped // other stored values read as closed
    days.any { it.id == activeDayID } -> DayStatus.Open
    hasSavedFood -> DayStatus.Closed
    else -> DayStatus.Skipped
}

/** Every date from [from] through [through] (at most seven), as iOS rejects longer spans. */
fun DiaryDatabase.diaryWeek(from: String, through: String): List<DiaryDaySummary> = read { it.diaryWeek(from, through) }

fun DiaryDatabase.Tx.diaryWeek(from: String, through: String): List<DiaryDaySummary> {
    val dates = try {
        val span = ChronoUnit.DAYS.between(LocalDate.parse(from), LocalDate.parse(through))
        if (span !in 0..6) throw DiaryError.InvalidData("week")
        (0..span).map { LocalDate.parse(from).plusDays(it).toString() }
    } catch (_: java.time.DateTimeException) { throw DiaryError.InvalidData("week") }
    val all = days()
    return dates.map { date -> daySummary(date, all.filter { it.localDate == date }) }
}

private fun DiaryDatabase.Tx.daySummary(date: String, days: List<TrackingDay>): DiaryDaySummary {
    val byDay = days.associateWith { dayMeals(it.id) }
    val meals = byDay.values.flatten()
    val totals = dailyProgress(days, meals, emptyList(), emptyList(), date).foodTotals ?: nutritionTotals(emptyList())
    return DiaryDaySummary(days, date, meals.size, meals.count { it.revision > 0 }, meals.count { it.hasUnresolvedInput }, totals,
        byDay.any { (day, meals) -> isTravelDay(day, meals) })
}

/** iOS `DiaryViewModel.MorningRecap`: the last recorded day before the active one and that day's kcal goal. */
data class MorningRecap(val previous: DiaryDaySummary, val targetKcal: Double?)

/** The morning check-in's recap for [activeDayID]; null on a diary's first day. */
fun DiaryDatabase.morningRecap(activeDayID: UUID): MorningRecap? = read { it.morningRecap(activeDayID) }

fun DiaryDatabase.Tx.morningRecap(activeDayID: UUID): MorningRecap? {
    val active = day(activeDayID) ?: return null
    val localDate = "json_extract(CAST(payload AS TEXT), '$.localDate')"
    val date = boundedRecords("day", TrackingDay.serializer(), "$localDate < ?", listOf(active.localDate), "$localDate DESC", 1)
        .firstOrNull()?.localDate ?: return null
    // Several days can share a date (zone changes); a date has at most a handful.
    val days = boundedRecords("day", TrackingDay.serializer(), "$localDate = ?", listOf(date), "ordinal", 16)
    return MorningRecap(daySummary(date, days), effectiveGoal(date)?.targets?.kcal)
}

/** A saved meal from an earlier day, with the day it was logged to. */
data class RecentMeal(val localDate: String, val meal: DiaryMeal)

/** The newest 60 saved meals of [from] through [through], newest first (iOS `recentMeals`). */
fun DiaryDatabase.recentMeals(from: String, through: String): List<RecentMeal> = read { it.recentMeals(from, through) }

fun DiaryDatabase.Tx.recentMeals(from: String, through: String): List<RecentMeal> {
    if (!validLocalDate(from) || !validLocalDate(through)) throw DiaryError.InvalidData("date")
    val date = "json_extract(CAST(d.payload AS TEXT), '$.localDate')"
    return query("SELECT m.id, $date FROM meal m JOIN day d ON m.parent = d.id WHERE $date BETWEEN ? AND ? " +
        "AND json_extract(CAST(m.payload AS TEXT), '$.revision') > 0 " +
        "ORDER BY json_extract(CAST(m.payload AS TEXT), '$.eatenAt') DESC, m.ordinal DESC, m.id LIMIT 60", listOf(from, through)) { c ->
        buildList { while (c.moveToNext()) add(UUID.fromString(c.getString(0)) to c.getString(1)) }
    }.map { (id, day) -> RecentMeal(day, mealWithoutPhotoBytes(id) ?: throw DiaryError.NotFound) }
}

fun DiaryDatabase.dayDetail(dayID: UUID): DayDetail = read { it.dayDetail(dayID) }

fun DiaryDatabase.Tx.dayDetail(dayID: UUID): DayDetail {
    val day = trackingDay(dayID)
    return DayDetail(day, dayMealsWithCoachState(dayID).sortedBy { it.eatenAt }, dayWorkouts(dayID), dayWeight(dayID), goalOn(day.localDate, goals()))
}

fun DiaryDatabase.earliestRecordDate(): String? = read { it.earliestRecordDate() }

fun DiaryDatabase.Tx.earliestRecordDate(): String? = days().minOfOrNull { it.localDate }

/** Counting a day with food again says it was real, so Coach does not offer to skip it next time. */
internal fun DiaryDatabase.Tx.countedAgain(dayID: UUID) =
    if (dayMeals(dayID).any { it.revision > 0 }) DayCompleteness.complete else DayCompleteness.unknown

fun DiaryDatabase.setSkipped(dayID: UUID, skip: Boolean, expectedRevision: Long) {
    transaction(expectedRevision) { tx ->
        tx.putDay(tx.trackingDay(dayID).copy(completeness = if (skip) DayCompleteness.untracked else tx.countedAgain(dayID)))
    }
}

/**
 * iOS `mealProjection`'s `coachState`: each meal's newest unfinished Coach turn that names it as its pending meal, so list
 * rows can say "Thinking…" instead of "Captured". One join through the submission index, bounded by the day's meals.
 */
fun DiaryDatabase.Tx.dayMealsWithCoachState(dayID: UUID): List<DiaryMeal> {
    val states = query(
        "SELECT s.parent, json_extract(CAST(t.payload AS TEXT), '$.state') FROM submission s JOIN coach_turn t ON t.id = s.id " +
            "WHERE s.parent IN (SELECT id FROM meal WHERE parent = ?1) AND json_extract(CAST(t.payload AS TEXT), '$.pendingMealID') = s.parent " +
            "AND json_extract(CAST(t.payload AS TEXT), '$.state') != 'completed' ORDER BY t.ordinal LIMIT 200", listOf(dayID.swift),
    ) { c -> buildMap { while (c.moveToNext()) CoachTurnState.entries.firstOrNull { it.name == c.getString(1) }?.let { put(UUID.fromString(c.getString(0)), it) } } } // the newest turn wins
    return dayMeals(dayID).map { m -> m.copy(coachState = states[m.id]) }
}

/** iOS `recentFoods`: saved foods from the latest 40 meals, newest first and once per name, for one-tap manual entry. */
fun DiaryDatabase.recentFoods(limit: Int = 8): List<FoodItem> = read { tx ->
    // Item rows hold committed values only; pending analysis lives in submissions.
    tx.query("SELECT i.payload FROM item i JOIN (SELECT id, ordinal FROM meal ORDER BY ordinal DESC, id DESC LIMIT 40) m ON m.id = i.parent " +
        "ORDER BY m.ordinal DESC, m.id DESC, i.ordinal", emptyList()) { c ->
        val names = mutableSetOf<String>()
        buildList {
            while (size < limit && c.moveToNext()) {
                val item = SwiftJson.decodeFromString(FoodItem.serializer(), c.getBlob(0).decodeToString())
                val n = item.nutrition
                if (item.quantity > 0 && listOf(n.kcal, n.carbs, n.protein, n.fat).any { it != null } && names.add(item.name.trim().lowercase())) add(item)
            }
        }
    }
}
