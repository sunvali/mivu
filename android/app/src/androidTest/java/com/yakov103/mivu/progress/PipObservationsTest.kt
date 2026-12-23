package com.yakov103.mivu.progress

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.DiaryProfile
import com.yakov103.mivu.diary.rollOverDay
import com.yakov103.mivu.progress.WeeklyLetter.Idea
import com.yakov103.mivu.progress.WeeklyLetter.Line
import java.io.File
import java.time.DayOfWeek
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.Instant
import java.util.Locale
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Ports of iOS PipNoticeLoadingTests and WeeklyLetterLoadingTests, on Thursday 2026-12-10 in a UTC diary, plus the words. */
class PipObservationsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val preferences = context.getSharedPreferences("pip-observations-test", Context.MODE_PRIVATE)
    private val resources = context.resources
    private val profile = DiaryProfile(UUID.randomUUID(), "Synthetic", "en", "UTC", "")
    private val now = Instant.parse("2026-12-10T12:00:00Z")
    private val today = "2026-12-10"
    private val short = PipNotice.ProteinShort(14, 14)
    private val pip = PipObservations(preferences, profile.id) { setOf(SATURDAY, SUNDAY) }
    private val log get() = PipNoticeStore(preferences).log(profile.id)
    private val mark get() = WeeklyLetterStore(preferences).mark(profile.id, "2026-12-06")
    private val locale = Locale.getDefault()
    private lateinit var db: DiaryDatabase

    @Before fun open() {
        Locale.setDefault(Locale.US)
        preferences.edit(commit = true) { clear() }
        File(context.filesDir, "profiles").deleteRecursively()
        db = DiaryDatabase.create(context, profile)
    }

    @After fun close() {
        Locale.setDefault(locale)
        preferences.edit(commit = true) { clear() }
        db.close()
        File(context.filesDir, "profiles").deleteRecursively()
    }

    @Test fun oneNoticeADay() {
        PipObservationFixture.history(db, now)
        assertEquals(short, pip.notice(db, now)?.notice)
        assertEquals(PipNoticeLog(today, listOf(PipNoticeLog.Shown(today, short))), log)
        assertEquals("The day is not scanned again", short, pip.notice(db, now)?.notice)
        assertEquals(1, log.shown.size)
    }

    @Test fun tooFewDaysOrNothingToSayIsQuiet() {
        PipObservationFixture.history(db, now, closedDays = 13)
        assertNull(pip.notice(db, now))
        assertEquals("A quiet day is still a scanned one", PipNoticeLog(today), log)
    }

    @Test fun aFailedReadTriesAgainLater() {
        PipObservationFixture.history(db, now)
        val failing = PipObservations(preferences, profile.id) { error("synthetic read failure") }
        assertTrue(runCatching { failing.notice(db, now) }.isFailure)
        assertEquals(PipNoticeLog(), log)
        assertEquals(short, pip.notice(db, now)?.notice)
    }

    @Test fun aUsedOfferIsRememberedAndCoachStillKnowsIt() {
        PipObservationFixture.history(db, now)
        pip.notice(db, now)
        pip.markOfferTapped(today)
        assertTrue(pip.notice(db, now)!!.offerTapped)
        assertEquals(short, pip.saved(today)?.notice)
    }

    @Test fun theSwitchStopsNoticesAndLettersAndScans() {
        PipObservationFixture.history(db, now)
        preferences.edit(commit = true) { putBoolean(PipNoticeStore.ENABLED, false) }
        assertNull(pip.notice(db, now))
        assertNull(pip.letter(db))
        assertEquals(PipNoticeLog(), log)
        preferences.edit(commit = true) { putBoolean(PipNoticeStore.ENABLED, true) }
        assertEquals(short, pip.notice(db, now)?.notice)
        preferences.edit(commit = true) { putBoolean(PipNoticeStore.ENABLED, false) }
        assertNull("Coach is not told either", pip.saved(today))
    }

    /** A new waking day starts at 04:00: until the day turns over, the old one is neither scanned nor carried forward. */
    @Test fun theDayTurnsAtTheCutoff() {
        PipObservationFixture.history(db, now)
        val before = Instant.parse("2026-12-11T03:59:00Z")
        val after = Instant.parse("2026-12-11T04:00:00Z")
        assertNull("An ended day is left for the next one", pip.notice(db, after))
        assertEquals(PipNoticeLog(), log)
        assertEquals("Past midnight it is still Thursday", short, pip.notice(db, before)?.notice)
        assertNull(db.rollOverDay(before))
        assertEquals("2026-12-11", db.rollOverDay(after)?.localDate)
        // The same kind rests for a week, so the new day has nothing to add.
        assertNull(pip.notice(db, after))
        assertEquals("2026-12-11", log.scanned)
        assertEquals(1, log.shown.size)
    }

    @Test fun anotherProfileNeverSeesIt() {
        PipObservationFixture.history(db, now)
        pip.notice(db, now)
        val other = PipObservations(preferences, UUID.randomUUID()) { emptySet<DayOfWeek>() }
        assertNull(other.saved(today))
    }

    @Test fun lastWeeksLetter() {
        PipObservationFixture.history(db, now)
        val (letter, mark) = pip.letter(db)!!
        assertEquals("2026-11-30" to "2026-12-06", letter.start to letter.end)
        assertEquals(listOf(Line.LoggedNear(7, 7), Line.Favourite("Synthetic bowl", 7), Line.ProteinSteady), letter.lines.take(3))
        assertEquals("The noisy weigh-ins average half a kilogram lower", -0.5, (letter.lines[3] as Line.Weight).kg, 0.001)
        assertEquals(Line.Idea(Idea.Protein), letter.lines[4])
        assertEquals(WeeklyLetterMark("2026-12-06"), mark)
    }

    /** Sunday's letter is still about the week before; Monday's, from 04:00, is about the week that just ended. */
    @Test fun theLetterTurnsOnMonday() {
        val sunday = Instant.parse("2026-12-06T12:00:00Z")
        PipObservationFixture.history(db, sunday)
        assertEquals("2026-11-29", pip.letter(db)?.first?.end)
        assertNull(db.rollOverDay(Instant.parse("2026-12-07T03:59:00Z")))
        assertEquals("2026-11-29", pip.letter(db)?.first?.end)
        assertNotNull(db.rollOverDay(Instant.parse("2026-12-07T04:00:00Z")))
        assertEquals("2026-12-06", pip.letter(db)?.first?.end)
    }

    @Test fun theMorningIsKeptOnceAndOpeningIsRemembered() {
        PipObservationFixture.history(db, now)
        val letter = pip.letter(db)!!.first
        pip.markLetterShown(letter, today)
        pip.markLetterShown(letter, "2026-12-11")
        assertEquals(today, mark.morningDay)
        pip.markLetterOpened(letter)
        assertEquals(WeeklyLetterMark("2026-12-06", opened = true, morningDay = today), mark)
        assertTrue(pip.letter(db)!!.second.opened)
        assertFalse("Next week's letter starts unread", WeeklyLetterStore(preferences).mark(profile.id, "2026-12-13").opened)
    }

    @Test fun anUnreadableLogReadsAsEmpty() {
        preferences.edit(commit = true) { putString(PipNoticeStore.KEY + profile.id, "not json") }
        assertEquals(PipNoticeLog(), log)
    }

    @Test fun theRegionDecidesTheWeekend() {
        assertEquals(setOf(FRIDAY, SATURDAY), weekendDays("IL"))
        assertEquals(setOf(SATURDAY, SUNDAY), weekendDays("US"))
        assertEquals(setOf(SATURDAY, SUNDAY), weekendDays(""))
    }

    // The words, as iOS's English catalog.

    private val everyNotice = listOf(PipNotice.WelcomeBack, PipNotice.BestWeek(6, 7), PipNotice.BetterWeek(5, 3), PipNotice.WeekendDrift(true),
        PipNotice.WeekendDrift(false), PipNotice.LateDinners(3), PipNotice.LateFirstMeal(4), PipNotice.ProteinShort(9, 12)) +
        DayOfWeek.entries.flatMap { listOf(PipNotice.WeekdayDrift(it, true), PipNotice.WeekdayDrift(it, false)) }

    @Test fun noticesReadAsOnIOS() {
        fun check(notice: PipNotice, text: String, title: String, message: String) {
            assertEquals(text, notice.text(resources))
            assertEquals(PipOffer(title, message), notice.offer(resources))
        }
        assertEquals("Good to see you again. Pick up from today?", PipNotice.WelcomeBack.text(resources))
        assertEquals("6 of 7 days near target. Your best week this month!", PipNotice.BestWeek(6, 7).text(resources))
        assertEquals("5 days near target this week, up from 3.", PipNotice.BetterWeek(5, 3).text(resources))
        check(PipNotice.WeekendDrift(true), "Weekends tend to run over for you.", "Plan a lighter weekend",
            "My weekends usually run over my calorie target. Help me plan a lighter one.")
        check(PipNotice.WeekendDrift(false), "Weekends tend to come in well under for you.", "Ideas to fill the weekend",
            "My weekends usually come in well under my calorie target. Give me easy ideas to reach it.")
        check(PipNotice.WeekdayDrift(DayOfWeek.THURSDAY, true), "Thursdays usually run over for you.", "Plan today with me",
            "This day of the week usually runs over my calorie target. Help me plan today.")
        check(PipNotice.WeekdayDrift(DayOfWeek.THURSDAY, false), "Thursdays usually come in well under for you.", "Easy ideas for today",
            "This day of the week usually comes in well under my calorie target. Give me easy ideas to reach it.")
        assertEquals("Sundays usually run over for you.", PipNotice.WeekdayDrift(SUNDAY, true).text(resources))
        assertEquals("Mondays usually come in well under for you.", PipNotice.WeekdayDrift(DayOfWeek.MONDAY, false).text(resources))
        check(PipNotice.LateDinners(3), "Your last meal came after 9:30 pm on 3 days this week.", "Earlier dinner ideas",
            "My last meal has been running late this week. Give me an idea for an earlier dinner.")
        check(PipNotice.LateFirstMeal(4), "Your first meal came after 1 pm on 4 days this week.", "A quick earlier option",
            "My first meal has been coming late this week. Suggest a quick earlier option.")
        check(PipNotice.ProteinShort(9, 12), "Protein came in short on 9 of your last 12 logged days.", "Easy ways to add protein",
            "My protein has been short of my target lately. Give me easy ways to add some.")
        assertEquals("Every notice has its own sentence", everyNotice.size, everyNotice.map { it.text(resources) }.toSet().size)
    }

    @Test fun theWordsCarryNoBlame() {
        val lines = listOf(Line.Logged(4), Line.LoggedNear(6, 5), Line.Favourite("Synthetic yogurt", 3), Line.ProteinUp, Line.ProteinSteady,
            Line.Weight(-0.4), Line.Weight(0.4), Line.WeightSteady) + Idea.entries.map(Line::Idea)
        val letters = lines.map { it.text(resources, "kg") }
        for (text in letters) for (word in listOf("streak", "in a row", "running", "only", "missed", "fail", "bad", "cheat", "should", "kcal")) {
            assertFalse("$text says $word", word in text.lowercase())
        }
        for (notice in everyNotice) for (text in listOf(notice.text(resources)) + notice.offer(resources).let { listOfNotNull(it?.title, it?.message) }) {
            // Skipping a day is the app's word for leaving it out; skipping meals would be blame.
            val banned = listOf("bad", "cheat", "fail", "streak") + if (notice is PipNotice.WelcomeBack || notice is PipNotice.HalfLogged) emptyList() else listOf("skip")
            for (word in banned) assertFalse("$text says $word", word in text.lowercase())
        }
        assertEquals("Your average weight is down 1.0 lb from the week before.", Line.Weight(-0.45359237).text(resources, "lb"))
    }
}
