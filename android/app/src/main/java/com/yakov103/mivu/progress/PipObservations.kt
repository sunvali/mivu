package com.yakov103.mivu.progress

import android.app.LocaleManager
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Resources
import android.icu.util.Calendar
import android.icu.util.ULocale
import android.os.Build
import com.yakov103.mivu.diary.DayAssignment
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.TrackingDay
import com.yakov103.mivu.diary.dayAssignment
import com.yakov103.mivu.diary.halfLoggedDayCount
import com.yakov103.mivu.diary.loggedDayCount
import com.yakov103.mivu.diary.progressRange
import com.yakov103.mivu.diary.recentMeals
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * What Pip noticed in one diary (iOS `DiaryViewModel`'s notice and letter loading), for Today, Progress and Coach. The saved
 * log and mark are the only state, so every screen agrees. Reads the diary: call off the main thread.
 */
class PipObservations(private val preferences: SharedPreferences, private val profileID: UUID, private val weekend: () -> Set<DayOfWeek>) {
    constructor(repository: DiaryRepository, profileID: UUID) : this(repository.preferences, profileID, { weekendDays(repository.context) })

    private val notices = PipNoticeStore(preferences)
    private val letters = WeeklyLetterStore(preferences)

    /** Emits when the switch, the notice log or the letter's mark changes. */
    val changes: Flow<Unit> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == PipNoticeStore.ENABLED || key == PipNoticeStore.KEY + profileID || key == WeeklyLetterStore.KEY + profileID) trySend(Unit)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /** Today's notice in the log, shown or already used; null with the switch off. Coach is told this one. */
    fun saved(today: String): PipNoticeLog.Shown? =
        if (!PipNoticeStore.enabled(preferences)) null else notices.log(profileID).shown.lastOrNull { it.localDate == today }

    /** [saved], after the day's one scan. A day the cutoff already ended is not scanned: the next one is about to start. */
    fun notice(db: DiaryDatabase, now: Instant = Instant.now()): PipNoticeLog.Shown? {
        if (!PipNoticeStore.enabled(preferences)) return null
        val day = activeDay(db) ?: return null
        val today = day.localDate
        if (notices.log(profileID).scanned != today && db.dayAssignment(now) is DayAssignment.Existing) {
            val candidates = candidates(db, today, now) // a failed read throws here and leaves the day unscanned, so it is tried again
            val log = notices.log(profileID)
            val chosen = PipNotices.choose(candidates, log.shown, today)
            notices.save(log.copy(scanned = today, shown = log.shown + listOfNotNull(chosen?.let { PipNoticeLog.Shown(today, it) })), profileID)
        }
        return saved(today)
    }

    fun markOfferTapped(today: String) {
        val log = notices.log(profileID)
        notices.save(log.copy(shown = log.shown.map { if (it.localDate == today) it.copy(offerTapped = true) else it }), profileID)
    }

    /** Pip's letter about the last full week with its mark; null without enough of a week, or with the switch off. */
    fun letter(db: DiaryDatabase): Pair<WeeklyLetter, WeeklyLetterMark>? {
        if (!PipNoticeStore.enabled(preferences)) return null
        val week = WeeklyLetter.week((activeDay(db) ?: return null).localDate)
        // The week and the week before in one 30-day report, plus the week's meals.
        // shortcut: recentMeals returns the newest 60, so a week with more undercounts the favourite food; count in SQL if that ever shows.
        val progress = db.progressRange(week.last(), 30, includeDailyReports = true)
        val letter = WeeklyLetter.compose(week, progress.dailyReports.orEmpty(), progress.weight.changeFromSevenDaysAgoKg,
            db.recentMeals(week.first(), week.last())) ?: return null
        return letter to letters.mark(profileID, letter.end)
    }

    fun markLetterOpened(letter: WeeklyLetter) = letters.save(letters.mark(profileID, letter.end).copy(opened = true), profileID)

    /** The morning card carries a letter on the first day it is on screen, so [today] is kept once. */
    fun markLetterShown(letter: WeeklyLetter, today: String) {
        val mark = letters.mark(profileID, letter.end)
        if (mark.morningDay == null) letters.save(mark.copy(morningDay = today), profileID)
    }

    private fun activeDay(db: DiaryDatabase): TrackingDay? = db.read { tx -> tx.head.activeDayID?.let(tx::day) }

    private fun candidates(db: DiaryDatabase, today: String, now: Instant): List<PipNotice> {
        val logged = db.loggedDayCount()
        if (logged < PipNotices.MINIMUM_DAYS) return emptyList()
        val yesterday = LocalDate.parse(today).minusDays(1)
        val progress = db.progressRange(yesterday.toString(), 30, includeDailyReports = true)
        val meals = db.recentMeals(yesterday.minusDays(6).toString(), yesterday.toString())
        return PipNotices.candidates(PipNoticeInput(today, progress.dailyReports.orEmpty(), meals, logged,
            ZoneId.of(db.head().profile.timeZoneID, ZoneId.SHORT_IDS), weekend(), db.halfLoggedDayCount(now)))
    }
}

/** The weekend where the person lives: the phone's region decides, not the app's language. */
internal fun weekendDays(context: Context): Set<DayOfWeek> {
    val region = if (Build.VERSION.SDK_INT >= 33) context.getSystemService(LocaleManager::class.java).systemLocales[0]
        else Resources.getSystem().configuration.locales[0]
    return weekendDays(region.country)
}

internal fun weekendDays(country: String): Set<DayOfWeek> {
    val week = Calendar.getInstance(ULocale("und", country.ifEmpty { "001" })).weekData
    // ICU counts Sunday as 1.
    return generateSequence(week.weekendOnset) { if (it == week.weekendCease) null else it % 7 + 1 }
        .map { DayOfWeek.of((it + 5) % 7 + 1) }.toSet()
}
