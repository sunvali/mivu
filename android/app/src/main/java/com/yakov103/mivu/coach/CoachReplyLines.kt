package com.yakov103.mivu.coach

import android.content.res.Resources
import androidx.annotation.StringRes
import com.yakov103.mivu.date
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.DayCompleteness
import com.yakov103.mivu.diary.DayReview
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.DiaryError
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.SubmissionState
import com.yakov103.mivu.diary.SwiftJson
import com.yakov103.mivu.diary.WorkoutKind
import com.yakov103.mivu.diary.WorkoutSession
import com.yakov103.mivu.diary.shownUnit
import com.yakov103.mivu.diary.swift
import com.yakov103.mivu.diary.swiftUUID
import com.yakov103.mivu.diary.trackingDay
import com.yakov103.mivu.diary.weight
import com.yakov103.mivu.diary.workout
import com.yakov103.mivu.locale
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sign
import kotlinx.serialization.Serializable

// Ports of ios/Mivu/Coach/CoachReplyLines.swift (factLine, progressLine, goalLine, dayLabel, shortDate, number) and
// DiaryDatabase.coachReceiptSummary (ios/Mivu/Diary/DiaryDatabaseQueries.swift:382-466).

/** Short app-written lines used when the model's prose cannot be shown. */
object CoachReplyLines {
    fun factLine(resources: Resources, progress: List<CoachProgress>, goals: List<GoalRecord>, workouts: List<WorkoutSession>, preferencesRead: Boolean, today: String): String {
        val sentences = progress.map { progressLine(resources, it, today) }.toMutableList()
        sentences += goals.mapNotNull { goalLine(resources, it) }
        sentences += workouts.map {
            resources.getQuantityString(when (it.kind) {
                WorkoutKind.strength -> R.plurals.coach_line_strength
                WorkoutKind.cardio -> R.plurals.coach_line_cardio
                WorkoutKind.other -> R.plurals.coach_line_other
            }, it.durationMinutes, it.durationMinutes)
        }
        if (preferencesRead) sentences += resources.getString(R.string.coach_line_preferences)
        return if (sentences.isEmpty()) resources.getString(R.string.coach_line_nothing) else sentences.take(2).joinToString(" ")
    }

    private fun progressLine(resources: Resources, progress: CoachProgress, today: String): String {
        fun number(value: Double, step: Double = 0.0) = number(value, step, resources.locale)
        val period = progress.period
        if (period != null && period.dayCount > 1) {
            val average = period.averageIntake.kcal ?: return resources.getQuantityString(R.plurals.coach_line_unfinished, period.dayCount, period.dayCount)
            val tracked = period.knownIntakeSamples.kcal
            return resources.getQuantityString(R.plurals.coach_line_period, tracked, period.dayCount, number(average, 10.0), tracked)
        }
        val daily = progress.daily
        val label = if (daily.localDate == today) resources.getString(R.string.today_title) else resources.date(daily.localDate)
        val eaten = daily.foodTotals?.kcal?.takeIf { it > 0 } ?: return resources.getString(R.string.coach_line_no_food, resources.date(daily.localDate))
        // Each clause wraps the line so far, so a translation can reorder it.
        var line = daily.goal?.targets?.kcal?.let { resources.getString(R.string.coach_line_eaten_goal, label, number(eaten, 1.0), number(it)) }
            ?: resources.getString(R.string.coach_line_eaten, label, number(eaten, 1.0))
        daily.remainingFromRecorded.kcal?.let {
            line = resources.getString(if (it >= 0) R.string.coach_line_left else R.string.coach_line_over, line, number(abs(it), 10.0))
        }
        progress.weight.currentSevenDayAverageKg?.let { line = resources.getString(R.string.coach_line_weight, line, number(it)) }
        return "$line."
    }

    private fun goalLine(resources: Resources, goal: GoalRecord): String? {
        val kcal = number(goal.targets.kcal ?: return null, locale = resources.locale)
        return goal.targets.protein?.let { resources.getString(R.string.coach_line_goal_protein, kcal, number(it, locale = resources.locale)) }
            ?: resources.getString(R.string.coach_line_goal, kcal)
    }

    /**
     * "today", "yesterday" or a short date such as "Oct 17"; the year appears only when it differs. [title] gives the
     * heading form ("Today"); a language without letter case can make both forms the same.
     */
    fun dayLabel(resources: Resources, localDate: String, today: String, title: Boolean = false): String {
        if (localDate == today) return resources.getString(if (title) R.string.today_title else R.string.today_plain)
        val day = date(localDate) ?: return localDate
        val now = date(today) ?: return localDate
        if (ChronoUnit.DAYS.between(day, now) == 1L) return resources.getString(if (title) R.string.yesterday_title else R.string.yesterday_plain)
        return format(resources, day, if (localDate.take(4) == today.take(4)) R.string.date_month_day else R.string.date_month_day_year)
    }

    /** iOS `dayTitle`: "Today", "Yesterday" or a short date, relative to today in the profile's [zone]. */
    fun dayTitle(resources: Resources, localDate: String, zone: String): String =
        dayLabel(resources, localDate, LocalDate.now(ZoneId.of(zone)).toString(), title = true)

    fun shortDate(resources: Resources, localDate: String): String =
        date(localDate)?.let { format(resources, it, R.string.date_month_day) } ?: localDate

    private fun format(resources: Resources, day: LocalDate, @StringRes pattern: Int) =
        day.format(DateTimeFormatter.ofPattern(resources.getString(pattern), resources.locale))

    private fun date(localDate: String) = runCatching { LocalDate.parse(localDate) }.getOrNull()

    /** At most one fraction digit, grouped as [locale] writes it; [step] rounds half away from zero first, like Swift `rounded()`. */
    fun number(value: Double, step: Double = 0.0, locale: Locale): String {
        val shown = if (step > 0) swiftRounded(value / step) * step else value
        return NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1; roundingMode = RoundingMode.HALF_EVEN }.format(shown)
    }
}

internal fun swiftRounded(value: Double) = sign(value) * floor(abs(value) + 0.5)

@Serializable private data class DeletedPhoto(val id: String)

/** iOS `coachReceiptSummary`: one short sentence per committed receipt of [turnID], from the diary as it is now. */
fun DiaryDatabase.coachCommittedSummary(turnID: UUID, resources: Resources): String = read { tx ->
    fun text(@StringRes id: Int, vararg args: Any) = resources.getString(id, *args)
    val turn = tx.coachTurnWithoutPhotos(turnID) ?: throw DiaryError.NotFound
    val summaries = mutableListOf<String>()
    var skipsTold = false
    val digits = NumberFormat.getNumberInstance(resources.locale).apply { isGroupingUsed = false; maximumFractionDigits = 340 }
    fun number(value: Double) = digits.format(BigDecimal(value.toString()))
    fun known(items: List<FoodItem>) = swiftRounded(items.mapNotNull { it.nutrition.kcal }.sum()).toInt()
    for (receipt in turn.receipts) {
        val facts = coachCommittedReceipt(receipt)
        val undo = receipt.operationKey.indexOf("/undo/")
        if (undo >= 0) {
            // An undone log has no meal left, so its names come from the original receipt.
            val key = receipt.operationKey.substring(undo + "/undo/".length)
            if (DayReview.turnID(key) != null) { summaries += text(R.string.receipt_undone_days); continue }
            val names = if (receipt.mealID != null) tx.mealWithoutPhotoBytes(receipt.mealID)?.items?.map { it.name }.orEmpty()
            else swiftUUID(key.take(36))?.let { tx.coachTurnWithoutPhotos(it) }?.receipts?.firstOrNull { it.operationKey == key }
                ?.let { coachCommittedReceipt(it).items.map { item -> item.name } }.orEmpty()
            val list = names.joinToString(", ")
            summaries += if (names.isEmpty()) text(if (receipt.mealID == null) R.string.receipt_removed_that else R.string.receipt_undid_that)
            else text(if (receipt.mealID == null) R.string.receipt_removed else R.string.receipt_undid, list)
            continue
        }
        val key = receipt.operationKey
        when {
            receipt.mealID != null -> {
                val meal = tx.mealWithoutPhotoBytes(receipt.mealID)
                if (meal == null) { summaries += text(R.string.receipt_meal_deleted); continue }
                val state = meal.submissions.lastOrNull()?.state ?: SubmissionState.saved
                val proposalItems = meal.submissions.filter { it.state == SubmissionState.awaitingReview }.flatMap { it.proposal?.items.orEmpty() }
                if (receipt.itemID != null && (meal.items + proposalItems).none { it.id == receipt.itemID }) {
                    val removed = if ("/delete_item/" in key) tx.coachUndo(key)?.before?.firstOrNull { it.id == receipt.itemID }?.name else null
                    summaries += removed?.let { text(R.string.receipt_removed, it) } ?: text(R.string.receipt_item_deleted)
                    continue
                }
                summaries += when {
                    receipt.itemID != null && facts.items.isNotEmpty() -> {
                        if (state == SubmissionState.awaitingReview) text(R.string.receipt_estimate_ready)
                        else {
                            // An edit's receipt holds the whole meal; only the food that changed is named.
                            val changed = facts.items.filter { it.itemID == receipt.itemID }
                            val old = tx.coachUndo(key)?.before?.firstOrNull { it.id == receipt.itemID }
                            val item = changed.firstOrNull()
                            val before = old?.nutrition?.kcal
                            val now = item?.nutrition?.kcal
                            if (item != null && old != null && old.quantity == item.quantity && old.unit == item.unit &&
                                before != null && now != null && before != now) {
                                text(R.string.receipt_scaled_from, item.name, swiftRounded(before).toInt().toString(), swiftRounded(now).toInt().toString())
                            } else {
                                text(R.string.receipt_updated, (changed.ifEmpty { facts.items }).joinToString(", ") {
                                    text(R.string.receipt_updated_item, it.name, number(it.quantity), resources.shownUnit(it.unit, it.quantity))
                                })
                            }
                        }
                    }
                    "/scale_meal/" in key && state != SubmissionState.awaitingReview -> {
                        val before = tx.coachUndo(key)?.before?.let { known(it).toString() }
                        val names = meal.items.joinToString(", ") { it.name }
                        val now = known(meal.items).toString()
                        val unknown = meal.items.filter { it.nutrition.kcal == null }.map { it.name }
                        val update = before?.let { text(R.string.receipt_scaled_from, names, it, now) } ?: text(R.string.receipt_scaled, names, now)
                        if (unknown.isEmpty()) update
                        else update + " " + text(if (unknown.size == 1) R.string.receipt_uncounted_one else R.string.receipt_uncounted, unknown.joinToString(", "))
                    }
                    "/retry_meal/" in key -> text(R.string.receipt_retrying)
                    "/move_meal/" in key -> text(R.string.receipt_moved, CoachReplyLines.shortDate(resources, tx.trackingDay(meal.dayID).localDate))
                    "/attach_photos/" in key -> if (meal.photos.size == 1) text(R.string.receipt_photo_added)
                        else resources.getQuantityString(R.plurals.receipt_photos_added, meal.photos.size, meal.photos.size)
                    "/delete_photo/" in key -> {
                        val deleted = runCatching { SwiftJson.decodeFromString(DeletedPhoto.serializer(), receipt.resultJSON) }.getOrNull()
                            ?.let { swiftUUID(it.id) }
                        if (deleted != null && meal.photos.none { it.id == deleted }) text(R.string.receipt_photo_removed) else text(R.string.receipt_photo_check)
                    }
                    state == SubmissionState.awaitingReview -> text(R.string.receipt_estimate_ready)
                    else -> {
                        val calories = facts.items.map { it.nutrition?.kcal }
                        val total = if (calories.isEmpty() || null in calories) null else calories.sumOf { it!! }
                        total?.let { text(R.string.receipt_saved_about, number(swiftRounded(it / 10) * 10)) } ?: text(R.string.receipt_saved)
                    }
                }
            }
            receipt.weightID != null -> summaries += try {
                tx.weight(receipt.weightID)
                if (facts.weightValue != null && facts.weightUnit != null) text(R.string.receipt_weight_saved_value, number(facts.weightValue), resources.shownUnit(facts.weightUnit))
                else text(R.string.receipt_weight_saved)
            } catch (_: DiaryError.NotFound) { text(R.string.receipt_weight_deleted) }
            receipt.workoutID != null -> summaries += try {
                tx.workout(receipt.workoutID)
                val saved = when (facts.workoutKind) {
                    WorkoutKind.strength.name -> R.plurals.receipt_workout_strength
                    WorkoutKind.cardio.name -> R.plurals.receipt_workout_cardio
                    WorkoutKind.other.name -> R.plurals.receipt_workout_other
                    else -> null
                }
                if (saved != null && facts.workoutMinutes != null) resources.getQuantityString(saved, facts.workoutMinutes, facts.workoutMinutes)
                else text(R.string.receipt_workout_saved)
            } catch (_: DiaryError.NotFound) { text(R.string.receipt_workout_deleted) }
            receipt.goalID != null -> {
                if (tx.boundedRecords("goal", GoalRecord.serializer(), "id = ?", listOf(receipt.goalID.swift), "ordinal", 1).isEmpty()) throw DiaryError.NotFound
                summaries += text(R.string.receipt_goals)
            }
            receipt.destination != null -> summaries += text(R.string.receipt_settings)
            "/update_preferences" in key -> summaries += text(R.string.receipt_preferences)
            "/skip_days/" in key -> {
                // Two periods in one message share one card, so one sentence covers both.
                if (skipsTold) continue
                skipsTold = true
                val count = turn.dayReview?.outcome?.skipped?.size ?: 0
                summaries += if (count == 0) text(R.string.receipt_no_days) else resources.getQuantityString(R.plurals.receipt_days_skipped, count, count)
            }
            receipt.dayID != null -> {
                val day = tx.trackingDay(receipt.dayID)
                summaries += text(if (day.completeness == DayCompleteness.untracked) R.string.receipt_marked_skipped else R.string.receipt_marked_counted,
                    CoachReplyLines.shortDate(resources, day.localDate))
            }
        }
    }
    // Each line is one short sentence; cards do not show every operation's facts, so keep them all.
    summaries.joinToString(" ")
}
