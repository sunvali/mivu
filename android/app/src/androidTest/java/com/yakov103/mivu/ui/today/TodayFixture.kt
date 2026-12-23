package com.yakov103.mivu.ui.today

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import com.yakov103.mivu.analysis.MealAnalysisWorker
import com.yakov103.mivu.analysis.SampleAnalyzer
import com.yakov103.mivu.diary.CoachTurn
import com.yakov103.mivu.diary.CoachTurnState
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.DiaryProfile
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.ManualNutritionDayChoice
import com.yakov103.mivu.diary.ManualNutritionOperation
import com.yakov103.mivu.diary.ManualNutritionPayload
import com.yakov103.mivu.diary.MealPhoto
import com.yakov103.mivu.diary.MealTimePrecision
import com.yakov103.mivu.diary.NutritionProvenance
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.PhotoRole
import com.yakov103.mivu.diary.captureProjection
import com.yakov103.mivu.diary.prepareManualNutritionTarget
import com.yakov103.mivu.diary.saveManualNutrition
import com.yakov103.mivu.diary.startDay
import com.yakov103.mivu.progress.PipObservationFixture
import com.yakov103.mivu.progress.WeeklyLetter
import com.yakov103.mivu.progress.WeeklyLetterMark
import com.yakov103.mivu.progress.WeeklyLetterStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Synthetic Today fixtures: a selected diary with a started day, manual meals, a sample photo meal and a goal. */
object TodayFixture {
    fun wipe(context: Context) {
        File(context.filesDir, "profiles").deleteRecursively()
        DiaryRepository.preferences(context).edit().clear().commit()
    }

    /** An empty selected diary; returns its profile ID. */
    fun diary(context: Context): UUID {
        val profile = DiaryProfile(UUID.randomUUID(), "My diary", "en", ZoneId.systemDefault().id, "")
        DiaryDatabase.create(context, profile).close()
        DiaryRepository.preferences(context).edit().putString("selectedProfile", profile.id.toString()).commit()
        return profile.id
    }

    /** Seeds today's meals through the real store; returns the profile ID. Leaves no database open. */
    fun seed(context: Context, unknownProtein: Boolean = false, photo: Boolean = true): UUID {
        val id = diary(context)
        val repository = DiaryRepository(context)
        val db = repository.database(id)
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        db.startDay(now, db.head().revision)
        manual(db, id, now.minus(5, ChronoUnit.HOURS), item("Overnight oats", 380.0, if (unknownProtein) null else 14.0, 58.0, 9.0))
        manual(db, id, now.minus(2, ChronoUnit.HOURS), item("Chicken rice bowl", 640.0, 42.0, 71.0, 16.0))
        db.transaction(db.head().revision) {
            it.putGoal(GoalRecord(UUID.randomUUID(), "2026-01-01", ZoneId.systemDefault().id, 1,
                NutritionValues(2000.0, 220.0, 120.0, 70.0), null, false))
        }
        if (photo) {
            db.captureProjection("Afternoon snack", listOf(MealPhoto(UUID.randomUUID(), plateJpeg(), now, PhotoRole.unspecified)),
                reviewFirst = false, dayID = db.head().activeDayID!!, at = now.minus(30, ChronoUnit.MINUTES), expectedRevision = db.head().revision)
            runBlocking { MealAnalysisWorker(repository, SampleAnalyzer::analyze).drain(id) }
        }
        db.close()
        return id
    }

    /** A snapped meal whose Coach turn is still analyzing (iOS `--coach-ui-test-slow`); returns the profile ID. */
    fun thinkingMeal(context: Context, state: CoachTurnState = CoachTurnState.analyzing): UUID {
        val id = diary(context)
        val db = DiaryRepository(context).database(id)
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        db.startDay(now, db.head().revision)
        val turnID = UUID.randomUUID()
        val meal = db.captureProjection("Synthetic snapped soup", listOf(MealPhoto(UUID.randomUUID(), plateJpeg(), now, PhotoRole.unspecified)),
            reviewFirst = false, dayID = db.head().activeDayID!!, at = now, submissionID = turnID, expectedRevision = db.head().revision)
        db.transaction(null) { tx ->
            tx.putCoachTurn(CoachTurn(turnID, now, "Synthetic snapped soup", emptyList(), state, null, emptyList(), ZoneId.systemDefault().id,
                tx.head.activeDayID, meal.photos.map { it.id }, pendingMealID = meal.id, pendingMealRevision = meal.revision))
        }
        db.close()
        return id
    }

    internal fun item(name: String, kcal: Double, protein: Double?, carbs: Double, fat: Double) = FoodItem(UUID.randomUUID(), name, 1.0,
        "serving", NutritionValues(kcal, carbs, protein, fat), NutritionProvenance.user, "Entered manually", false, emptyMap())

    internal fun manual(db: DiaryDatabase, profileID: UUID, at: Instant, item: FoodItem) {
        val payload = ManualNutritionPayload(profileID, UUID.randomUUID(), UUID.randomUUID(), ManualNutritionOperation.create,
            db.prepareManualNutritionTarget(ManualNutritionDayChoice.Current, at), at, at, MealTimePrecision.exact, null, listOf(item))
        db.saveManualNutrition(payload, db.head().revision)
    }

    /** A drawn plate: synthetic photo bytes, no real food image. */
    internal fun plateJpeg(): ByteArray {
        val bitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.rgb(222, 205, 178))
            drawCircle(320f, 320f, 260f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            drawCircle(250f, 290f, 90f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(196, 48, 43) })
            drawCircle(390f, 360f, 80f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(120, 170, 60) })
        }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }
}

/** Marks a screenshot seed: it wipes the app's diary, so `connectedDebugAndroidTest` skips it; run it with `am instrument -e class`. */
annotation class FixtureSeed

/** Seeds the emulator app for screenshots; skipped unless run with `-e seedTodayFixture true`. */
@FixtureSeed
class TodayFixtureSeed {
    @Test fun seedTodayFixture() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("seedTodayFixture") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        TodayFixture.wipe(context)
        TodayFixture.seed(context)
    }

    /** A blank started day and a meal waiting on Coach; run with `-e seedToday blank|thinking`. */
    @Test fun seedTodayStates() {
        val which = InstrumentationRegistry.getArguments().getString("seedToday")
        assumeTrue(which != null)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        TodayFixture.wipe(context)
        when (which) {
            "blank" -> DiaryRepository(context).database(TodayFixture.diary(context)).let { db -> db.startDay(Instant.now(), db.head().revision); db.close() }
            "thinking" -> TodayFixture.thinkingMeal(context)
            else -> error("unknown seedToday $which")
        }
    }

    /**
     * Three weeks for Pip's observations; run with `-e seedPip notice|letter`. "letter" leaves last week's letter unread, "notice"
     * opens it, so the morning card shows what Pip noticed.
     */
    @Test fun seedPipObservations() {
        val which = InstrumentationRegistry.getArguments().getString("seedPip")
        assumeTrue(which != null)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        TodayFixture.wipe(context)
        val id = TodayFixture.diary(context)
        val db = DiaryRepository(context).database(id)
        val day = PipObservationFixture.history(db, Instant.now())
        db.close()
        if (which == "notice") WeeklyLetterStore(DiaryRepository.preferences(context))
            .save(WeeklyLetterMark(WeeklyLetter.week(day.localDate).last(), opened = true), id)
    }

    /** The Diary screenshots' synthetic week; run with `-e seedDiaryFixture true`. */
    @Test fun seedDiaryFixture() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("seedDiaryFixture") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        TodayFixture.wipe(context)
        com.yakov103.mivu.ui.diary.DiaryFixture.seed(context)
    }

    /** The meal detail screenshots' meal: three foods and a photo; run with `-e seedMealFixture true`. */
    @Test fun seedMealFixture() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("seedMealFixture") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        TodayFixture.wipe(context)
        val id = TodayFixture.diary(context)
        val db = DiaryRepository(context).database(id)
        val at = Instant.now().truncatedTo(ChronoUnit.SECONDS).minus(1, ChronoUnit.HOURS)
        db.startDay(at, db.head().revision)
        fun food(name: String, quantity: Double, unit: String, kcal: Double, p: Double, c: Double, f: Double, source: NutritionProvenance,
                 uncertain: Boolean = false) = FoodItem(UUID.randomUUID(), name, quantity, unit, NutritionValues(kcal, c, p, f), source, "",
            uncertain, emptyMap())
        val photo = MealPhoto(UUID.randomUUID(), TodayFixture.plateJpeg(), at, PhotoRole.unspecified)
        val items = listOf(food("Greek yogurt", 200.0, "g", 190.0, 17.0, 8.0, 5.0, NutritionProvenance.estimate),
            food("Blueberries", 80.0, "g", 46.0, 0.6, 11.5, 0.3, NutritionProvenance.user),
            food("Honey", 1.0, "tbsp", 74.0, 0.4, 13.0, 3.8, NutritionProvenance.user, uncertain = true))
        db.transaction(db.head().revision) {
            it.putMeal(com.yakov103.mivu.diary.DiaryMeal(UUID.randomUUID(), db.head().activeDayID!!, at, at, 1,
                timePrecision = MealTimePrecision.exact, items = items, photos = listOf(photo),
                submissions = listOf(com.yakov103.mivu.diary.MealSubmission(UUID.randomUUID(), 0, "", listOf(photo.id), false,
                    com.yakov103.mivu.diary.SubmissionState.saved))))
            // Earlier waking days for the Move meal sheet.
            val today = java.time.LocalDate.parse(it.day(db.head().activeDayID!!)!!.localDate)
            for (back in 1L..3L) it.putDay(com.yakov103.mivu.diary.TrackingDay(UUID.randomUUID(), today.minusDays(back).toString(),
                java.time.ZoneId.systemDefault().id, at.minus(back, ChronoUnit.DAYS), com.yakov103.mivu.diary.DayCompleteness.unknown))
        }
        db.close()
    }

    /** The Coach screenshots: `-e seedCoach empty|timeline|history|conversations`. */
    @Test fun seedCoachFixture() {
        val which = InstrumentationRegistry.getArguments().getString("seedCoach")
        assumeTrue(which != null)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        TodayFixture.wipe(context)
        when (which) {
            "empty" -> com.yakov103.mivu.ui.coach.CoachFixture.empty(context)
            "timeline" -> com.yakov103.mivu.ui.coach.CoachFixture.timeline(context)
            "gluten" -> com.yakov103.mivu.ui.coach.CoachFixture.gluten(context)
            "portions" -> com.yakov103.mivu.ui.coach.CoachFixture.portions(context)
            "picks", "picks-celiac", "picks-portions" -> com.yakov103.mivu.ui.coach.CoachFixture.picks(context, celiac = which == "picks-celiac", portions = which == "picks-portions")
            "history" -> com.yakov103.mivu.ui.coach.CoachFixture.history(context)
            "conversations" -> com.yakov103.mivu.ui.coach.CoachFixture.conversations(context)
            else -> error("unknown seedCoach $which")
        }
    }
}
