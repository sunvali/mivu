package com.yakov103.mivu.diary

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.yakov103.mivu.coach.CoachContext
import com.yakov103.mivu.coach.CoachEngine
import com.yakov103.mivu.coach.CoachWrite
import java.io.File
import java.time.Instant
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Ports of ios/MivuTests/TimeZoneTravelTests.swift and TimeZoneSyncViewModelTests.swift. Synthetic diaries only. */
class TimeZoneTravelTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val opened = mutableListOf<DiaryDatabase>()

    @After fun clean() {
        opened.forEach { it.close() }
        File(context.filesDir, "profiles").deleteRecursively()
        DiaryRepository.preferences(context).edit().clear().commit()
    }

    private fun at(text: String) = Instant.parse(text)

    private fun ready(zone: String, at: String): Pair<DiaryDatabase, TrackingDay> {
        File(context.filesDir, "profiles").deleteRecursively()
        val db = DiaryDatabase.create(context, DiaryProfile(UUID.randomUUID(), "Synthetic", "en", zone, "")).also(opened::add)
        return db to db.startDay(at(at), db.head().revision)
    }

    private fun DiaryDatabase.move(zone: String) = head().profile.let { updateProfile(it.copy(timeZoneID = zone), it) }
    private fun DiaryDatabase.start(text: String) = startDay(at(text), head().revision)
    private fun DiaryDatabase.assigned(text: String) = dayAssignment(at(text))
    private fun food() = FoodItem(UUID.randomUUID(), "Synthetic apple", 1.0, "portion", NutritionValues(kcal = 95.0),
        NutritionProvenance.estimate, "Synthetic estimate", false, emptyMap())

    private fun DiaryDatabase.turn(at: String): CoachTurn {
        val h = head()
        return captureCoachSubmission(CoachSubmissionPayload(UUID.randomUUID(), "Synthetic apple", emptyList(),
            CoachCaptureContext(at(at), h.profile.timeZoneID, h.activeDayID, h.previousDayConfirmedAt, h.activeConversationSegmentID)), h.revision)
    }

    private fun DiaryDatabase.log(date: String, at: String): DiaryMeal {
        val receipt = applyCoachWrites(turn(at).id, listOf(CoachWrite.Food(date, listOf(food()), null)), at = at(at)).single()
        return read { it.meal(receipt.mealID!!) }!!
    }

    @Test fun telAvivToNewYorkKeepsTheDayUntilFourAMNewYork() {
        val (db, day) = ready("Asia/Jerusalem", "2026-11-17T08:00:00Z")
        db.move("America/New_York")
        assertEquals(DayAssignment.Existing(day.id), db.assigned("2026-11-17T20:00:00Z"))
        assertEquals(DayAssignment.Existing(day.id), db.assigned("2026-11-18T05:00:00Z")) // midnight in New York
        assertNull(db.rollOverDay(at("2026-11-18T08:59:59Z")))
        assertEquals(DayAssignment.NewDay, db.assigned("2026-11-18T09:00:00Z"))
        val next = db.rollOverDay(at("2026-11-18T09:00:00Z"))!!
        assertEquals("2026-11-18" to "America/New_York", next.localDate to next.timeZoneID)
        assertEquals(day, db.read { it.day(day.id) })
    }

    @Test fun telAvivToTokyoStartsTheTokyoDate() {
        val (db) = ready("Asia/Jerusalem", "2026-11-17T16:00:00Z")
        db.move("Asia/Tokyo")
        assertEquals(DayAssignment.NewDay, db.assigned("2026-11-18T04:00:00Z"))
        assertEquals("2026-11-18", db.start("2026-11-18T04:00:00Z").localDate)
    }

    @Test fun tokyoToHonoluluNeverGoesBackADate() {
        val (db, day) = ready("Asia/Tokyo", "2026-11-18T00:00:00Z")
        db.move("Pacific/Honolulu")
        assertEquals(DayAssignment.Existing(day.id), db.assigned("2026-11-18T06:00:00Z"))
        assertEquals(DayAssignment.Existing(day.id), db.assigned("2026-11-19T13:59:59Z"))
        assertEquals(DayAssignment.NewDay, db.assigned("2026-11-19T14:00:00Z"))
        // Coach's "today" is still the open day, though the local date is behind it.
        assertEquals(day.id, db.log("2026-11-17", "2026-11-18T06:00:00Z").dayID)
        assertEquals("2026-11-19", db.start("2026-11-18T06:00:00Z").localDate)
    }

    @Test fun threeZonesStayOneTravelDay() {
        val (db, day) = ready("Asia/Jerusalem", "2026-11-17T05:00:00Z")
        fun summary() = db.diaryWeek("2026-11-17", "2026-11-17").single()
        val breakfast = db.log("2026-11-17", "2026-11-17T05:30:00Z")
        assertFalse(summary().isTravelDay)
        db.move("Europe/Berlin")
        val lunch = db.log("2026-11-17", "2026-11-17T12:00:00Z")
        db.move("America/New_York")
        val dinner = db.log("2026-11-17", "2026-11-17T23:00:00Z")
        val late = db.log("2026-11-17", "2026-11-18T06:00:00Z") // 01:00 in New York
        assertEquals(listOf("Asia/Jerusalem", "Europe/Berlin", "America/New_York", "America/New_York"), listOf(breakfast, lunch, dinner, late).map { it.timeZoneID })
        assertEquals(setOf(day.id), setOf(breakfast, lunch, dinner, late).map { it.dayID }.toSet())
        assertTrue(summary().isTravelDay)
        assertEquals(1, db.read { it.days() }.size)
        assertEquals(true, db.progressRange("2026-11-17", 7, includeDailyReports = true).dailyReports!!.last().isTravelDay)
    }

    @Test fun travelDateWritesReuseTheDayAndRecordTheirZone() {
        val (db, day) = ready("Asia/Jerusalem", "2026-11-17T08:00:00Z")
        db.move("America/New_York")
        assertEquals(day.id, db.recordWeight(70.0, at = at("2026-11-17T20:00:00Z")).dayID)
        val eaten = at("2026-11-17T20:00:00Z")
        val manual = ManualNutritionPayload(db.head().profile.id, UUID.randomUUID(), UUID.randomUUID(), ManualNutritionOperation.create,
            db.prepareManualNutritionTarget(ManualNutritionDayChoice.Current, eaten), eaten, eaten, MealTimePrecision.exact, null,
            listOf(food().copy(provenance = NutritionProvenance.user)))
        assertEquals("America/New_York", db.saveManualNutrition(manual, db.head().revision).meal.timeZoneID)
        val captured = db.captureProjection("dinner", emptyList(), false, day.id, eaten, expectedRevision = db.head().revision)
        assertEquals("America/New_York", captured.timeZoneID)
        // 22:00 in New York is already Nov 18 in the day's own zone.
        val dinner = at("2026-11-18T03:00:00Z")
        db.moveMeal(captured.id, day.id, dinner)
        assertEquals(dinner, db.read { it.meal(captured.id) }!!.eatenAt)
        for (outside in listOf("2026-11-16T10:00:00Z", "2026-11-18T09:00:00Z")) {
            try { db.moveMeal(captured.id, day.id, at(outside)); fail("accepted $outside") } catch (_: DiaryError.InvalidData) {}
        }
        assertEquals(1, db.read { it.days() }.size)
    }

    @Test fun coachTurnFromTelAvivAppliesAfterLanding() {
        val (db, day) = ready("Asia/Jerusalem", "2026-11-17T08:00:00Z")
        val turn = db.turn("2026-11-17T09:00:00Z")
        db.move("America/New_York")
        val receipt = db.applyCoachWrites(turn.id, listOf(CoachWrite.Food("2026-11-17", listOf(food()), null)), at = at("2026-11-17T20:00:00Z")).single()
        assertEquals(day.id, receipt.dayID)
        assertEquals("Asia/Jerusalem", db.read { it.meal(receipt.mealID!!) }!!.timeZoneID)
    }

    @Test fun coachIsToldAboutTheTravelDay() {
        val day = TrackingDay(UUID.randomUUID(), "2026-11-17", "Asia/Jerusalem", at("2026-11-17T08:00:00Z"), DayCompleteness.unknown)
        fun text(zone: String) = CoachEngine.wakingDayInstruction(CoachContext(DiaryProfile(UUID.randomUUID(), "Synthetic", "en", zone, ""),
            at("2026-11-17T21:30:00Z"), zone, day.id, listOf(day), emptyList(), emptyList(), emptyList()))
        assertTrue(text("America/New_York"), text("America/New_York").endsWith("Local time 16:30 in New York; arrived from Jerusalem today; " +
            "the open diary day is 2026-11-17. Times the person mentions are local."))
        assertFalse(text("Asia/Jerusalem").contains("Local time"))
    }

    @Test fun citiesAreLocalized() {
        assertEquals("New York", TimeZoneSync.city("America/New_York", Locale.ENGLISH))
        assertEquals("Нью-Йорк", TimeZoneSync.city("America/New_York", Locale.forLanguageTag("ru")))
        assertEquals("UTC", TimeZoneSync.city("UTC"))
        assertEquals("GMT+5", TimeZoneSync.city("Etc/GMT+5", Locale.forLanguageTag("ru")))
    }

    @Test fun followingThePhoneAnnouncesKeepsAndReturns() = runBlocking {
        File(context.filesDir, "profiles").deleteRecursively()
        val repository = DiaryRepository(context) { c, p -> DiaryDatabase.create(c, p.copy(timeZoneID = "Asia/Jerusalem")) }
        val id = (repository.bootstrap() as Bootstrap.Ready).profileID
        val db = repository.database(id).also(opened::add)
        var phone = "Asia/Jerusalem"
        val zones = repository.timeZones.apply { deviceZone = { phone } }
        val noon = at("2026-11-17T17:00:00Z")
        fun zone() = db.head().profile.timeZoneID

        zones.sync(id, noon)
        assertEquals(null to false, zones.view.value!!.notice to zones.view.value!!.isAway)
        phone = "America/New_York"
        zones.sync(id, noon)
        assertEquals("America/New_York", zone())
        assertEquals("Asia/Jerusalem", zones.view.value!!.notice!!.from)
        zones.sync(id, noon) // not told yet: it stays
        assertEquals("Asia/Jerusalem", zones.view.value!!.notice!!.from)

        zones.keepPrevious(id)
        assertEquals("Asia/Jerusalem", zone())
        assertTrue(zones.view.value!!.isAway && zones.view.value!!.notice == null)
        zones.sync(id, noon.plusSeconds(86_400))
        assertEquals("Asia/Jerusalem", zone())

        zones.follow(id) // "Use New York time"
        assertEquals("America/New_York", zone())
        assertFalse(zones.view.value!!.isAway)
        zones.markNoticeShown(id)
        zones.sync(id, noon.plusSeconds(90_000))
        assertNull(zones.view.value!!.notice)
        zones.pin(id, "Asia/Tokyo")
        zones.sync(id, noon.plusSeconds(100_000))
        assertEquals("Asia/Tokyo", zone())
    }
}
