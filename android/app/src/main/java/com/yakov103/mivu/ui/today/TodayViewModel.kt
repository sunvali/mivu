package com.yakov103.mivu.ui.today

import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.channels.BufferOverflow
import android.content.SharedPreferences
import android.text.format.DateFormat
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yakov103.mivu.coach.coachProgress
import com.yakov103.mivu.day.greeting
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.DiaryError
import com.yakov103.mivu.diary.MorningRecap
import com.yakov103.mivu.diary.morningRecap
import com.yakov103.mivu.diary.recordWeight
import com.yakov103.mivu.pip.CompanionContext
import com.yakov103.mivu.pip.CompanionEvent
import com.yakov103.mivu.pip.CompanionLastActive
import com.yakov103.mivu.pip.CompanionOutput
import com.yakov103.mivu.pip.CompanionPose
import com.yakov103.mivu.pip.CompanionPresentation
import com.yakov103.mivu.pip.CompanionSurface
import com.yakov103.mivu.pip.CompanionTouch
import com.yakov103.mivu.pip.MotionPolicy.Playback
import com.yakov103.mivu.progress.PipNotice
import com.yakov103.mivu.progress.PipObservations
import com.yakov103.mivu.progress.WeeklyLetter
import com.yakov103.mivu.diary.DiaryMeal
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.PortionValues
import com.yakov103.mivu.diary.Portions
import com.yakov103.mivu.diary.TrackingPlan
import com.yakov103.mivu.diary.TrackingDay
import com.yakov103.mivu.diary.WeightEntry
import com.yakov103.mivu.diary.WorkoutSession
import com.yakov103.mivu.diary.dailyProgress
import com.yakov103.mivu.diary.diaryDateLabel
import com.yakov103.mivu.diary.deleteMeal
import com.yakov103.mivu.diary.deleteWorkout
import com.yakov103.mivu.diary.hasUnresolvedInput
import com.yakov103.mivu.diary.moveMeal
import com.yakov103.mivu.diary.wakingDayTitle
import com.yakov103.mivu.diary.dayMealsWithCoachState
import com.yakov103.mivu.diary.nutritionTotals
import com.yakov103.mivu.diary.startDay
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import android.content.res.Resources
import androidx.annotation.StringRes
import com.yakov103.mivu.R
import com.yakov103.mivu.locale
import com.yakov103.mivu.diary.shownUnit

/** iOS `todayGoal`: the kcal target, what is left, and the progress bar's fraction and spoken value. */
data class GoalSummary(
    val target: String,
    val remaining: String?,
    val progress: Float?,
    val progressValue: String?,
    val exerciseAdjusted: String?,
    /** The part of [exerciseAdjusted] from Health Connect workouts; null when none. */
    val healthKcal: String? = null,
    /** Workouts in [exerciseAdjusted] whose calories are unknown; they add nothing. */
    val withoutCalories: Int = 0,
    /** Diary workouts that an imported one already covers, each with the one that counts instead. */
    val overlaps: List<Pair<WorkoutSession, WorkoutSession>> = emptyList(),
)

/** Today's read model, formatted as iOS `TodayView` shows it. A null number is shown as "—". */
data class TodayUiState(
    val displayDate: String,
    val activeDayID: UUID?,
    val kcal: String?,
    val protein: String?,
    val carbs: String?,
    val fat: String?,
    val unknownNote: Boolean,
    val goal: GoalSummary?,
    val meals: List<DiaryMeal>,
    val sampleMode: Boolean,
    val savedReceipt: UUID?,
    val lateReceipt: LateReceipt? = null,
    /** The day's morning weight, as "72.5 kg"; null when none is logged. */
    val weight: String? = null,
    /** A goal is in effect, even one without a kcal target: Today offers "Edit goals" instead of "Set a goal". */
    val hasGoal: Boolean = false,
    /** The day's plan when its goal counts in portions, and what its saved meals used. */
    val plan: TrackingPlan? = null,
    val portions: PortionValues? = null,
    /** The morning check-in, on Today and as Coach's weigh-in bubble; null once hidden. */
    val morning: MorningState? = null,
    /** What Pip noticed, until its offer is used or the day's first meal is captured. */
    val notice: PipNotice? = null,
    /** Pip's unread letter, while the morning card carries it instead of [notice]. */
    val letter: WeeklyLetter? = null,
) {
    val hasDay get() = activeDayID != null
}

/** iOS Today's late-meal receipt: "Added to Fri, Oct 23", and "Move to Sat, Oct 24" while that date is still today. */
data class LateReceipt(val added: String, val moveTo: String?)

/**
 * iOS MorningCheckInCard's inputs, shown after a new waking day starts until its first meal or until hidden for [dayID].
 * [recap] is null when the previous day had no meals; [asking] while today has no weight and it was not skipped.
 */
data class MorningState(
    val dayID: UUID,
    @StringRes val greeting: Int,
    val recap: MorningRecap?,
    val todayWeight: WeightEntry?,
    val asking: Boolean,
    val trendKg: Double?,
    val lastKg: Double?,
    /** The open day's date, so the recap can say "Yesterday". */
    val localDate: String,
)

/** iOS @AppStorage keys, shared by Today and Coach. */
object MorningKeys {
    const val DISMISSED = "morningCardDismissedDay"
    const val SKIPPED = "morningWeightSkippedDay"
    const val UNIT = "weightUnit"
}

internal const val KG_PER_LB = 0.45359237

private class TodayData(
    val day: TrackingDay?, val meals: List<DiaryMeal>, val goals: List<GoalRecord>, val workouts: List<WorkoutSession>, val weight: WeightEntry?,
    val morning: MorningState? = null, val notice: PipNotice? = null, val letter: WeeklyLetter? = null, val zone: String? = null,
)

class TodayViewModel(
    private val repository: DiaryRepository, val profileID: UUID, sampleMode: Boolean,
    private val pip: PipObservations = PipObservations(repository, profileID),
) : ViewModel() {
    private val resources get() = repository.context.resources
    private val _saves = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** A meal was saved by the person (composer, manual entry, Coach send): the moment a rating may be asked for. */
    val saves: SharedFlow<Unit> = _saves.asSharedFlow()

    private val receipt = MutableStateFlow<UUID?>(null)
    private val retries = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val _loadFailed = MutableStateFlow(false)

    /** The last read failed. [state] keeps the last good read, or stays null when there was none. */
    val loadFailed: StateFlow<Boolean> = _loadFailed

    private val preferences = repository.preferences
    private val _weightUnit = MutableStateFlow(preferences.getString(MorningKeys.UNIT, null) ?: "kg")

    /** The check-in's weight unit, "kg" or "lb"; weights are saved in kilograms. */
    val weightUnit: StateFlow<String> = _weightUnit.asStateFlow()

    /** Dismissal, skip and unit live in preferences, so Today and Coach follow each other. */
    private val preferenceChanges = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (key == MorningKeys.UNIT) _weightUnit.value = prefs.getString(key, null) ?: "kg"
            if (key == MorningKeys.DISMISSED || key == MorningKeys.SKIPPED) trySend(Unit)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    val state: StateFlow<TodayUiState?> = combine(
        merge(repository.changes, retries, preferenceChanges, pip.changes).onStart { emit(Unit) }.mapNotNull {
            try { load().also { _loadFailed.value = false } } catch (_: Exception) { _loadFailed.value = true; null }
        }.flowOn(Dispatchers.IO),
        receipt,
    ) { data, saved ->
        // Coach and Diary own other days' receipts; Today shows one only while its meal is on this day.
        todayUiState(resources, data.day, data.meals, data.goals, data.workouts, sampleMode, saved?.takeIf { id -> data.meals.any { it.id == id } },
            DateFormat.getBestDateTimePattern(resources.locale, "EEEEMMMMd"), Instant.now(), data.weight, data.zone)
            .copy(morning = data.morning, notice = data.notice, letter = data.letter)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Reads the day again after a failed read. */
    fun retry() { retries.tryEmit(Unit) }

    /**
     * The "Saved on this phone" receipt after a capture screen saves [mealID], with Pip's saved nod. As iOS
     * `noteFirstMealOfDay`, the refreshed day decides the first-meal moment: the active day's only meal, with one submission.
     */
    fun showReceipt(mealID: UUID) {
        receipt.value = mealID
        _saves.tryEmit(Unit)
        receive(CompanionEvent.Kind.Saved, mealID)
        viewModelScope.launch {
            val day = withTimeoutOrNull(2_000) { state.first { s -> s?.meals?.any { it.id == mealID } == true } } ?: return@launch
            val meal = day.meals.first { it.id == mealID }
            if (day.meals.map { it.id } == listOf(mealID) && meal.dayID == day.activeDayID && meal.submissions.size == 1) {
                receive(CompanionEvent.Kind.FirstMealToday, mealID)
            }
        }
    }

    // Today's Pip, a port of iOS TodayView's presentation: the view model outlives covering screens, so a capture's saved
    // moment waits for Today's return and closing the composer does not greet again.
    private val lastActive = CompanionLastActive(preferences)
    private val presentation = CompanionPresentation(System::currentTimeMillis).apply { attach(profileID, lastActive.at(profileID)) }
    private var playback = Playback.Hidden
    private var deadline: Job? = null
    private val _companion = MutableStateFlow(CompanionOutput(CompanionPose.Resting, Playback.Hidden, null))

    /** Pip's pose on Today. Today has nothing typing, processing or failing. */
    val companion: StateFlow<CompanionOutput> = _companion.asStateFlow()

    /** Where Pip may move: the motion policy, and Hidden while less than half of Pip is on screen. */
    fun reportPlayback(playback: Playback) {
        if (this.playback == playback) return
        this.playback = playback
        resolveCompanion()
    }

    /** False when the touch cannot start a reaction: the caller only twitches an ear. */
    fun touchPip(kind: CompanionTouch): Boolean = presentation.touch(kind).also { if (it) resolveCompanion() }

    /** Leaving the app records when, for a later welcome back, and forgets every reaction so the return greets afresh. */
    fun enterBackground() {
        lastActive.record(profileID, System.currentTimeMillis())
        presentation.enterBackground()
        resolveCompanion()
    }

    fun enterForeground() {
        presentation.attach(profileID, lastActive.at(profileID))
        resolveCompanion()
    }

    /** Meal detail opened from Today accepted [submissionID]'s review. */
    fun receiveReviewed(submissionID: UUID) = receive(CompanionEvent.Kind.Reviewed, submissionID)

    private fun receive(kind: CompanionEvent.Kind, operationID: UUID) {
        presentation.receive(CompanionEvent(profileID, operationID, kind, System.currentTimeMillis()))
        resolveCompanion()
    }

    private fun resolveCompanion() {
        val output = presentation.resolve(CompanionContext(CompanionSurface.Today, isTyping = false, isProcessing = false,
            needsRecovery = false, playback = playback))
        _companion.value = output
        deadline?.cancel()
        deadline = output.nextDeadline?.let { at -> viewModelScope.launch { delay(at - System.currentTimeMillis()); resolveCompanion() } }
    }

    private val _messages = Channel<String>(Channel.BUFFERED)

    /** One-shot failure messages for the snackbar, as iOS's "Could not complete action" alert. */
    val messages: Flow<String> = _messages.receiveAsFlow()

    private fun actionFailed(e: Exception) = resources.getString(R.string.could_not_complete_action, failureMessage(resources, e))

    /** No confirmation, as iOS: a repeated start reuses the open day. A write that raced this one is retried once. */
    fun startNewDay() {
        viewModelScope.launch(Dispatchers.IO) {
            val db = repository.database(profileID)
            val start = { db.startDay(Instant.now(), db.head().revision) }
            try {
                try { start() } catch (_: DiaryError.StaleRevision) { start() }
            } catch (e: Exception) {
                _messages.send(actionFailed(e))
            }
        }
    }

    /** The row's swipe or long-press delete, once confirmed. */
    fun deleteMeal(meal: DiaryMeal) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repository.database(profileID).deleteMeal(meal)
            } catch (e: Exception) {
                _messages.send(actionFailed(e))
            }
        }
    }

    /** Removes the person's own copy of a workout that Health Connect already has. */
    fun deleteWorkout(workout: WorkoutSession) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repository.database(profileID).deleteWorkout(workout.id, workout.revision)
            } catch (e: Exception) {
                _messages.send(actionFailed(e))
            }
        }
    }

    /** iOS `moveToCalendarDay`: a late meal moves to its calendar date. Starting before the cutoff opens that date. */
    fun moveToCalendarDay(mealID: UUID) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val db = repository.database(profileID)
                val meal = db.read { it.meal(mealID) } ?: throw DiaryError.NotFound
                // One write, so a failed move leaves no new day behind.
                db.transaction(db.head().revision) { tx ->
                    val day = tx.startDay(Instant.now())
                    tx.moveMeal(mealID, day.id, null, expectedRevision = meal.revision, expectedDayID = meal.dayID)
                }
            } catch (e: Exception) {
                _messages.send(actionFailed(e))
            }
        }
    }

    /**
     * iOS `saveMorningWeight`: the weigh-in records on the day that is already open, in kilograms to 0.1; Pip nods once it
     * is saved. False when [kg] is outside 20...400 or the write failed (the failure is reported).
     */
    suspend fun saveMorningWeight(kg: Double): Boolean {
        if (kg !in 20.0..400.0) return false
        val entry = withContext(Dispatchers.IO) {
            try {
                repository.database(profileID).recordWeight((kg * 10).roundToLong() / 10.0, startNewDay = false)
            } catch (e: Exception) {
                _messages.send(actionFailed(e))
                null
            }
        } ?: return false
        receive(CompanionEvent.Kind.Saved, entry.id)
        return true
    }

    fun skipMorningWeight() { state.value?.morning?.let { m -> preferences.edit { putString(MorningKeys.SKIPPED, m.dayID.toString()) } } }

    /** Hides the check-in on Today and Coach for this waking day only. */
    fun dismissMorning() { state.value?.morning?.let { m -> preferences.edit { putString(MorningKeys.DISMISSED, m.dayID.toString()) } } }

    /** Pip's offer reached Coach, so his observation is done for the day. */
    fun markPipOfferTapped() = onActiveDay(pip::markOfferTapped)

    fun markLetterOpened(letter: WeeklyLetter) = pip.markLetterOpened(letter)

    /** The full morning card is on screen with [letter]: it carries it that day only. */
    fun letterShown(letter: WeeklyLetter) = onActiveDay { pip.markLetterShown(letter, it) }

    private fun onActiveDay(mark: (localDate: String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.database(profileID).read { tx -> tx.head.activeDayID?.let(tx::day) }?.let { mark(it.localDate) }
        }
    }

    fun setWeightUnit(unit: String) = preferences.edit { putString(MorningKeys.UNIT, unit) }

    /** The first photo's bytes for a meal thumbnail, read off the main thread. */
    suspend fun photoBytes(mealID: UUID, photoID: UUID): ByteArray? =
        withContext(Dispatchers.IO) { runCatching { repository.database(profileID).photoBytes(mealID, photoID) }.getOrNull() }

    private fun load(): TodayData {
        val db = repository.database(profileID)
        val data = db.read { tx ->
            val day = tx.head.activeDayID?.let(tx::day) ?: return@read TodayData(null, emptyList(), emptyList(), emptyList(), null)
            val meals = tx.dayMealsWithCoachState(day.id)
            val weight = tx.dayWeight(day.id)
            TodayData(day, meals, tx.goals(), tx.dayWorkouts(day.id), weight, if (meals.isEmpty()) tx.morning(day, weight) else null, zone = tx.head.profile.timeZoneID)
        }
        // Scanned on days with meals too: Coach knows the notice after it leaves the screen. Pip's extras never fail Today's read.
        val notice = runCatching { pip.notice(db) }.getOrNull()?.takeIf { !it.offerTapped && data.meals.isEmpty() }?.notice
        val letter = if (data.morning == null) null else runCatching { pip.letter(db) }.getOrNull()
            ?.takeIf { (_, mark) -> !mark.opened && (mark.morningDay == null || mark.morningDay == data.day?.localDate) }?.first
        return TodayData(data.day, data.meals, data.goals, data.workouts, data.weight, data.morning, notice, letter, data.zone)
    }

    private fun DiaryDatabase.Tx.morning(day: TrackingDay, weight: WeightEntry?): MorningState? {
        if (preferences.getString(MorningKeys.DISMISSED, null) == day.id.toString()) return null
        val recap = morningRecap(day.id) ?: return null
        val progress = coachProgress(day.localDate, 7, includeDailyReports = true)
        return MorningState(
            day.id, greeting(LocalTime.now().hour), recap.takeIf { it.previous.mealCount > 0 }, weight,
            asking = weight == null && preferences.getString(MorningKeys.SKIPPED, null) != day.id.toString(),
            trendKg = progress.weight.changeFromSevenDaysAgoKg,
            lastKg = progress.latestWeight?.record?.let { if (it.unit == "lb") it.value * KG_PER_LB else it.value },
            localDate = day.localDate,
        )
    }
}

/** iOS `DiaryError.errorDescription` for the errors a Today action can meet, else iOS's fallback. */
internal fun failureMessage(resources: Resources, e: Throwable): String = resources.getString(when (e) {
    is DiaryError.InvalidData -> R.string.today_error_invalid_data
    DiaryError.WrongOwner -> R.string.today_error_wrong_owner
    DiaryError.NotFound -> R.string.today_error_not_found
    else -> R.string.today_error_save
})

internal fun todayUiState(
    resources: Resources,
    day: TrackingDay?,
    meals: List<DiaryMeal>,
    goals: List<GoalRecord>,
    workouts: List<WorkoutSession>,
    sampleMode: Boolean,
    savedReceipt: UUID?,
    datePattern: String,
    now: Instant = Instant.now(),
    weight: WeightEntry? = null,
    /** The diary's zone now, which a travel day was not opened in. */
    profileZone: String? = day?.timeZoneID,
): TodayUiState {
    val locale = resources.locale
    // Swift `.number.precision(.fractionLength(0))`: grouped, rounded half-even.
    val number = NumberFormat.getIntegerInstance(locale)
    fun Double.text(): String = number.format(this)
    fun grams(value: Double?) = value?.let { resources.getString(R.string.amount_grams, it.text()) }

    val progress = day?.let { dailyProgress(listOf(it), meals, goals, workouts, it.localDate) }
    // 0 only when nothing is logged or waiting; a pending meal keeps the total unknown.
    val totals = (progress?.foodTotals ?: nutritionTotals(emptyList())).let { if (meals.any { m -> m.hasUnresolvedInput }) it else it.zeroIfEmpty }
    val goal = progress?.goal?.targets?.kcal?.let { target ->
        val recorded = progress.foodTotals?.kcal
        val left = progress.remainingFromRecorded.kcal
        GoalSummary(
            target = resources.getString(R.string.kcal_goal, target.text()),
            remaining = left?.let { resources.getString(if (it < 0) R.string.today_above_goal else R.string.today_to_goal, abs(it).text()) },
            progress = recorded?.takeIf { target > 0 }?.let { minOf(it / target, 1.0).toFloat() },
            progressValue = recorded?.takeIf { target > 0 }?.let { resources.getString(R.string.today_kilocalories_of, it.text(), target.text()) },
            exerciseAdjusted = progress.exerciseAdjustedKcalRemaining?.takeIf { progress.goal.exerciseCreditEnabled }
                ?.let { resources.getString(R.string.today_exercise_adjusted, it.text()) },
            healthKcal = progress.credit.healthKcal.takeIf { it > 0 }?.text(),
            withoutCalories = progress.credit.uncountedCount,
            overlaps = workouts.mapNotNull { own -> progress.credit.coveredBy[own.id]?.let { own to it } },
        )
    }
    val plan = progress?.goal?.portionPlan
    return TodayUiState(
        displayDate = day?.let {
            runCatching { LocalDate.parse(it.localDate).format(DateTimeFormatter.ofPattern(datePattern, locale)) }.getOrDefault(it.localDate)
        } ?: resources.getString(R.string.today_waking_day),
        activeDayID = day?.id,
        kcal = totals.kcal?.text(),
        protein = grams(totals.protein),
        carbs = grams(totals.carbs),
        fat = grams(totals.fat),
        unknownNote = totals.unknownItemCount > 0,
        goal = goal,
        meals = meals.sortedByDescending { it.capturedAt },
        sampleMode = sampleMode,
        savedReceipt = savedReceipt,
        // iOS `.number.precision(.fractionLength(1))`.
        weight = weight?.let { w ->
            val value = NumberFormat.getNumberInstance(locale).apply { minimumFractionDigits = 1; maximumFractionDigits = 1 }.format(w.value)
            resources.getString(R.string.amount_unit, value, resources.shownUnit(w.unit))
        },
        hasGoal = progress?.goal != null,
        plan = plan,
        portions = plan?.let { Portions.used(meals.filter { m -> m.revision > 0 }.flatMap { m -> m.items }, it.sizes) },
        lateReceipt = meals.firstOrNull { it.id == savedReceipt }?.takeIf { day != null && profileZone != null }?.let { meal ->
            val date = diaryDateLabel(meal.capturedAt, profileZone!!)
            if (day!!.localDate >= date) null
            // "Added to" names the day's date, never "Yesterday", as iOS TodayView.swift:606. Moving opens today's calendar
            // date, so it is offered only while that is still the meal's date.
            else LateReceipt(resources.getString(R.string.today_added_to, wakingDayTitle(resources, day.localDate)),
                wakingDayTitle(resources, date).takeIf { date == diaryDateLabel(now, profileZone) }?.let { resources.getString(R.string.today_move_to, it) })
        },
    )
}
