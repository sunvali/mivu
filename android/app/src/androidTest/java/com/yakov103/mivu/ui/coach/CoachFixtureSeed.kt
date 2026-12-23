package com.yakov103.mivu.ui.coach

import android.content.Context
import com.yakov103.mivu.coach.CoachWrite
import com.yakov103.mivu.diary.CoachCaptureContext
import com.yakov103.mivu.diary.CoachClarification
import com.yakov103.mivu.diary.CoachPick
import com.yakov103.mivu.diary.CoachQuestion
import com.yakov103.mivu.diary.CoachReply
import com.yakov103.mivu.diary.CoachSubmissionPayload
import com.yakov103.mivu.diary.CoachTurn
import com.yakov103.mivu.diary.CoachTurnState
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.FoodCheck
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.PortionValues
import com.yakov103.mivu.diary.TrackingPlan
import com.yakov103.mivu.diary.setGoals
import com.yakov103.mivu.diary.NutritionProvenance
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.applyCoachWrites
import com.yakov103.mivu.diary.captureCoachSubmission
import com.yakov103.mivu.diary.finishCoachTurn
import com.yakov103.mivu.diary.startDay
import com.yakov103.mivu.diary.updateProfile
import com.yakov103.mivu.ui.today.TodayFixture
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Synthetic Coach turns for screenshots, seeded through the real store; run from `TodayFixtureSeed`, which the suite excludes. */
object CoachFixture {
    private fun turn(db: DiaryDatabase, text: String, at: Instant): CoachTurn {
        val h = db.head()
        return db.captureCoachSubmission(CoachSubmissionPayload(UUID.randomUUID(), text, emptyList(),
            CoachCaptureContext(at, h.profile.timeZoneID, h.activeDayID, h.previousDayConfirmedAt, h.activeConversationSegmentID)), h.revision)
    }

    /** An empty Coach on a started day. */
    fun empty(context: Context) {
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        val id = TodayFixture.diary(context)
        DiaryRepository(context).database(id).apply { startDay(now, head().revision); close() }
    }

    /** Today's meals plus a logged receipt, one waiting message, then the latest question with chips. */
    fun timeline(context: Context) {
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        val id = TodayFixture.seed(context)
        val db = DiaryRepository(context).database(id)
        val logged = turn(db, "Greek yogurt with granola and a banana", now.minus(20, ChronoUnit.MINUTES))
        val food = FoodItem(UUID.randomUUID(), "Greek yogurt with granola", 1.0, "bowl", NutritionValues(410.0, 52.0, 21.0, 12.0),
            NutritionProvenance.estimate, "Synthetic", false, emptyMap())
        val receipt = db.applyCoachWrites(logged.id, listOf(CoachWrite.Food(LocalDate.now(ZoneId.systemDefault()).toString(), listOf(food), null)),
            at = now.minus(20, ChronoUnit.MINUTES)).single()
        db.transaction(null) { it.finishCoachTurn(logged.id, "Saved — about **410** kcal.") }
        turn(db, "A flat white with oat milk", now.minus(15, ChronoUnit.MINUTES)) // waits for a connection
        val asked = turn(db, "Make that a smaller bowl", now.minus(10, ChronoUnit.MINUTES))
        db.transaction(null) {
            it.finishCoachTurn(asked.id, "Which meal should I change?",
                CoachQuestion(CoachClarification.meal, listOf(CoachReply.Target.Meal(receipt.mealID!!)), "Make that a smaller bowl"))
        }
        db.close()
    }

    /** The Celiac chip on, and a Pip-logged meal with one food at each gluten level; returns the meal's ID. */
    fun gluten(context: Context): UUID {
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        val db = DiaryRepository(context).database(TodayFixture.diary(context))
        db.startDay(now.minus(3, ChronoUnit.HOURS), db.head().revision)
        db.head().profile.let { db.updateProfile(it.withDietTags(listOf("Celiac")), it) }
        val logged = turn(db, "Pasta with tomato sauce, chicken in soy sauce and a fruit salad", now.minus(20, ChronoUnit.MINUTES))
        fun food(name: String, quantity: Double, unit: String, nutrition: NutritionValues, level: FoodCheck.Level, reason: String) = FoodItem(UUID.randomUUID(), name,
            quantity, unit, nutrition, NutritionProvenance.estimate, "Synthetic", false, emptyMap(), checks = listOf(FoodCheck("gluten", level, reason)))
        val foods = listOf(
            food("Pasta with tomato sauce", 1.0, "bowl", NutritionValues(420.0, 74.0, 14.0, 8.0), FoodCheck.Level.contains, "Pasta is usually made with wheat."),
            food("Chicken in soy sauce", 150.0, "g", NutritionValues(280.0, 6.0, 38.0, 11.0), FoodCheck.Level.may, "Soy sauce is often brewed with wheat."),
            food("Fruit salad", 1.0, "cup", NutritionValues(95.0, 24.0, 1.0, 0.3), FoodCheck.Level.notExpected, "Plain fruit has no gluten grain."))
        val receipt = db.applyCoachWrites(logged.id, listOf(CoachWrite.Food(LocalDate.now(ZoneId.systemDefault()).toString(), foods, null)),
            at = now.minus(20, ChronoUnit.MINUTES)).single()
        db.transaction(null) { it.finishCoachTurn(logged.id, "Saved — about **795** kcal. I marked the pasta as containing gluten. If it was gluten-free, tell me and I'll remember.") }
        db.close()
        return receipt.mealID!!
    }

    /** A portions goal of 5 protein, 6 carb and 3 fat, and a Pip-logged breakfast: eggs (protein), toast (carb) and a free salad; returns the meal's ID. */
    fun portions(context: Context): UUID {
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        val db = DiaryRepository(context).database(TodayFixture.diary(context))
        db.startDay(now.minus(3, ChronoUnit.HOURS), db.head().revision)
        db.setGoals(GoalRecord(UUID.randomUUID(), "2026-01-01", ZoneId.systemDefault().id, 0, NutritionValues(1800.0, 90.0, 65.0, 15.0), null, false,
            TrackingPlan(TrackingPlan.PORTIONS, PortionValues(6.0, 5.0, 3.0))), null)
        val logged = turn(db, "Two eggs, toast and a salad", now.minus(20, ChronoUnit.MINUTES))
        fun food(name: String, quantity: Double, unit: String, nutrition: NutritionValues, vararg groups: String) = FoodItem(UUID.randomUUID(), name, quantity, unit,
            nutrition, NutritionProvenance.estimate, "Synthetic", false, emptyMap(), groups = groups.toList())
        val foods = listOf(food("Synthetic eggs", 2.0, "piece", NutritionValues(143.0, 1.0, 13.0, 10.0), "protein"),
            food("Synthetic toast", 1.0, "slice", NutritionValues(80.0, 15.0, 3.0, 1.0), "carb"), food("Synthetic salad", 1.0, "bowl", NutritionValues(40.0, 8.0, 1.0, 0.0)))
        val receipt = db.applyCoachWrites(logged.id, listOf(CoachWrite.Food(LocalDate.now(ZoneId.systemDefault()).toString(), foods, null)),
            at = now.minus(20, ChronoUnit.MINUTES)).single()
        db.transaction(null) { it.finishCoachTurn(logged.id, "Saved. 1 protein and 1 carb. 4 protein, 5 carb and 3 fat left today.") }
        db.close()
        return receipt.mealID!!
    }

    /** Three synthetic dishes under Pip's reply, with gluten marks for a [celiac] diary or portion groups for a [portions] one. */
    fun picks(context: Context, celiac: Boolean = false, portions: Boolean = false) {
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        if (portions) portions(context)
        val id = if (portions) UUID.fromString(DiaryRepository.preferences(context).getString("selectedProfile", null)) else TodayFixture.diary(context)
        val db = DiaryRepository(context).database(id)
        if (!portions) db.startDay(now.minus(3, ChronoUnit.HOURS), db.head().revision)
        if (celiac) db.head().profile.let { db.updateProfile(it.withDietTags(listOf("Celiac")), it) }
        fun pick(name: String, reason: String, nutrition: NutritionValues, level: FoodCheck.Level, why: String, vararg groups: String) = CoachPick(name, reason, nutrition,
            if (celiac) listOf(FoodCheck("gluten", level, why)) else null, if (portions) groups.toList() else null)
        val asked = turn(db, "What should I order?", now.minus(5, ChronoUnit.MINUTES))
        db.transaction(null) {
            it.finishCoachTurn(asked.id, "The grilled chicken salad fits best today.", picks = listOf(
                pick("Grilled chicken salad", "High in protein and light.", NutritionValues(420.0, 18.0, 38.0, 20.0), FoodCheck.Level.may, "The dressing can contain gluten.", "protein"),
                pick("Margherita pizza", "A treat that still fits today.", NutritionValues(780.0, 96.0, 30.0, 28.0), FoodCheck.Level.contains, "Pizza dough is made with wheat.", "carb", "protein"),
                pick("Lentil soup", "Warm, filling and light.", NutritionValues(260.0, 38.0, 16.0, 5.0), FoodCheck.Level.may, "The kitchen is unknown.", "carb")))
        }
        db.close()
    }

    /** Thirty finished exchanges to browse, for Jump to latest. */
    fun history(context: Context) {
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        val id = TodayFixture.diary(context)
        val db = DiaryRepository(context).database(id)
        db.startDay(now.minus(2, ChronoUnit.HOURS), db.head().revision)
        val day = db.head().activeDayID
        val turns = List(30) {
            CoachTurn(UUID.randomUUID(), now.minus(60L - it, ChronoUnit.MINUTES), "Synthetic question $it", emptyList(), CoachTurnState.completed,
                "Synthetic reply $it.", emptyList(), ZoneId.systemDefault().id, day, emptyList())
        }
        db.replaceAll(db.snapshot().copy(revision = db.head().revision.toInt() + 1, coachTurns = turns))
        db.close()
    }

    /** Five earlier conversations on separate days, then today's chat ending in a quoted reply to Pip. */
    fun conversations(context: Context) {
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        val id = TodayFixture.diary(context)
        val db = DiaryRepository(context).database(id)
        db.startDay(now.minus(2, ChronoUnit.HOURS), db.head().revision)
        val past = listOf("Lentil soup with a slice of sourdough", "Two eggs on rye toast and a coffee", "Salmon, rice and broccoli",
            "Grilled chicken salad with feta", "Oatmeal with banana and a coffee with oat milk")
        val earlier = past.mapIndexed { i, text ->
            CoachTurn(UUID.randomUUID(), now.minus((past.size - i).toLong(), ChronoUnit.DAYS), text, emptyList(), CoachTurnState.completed,
                "Saved — about **${380 + 40 * i}** kcal.", emptyList(), ZoneId.systemDefault().id, null, emptyList(),
                captureSegmentID = UUID.randomUUID())
        }
        db.replaceAll(db.snapshot().copy(revision = db.head().revision.toInt() + 1, coachTurns = earlier))
        val asked = turn(db, "How much protein have I had today?", now.minus(30, ChronoUnit.MINUTES))
        db.transaction(null) { it.finishCoachTurn(asked.id, "About **42 g** so far.") }
        val h = db.head()
        val follow = db.captureCoachSubmission(CoachSubmissionPayload(UUID.randomUUID(), "What could I add at dinner?", emptyList(),
            CoachCaptureContext(now.minus(25, ChronoUnit.MINUTES), h.profile.timeZoneID, h.activeDayID, h.previousDayConfirmedAt,
                h.activeConversationSegmentID),
            reply = CoachReply(CoachReply.Target.Message(asked.id, fromPip = true), "About 42 g so far.")), h.revision)
        db.transaction(null) { it.finishCoachTurn(follow.id, "A palm-sized piece of chicken or tofu adds about **30 g**.") }
        db.close()
    }
}
