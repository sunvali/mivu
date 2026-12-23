package com.yakov103.mivu.diary

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.yakov103.mivu.coach.CoachEngine
import com.yakov103.mivu.coach.CoachInferenceInput
import com.yakov103.mivu.coach.CoachInferenceResult
import com.yakov103.mivu.coach.CoachManualEdit
import com.yakov103.mivu.coach.CoachToolCall
import com.yakov103.mivu.coach.CoachWrite
import com.yakov103.mivu.coach.CoachWriteMode
import com.yakov103.mivu.coach.coachInferenceContext
import com.yakov103.mivu.report.DiaryReport
import com.yakov103.mivu.ui.coach.CoachReceiptPresentation
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Port of ios/MivuTests/DayReviewTests.swift: synthetic days, today is 2026-11-15 and the calorie target is 2,000. */
class DayReviewTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone = "Asia/Jerusalem"
    private val now = Instant.parse("2026-11-15T08:00:00Z")
    private lateinit var db: DiaryDatabase

    private sealed interface Log {
        data class Kcal(val kcal: Double?, val completeness: DayCompleteness = DayCompleteness.unknown) : Log
        data object EmptyRow : Log
        data object Pending : Log
    }
    private fun kcal(value: Int) = Log.Kcal(value.toDouble())
    private fun kept(value: Int) = Log.Kcal(value.toDouble(), DayCompleteness.complete)
    private fun skipped(value: Int) = Log.Kcal(value.toDouble(), DayCompleteness.untracked)

    @Before fun open() {
        File(context.filesDir, "profiles").deleteRecursively()
    }

    @After fun close() {
        db.close()
        File(context.filesDir, "profiles").deleteRecursively()
    }

    /** What each earlier day holds; a date not named has no row at all. */
    private fun fixture(vararg logs: Pair<String, Log>, goal: Double? = 2_000.0) {
        val profile = DiaryProfile(UUID.randomUUID(), "Synthetic", "en", zone, "")
        db = DiaryDatabase.create(context, profile)
        val days = mutableListOf<TrackingDay>()
        val meals = mutableListOf<DiaryMeal>()
        logs.sortedBy { it.first }.forEach { (date, log) ->
            val day = TrackingDay(UUID.randomUUID(), date, zone, diaryDateOnlyInstant(date, zone).stored,
                (log as? Log.Kcal)?.completeness ?: DayCompleteness.unknown).also(days::add)
            when (log) {
                is Log.Kcal -> meals += meal(day, 1, listOf(item(log.kcal)))
                Log.Pending -> meals += meal(day, 0, emptyList(),
                    listOf(MealSubmission(UUID.randomUUID(), 0, "Soup", emptyList(), false, SubmissionState.needsRetry)))
                Log.EmptyRow -> {}
            }
        }
        val active = TrackingDay(UUID.randomUUID(), "2026-11-15", zone, diaryDateOnlyInstant("2026-11-15", zone).stored, DayCompleteness.unknown)
        db.replaceAll(db.snapshot().copy(revision = db.head().revision.toInt() + 1, days = days + active, meals = meals, activeDayID = active.id,
            goals = goal?.let { listOf(GoalRecord(UUID.randomUUID(), "2026-01-01", zone, 1, NutritionValues(kcal = it), null, false)) }.orEmpty()))
    }

    private fun item(kcal: Double?) = FoodItem(UUID.randomUUID(), "Synthetic", 1.0, "serving", NutritionValues(kcal = kcal),
        NutritionProvenance.user, "Entered manually", false, emptyMap())
    private fun meal(day: TrackingDay, revision: Int, items: List<FoodItem>, submissions: List<MealSubmission> = emptyList()) =
        DiaryMeal(UUID.randomUUID(), day.id, day.startAt, day.startAt, revision, items = items, photos = emptyList(), submissions = submissions)

    private val gap = arrayOf("2026-11-08" to kcal(1_900), "2026-11-09" to kcal(310), "2026-11-10" to Log.EmptyRow,
        "2026-11-12" to kcal(2_100), "2026-11-13" to kcal(999))

    private fun captured(text: String = "Synthetic request"): CoachTurn {
        val h = db.head()
        return db.captureCoachSubmission(CoachSubmissionPayload(UUID.randomUUID(), text, emptyList(),
            CoachCaptureContext(now, zone, h.activeDayID, h.previousDayConfirmedAt, h.activeConversationSegmentID)), h.revision)
    }
    private fun stored(id: UUID, from: DiaryDatabase = db) = from.read { it.coachTurnWithoutPhotos(id) }!!

    /** One exchange through the engine: the stored turn and what the tool told the model. */
    private fun ask(name: String, arguments: String, reply: String): Pair<CoachTurn, String> {
        val turn = captured()
        val call = CoachToolCall("call", "call", name, "mivu", arguments)
        val item = buildJsonObject { put("type", "function_call"); put("id", "call"); put("call_id", "call"); put("name", name)
            put("namespace", "mivu"); put("arguments", arguments); put("status", "completed") }.toString()
        val rounds = mutableListOf(CoachInferenceResult("fixture", "", listOf(call), listOf(item)), CoachInferenceResult("fixture", reply, emptyList(), emptyList()))
        var last = emptyList<CoachInferenceInput>()
        runBlocking { CoachEngine(db, context.resources, { input, _ -> last = input; rounds.removeAt(0) }).run(turn.id) }
        return stored(turn.id) to last.filterIsInstance<CoachInferenceInput.FunctionOutput>().last().output
    }

    private fun completeness(from: DiaryDatabase = db) = from.snapshot().days.associate { it.localDate to it.completeness }
    private fun day(date: String) = db.snapshot().days.first { it.localDate == date }
    private fun review(from: String? = null, to: String? = null) = db.dayReview(from, to, now)

    @Test fun findsEmptyAndHalfLoggedDaysOnly() {
        fixture("2026-11-04" to kcal(1_900), "2026-11-05" to kcal(1_000), "2026-11-06" to Log.Kcal(null), "2026-11-07" to Log.Pending,
            "2026-11-08" to kept(200), "2026-11-09" to skipped(200), "2026-11-10" to Log.EmptyRow, "2026-11-12" to kcal(2_100), "2026-11-13" to kcal(999))
        // Exactly half still counts, unknown calories and unfinished captures are never judged, and the gaps before the first log and today stay out.
        assertEquals(listOf(DayReview.Day("2026-11-10", 0), DayReview.Day("2026-11-11", 0), DayReview.Day("2026-11-13", 1, 999.0), DayReview.Day("2026-11-14", 0)),
            review().days)
        assertEquals("2026-11-04" to "2026-11-14", review().run { from to to })
        assertEquals(1, db.halfLoggedDayCount(now))
    }

    @Test fun withoutATargetOnlyEmptyDaysAreFound() {
        fixture("2026-11-12" to kcal(2_100), "2026-11-13" to kcal(100), goal = null)
        assertEquals(listOf("2026-11-14"), review().days.map { it.localDate })
    }

    @Test fun aPeriodIsHonouredAndBounded() {
        fixture("2025-06-01" to kcal(2_000), "2026-11-14" to kcal(2_000))
        assertEquals("2026-10-16" to 29, review().run { from to days.size })
        assertEquals((3..9).map { "2026-10-0$it" }, review("2026-10-03", "2026-10-09").days.map { it.localDate })
        val all = review("2020-01-01", "2030-01-01")
        assertEquals("2025-11-14" to "2026-11-14", all.from to all.to)
        assertTrue(all.isValid)
        assertTrue(review("2026-11-15").days.isEmpty())
    }

    /** "Detect missing or half days and make them ignored": found and skipped in one go, food kept, one undo. */
    @Test fun detectAndSkipThenUndoHereAndAfterAnArchiveRoundTrip() {
        fixture(*gap)
        val before = completeness()
        val meals = db.snapshot().meals.size
        val (turn, output) = ask("skip_days", """{"only_unfinished":true,"from_date":null,"to_date":null,"keep_dates":null}""", "Deleted everything.")
        val outcome = turn.dayReview!!.outcome!!
        assertEquals(listOf("2026-11-09", "2026-11-10", "2026-11-11", "2026-11-13", "2026-11-14"), outcome.skipped)
        assertTrue(outcome.kept.isEmpty())
        // 1,900, 310, 2,100 and 999 before; only the two full days after.
        assertEquals(1_327.25, outcome.averageBefore!!, 0.0)
        assertEquals(2_000.0, outcome.averageAfter!!, 0.0)
        assertEquals("Done. 5 days no longer count in your averages.", turn.assistantText)
        assertEquals(1, turn.receipts.size)
        assertTrue(output, "\"skipped_count\":5" in output && "2026-11-09 to 2026-11-11" in output)
        val after = completeness()
        assertTrue(outcome.skipped.all { after[it] == DayCompleteness.untracked })
        assertEquals(DayCompleteness.unknown to DayCompleteness.unknown, after["2026-11-08"] to after["2026-11-15"])
        assertEquals(meals, db.snapshot().meals.size)
        assertTrue(review().days.isEmpty())
        assertEquals(turn.dayReview, db.coachPage(CoachPageRequest.Latest).exchanges.last().turn.dayReview)

        // The card travels with an export, and its Undo still works where it is imported.
        val bytes = ByteArrayOutputStream().also { DiaryArchive.encode(db.snapshot(), it) }.toByteArray()
        val snapshot = DiaryArchive.decode(bytes.inputStream(), null)
        assertEquals(turn.dayReview, snapshot.coachTurns.orEmpty().single().dayReview)
        val revision = db.head().revision.toInt()
        db.undoDaySkip(turn.id)
        // Days that had no row have none again, so the Diary reads "Nothing logged" and not "Skipped".
        assertEquals(before, completeness())
        val undone = stored(turn.id).dayReview!!
        assertNull(undone.outcome)
        assertEquals(true to 5, undone.undone to undone.days.size)
        assertThrows(DiaryError.StaleRevision::class.java) { db.undoDaySkip(turn.id) }
        db.replaceAll(snapshot.copy(revision = maxOf(revision, db.head().revision.toInt()) + 1))
        assertEquals(DayCompleteness.untracked, completeness()["2026-11-11"])
        db.undoDaySkip(turn.id)
        assertEquals(before, completeness())
        db.snapshot().validate()
    }

    @Test fun namedDaysAreSkippedWhateverTheyHold() {
        fixture(*gap)
        val (turn, _) = ask("skip_days", """{"only_unfinished":false,"from_date":"2026-11-12","to_date":"2026-11-13","keep_dates":["2026-11-13"]}""", "Done.")
        assertEquals(listOf("2026-11-12") to listOf("2026-11-13"), turn.dayReview!!.outcome!!.run { skipped to kept })
        assertEquals("Done. 1 day no longer counts in your averages.", turn.assistantText)
        assertEquals(DayCompleteness.untracked to DayCompleteness.complete, completeness().run { get("2026-11-12") to get("2026-11-13") })
        // A day kept as real is not offered again.
        assertTrue(review("2026-11-12", "2026-11-13").days.isEmpty())
    }

    @Test fun twoPeriodsInOneMessageUndoTogether() {
        fixture(*gap)
        val turn = captured()
        val writes = listOf(CoachWrite.Manual(CoachManualEdit.SkipDays("2026-11-08", "2026-11-08", false, emptyList())),
            CoachWrite.Manual(CoachManualEdit.SkipDays("2026-11-12", "2026-11-13", false, emptyList())))
        val receipts = db.applyCoachWrites(turn.id, writes, at = now)
        // A replay after a lost reply returns the same receipts and changes nothing.
        assertEquals(receipts, db.applyCoachWrites(turn.id, writes, CoachWriteMode.replayOnly, now))
        val review = stored(turn.id).dayReview!!
        assertEquals(listOf("2026-11-08", "2026-11-12", "2026-11-13"), review.outcome!!.skipped)
        assertEquals(3, review.days.size)
        db.undoDaySkip(turn.id)
        assertTrue(completeness().values.all { it == DayCompleteness.unknown })
    }

    /** "Show me": a card and nothing changed until the person confirms it. */
    @Test fun reviewListsThenTheCardSkipsWhatIsTicked() {
        fixture(*gap)
        val before = completeness()
        val found = "Since Nov 9, 5 days have little or nothing logged. Untick any that were real."
        val (turn, output) = ask("review_days", """{"from_date":null,"to_date":null}""", found)
        assertEquals(found, turn.assistantText)
        assertTrue(turn.receipts.isEmpty())
        assertEquals(5, turn.dayReview!!.days.size)
        assertNull(turn.dayReview!!.outcome)
        assertTrue(output, "\"saved\":false" in output && "\"count\":5" in output)
        assertEquals(before, completeness())

        // One day was completed after the list appeared; it no longer matches and is left alone.
        val late = meal(day("2026-11-13"), 1, listOf(item(900.0)))
        db.transaction(null) { it.putMeal(late) }
        db.skipReviewedDays(turn.id, setOf("2026-11-09"), now)
        val outcome = stored(turn.id).dayReview!!.outcome!!
        assertEquals(listOf("2026-11-10", "2026-11-11", "2026-11-14") to listOf("2026-11-09"), outcome.skipped to outcome.kept)
        assertEquals(listOf(DayCompleteness.complete, DayCompleteness.untracked, DayCompleteness.unknown),
            listOf("2026-11-09", "2026-11-10", "2026-11-13").map { completeness()[it] })
        assertThrows(DiaryError.StaleRevision::class.java) { db.skipReviewedDays(turn.id, emptySet(), now) }

        // Undo by words, through the key the next message's context carries.
        val key = DayReview.operationKey(turn.id)
        val line = db.coachInferenceContext(captured("Undo that").id).recentTurns.last { it.receipts != null }.receipts!!
        assertTrue(line, "key=$key" in line && "2026-11-10 to 2026-11-11" in line)
        val (undo, _) = ask("undo_change", """{"operation_key":"$key"}""", "Undone.")
        assertEquals("Undone. Those days count again.", undo.assistantText)
        assertEquals(DayCompleteness.unknown to DayCompleteness.unknown, completeness().run { get("2026-11-10") to get("2026-11-09") })
        assertFalse(CoachReceiptPresentation.showsCard(db.coachPage(CoachPageRequest.Latest).exchanges.last().receipts.first()))
    }

    /** A row the skip added may have gained a mention in the chat; removing it then would break every later export. */
    @Test fun undoKeepsAnAddedDayThatIsInUse() {
        fixture(*gap)
        val (turn, _) = ask("skip_days", """{"only_unfinished":true}""", "Done.")
        val added = day("2026-11-11")
        ask("set_day_coverage", """{"local_date":"2026-11-11","skipped":true}""", "Done.")
        db.undoDaySkip(turn.id)
        val after = db.snapshot()
        assertEquals(DayCompleteness.unknown, after.days.first { it.id == added.id }.completeness)
        assertTrue(after.days.none { it.localDate == "2026-11-14" })
        after.validate()
    }

    /** A hand-entered meal keeps naming the day it was entered on, even after it moves away. */
    @Test fun undoKeepsAnAddedDayAMovedMealStillNames() {
        fixture(*gap)
        val (turn, _) = ask("skip_days", """{"only_unfinished":true}""", "Done.")
        val added = day("2026-11-11")
        val mealID = UUID.randomUUID()
        db.saveManualNutrition(ManualNutritionPayload(db.head().profile.id, mealID, UUID.randomUUID(), ManualNutritionOperation.create,
            ManualNutritionTarget.Recorded(added.id, added.localDate, added.timeZoneID), now, added.startAt, MealTimePrecision.dateOnly, null,
            listOf(item(300.0))), db.head().revision)
        db.moveMeal(mealID, day("2026-11-12").id)
        db.undoDaySkip(turn.id)
        assertNotNull(db.snapshot().days.firstOrNull { it.id == added.id })
        db.snapshot().validate()
    }

    @Test fun undoLeavesADayThePersonChangedSince() {
        fixture(*gap)
        val (turn, _) = ask("skip_days", """{"only_unfinished":true}""", "Done.")
        db.setSkipped(day("2026-11-09").id, false, db.head().revision)
        db.undoDaySkip(turn.id)
        assertEquals(DayCompleteness.complete, completeness()["2026-11-09"])
    }

    @Test fun nothingToSkipIsSaidPlainly() {
        fixture("2026-11-13" to kcal(2_000), "2026-11-14" to kcal(2_000))
        val (skip, _) = ask("skip_days", """{"only_unfinished":true}""", "Done.")
        assertEquals("There were no days to skip there.", skip.assistantText)
        assertNull(skip.dayReview)
        val (review, output) = ask("review_days", "{}", "Nothing to skip, every day looks complete.")
        assertNull(review.dayReview)
        assertTrue(output, "\"count\":0" in output)
    }

    /** Skipping a long gap adds day rows; Coach must still see the recent days and their meals. */
    @Test fun coachStillReadsRecentMealsAfterALongGapIsSkipped() {
        fixture("2026-10-10" to kcal(1_777), "2026-11-14" to kcal(2_000))
        val (turn, _) = ask("skip_days", """{"only_unfinished":true}""", "Done.")
        assertEquals(29, turn.dayReview!!.outcome!!.skipped.size)
        val context = db.coachInferenceContext(captured("Hello").id)
        assertEquals(listOf("2026-10-10", "2026-11-14", "2026-11-15"), context.days.map { it.localDate })
        assertEquals(2, context.meals.size)
        assertEquals(3, DiaryReport(InstrumentationRegistry.getInstrumentation().targetContext.resources, db.snapshot(), null, null).days.size)
    }

    @Test fun aDayCountedAgainByHandIsNotOfferedAgain() {
        fixture("2026-11-14" to skipped(200))
        ask("set_day_coverage", """{"local_date":"2026-11-14","skipped":false}""", "Done.")
        assertEquals(DayCompleteness.complete, completeness()["2026-11-14"])
        assertTrue(review().days.isEmpty())
    }
}
