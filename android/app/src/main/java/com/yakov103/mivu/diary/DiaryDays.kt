package com.yakov103.mivu.diary

import android.content.SharedPreferences
import androidx.core.content.edit
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import android.content.res.Resources
import com.yakov103.mivu.R
import com.yakov103.mivu.locale

// Ports of ios/Mivu/Diary/DiaryDatabaseMealMutations.swift (startDay, resolveDay, activateDay, newDayLabel,
// resolveDayChoices, diaryDateLabel, wakingDateLabel, DayCutoff) and dayAssignment (DiaryDatabaseManualNutrition.swift).

sealed interface DayAssignment {
    data class Existing(val id: UUID) : DayAssignment
    object NewDay : DayAssignment
}

/** iOS `DayCutoff`: the hour a new waking day starts, a per-device preference (default 4 AM). */
object DayCutoff {
    const val KEY = "dayStartHour"
    @Volatile var hour: Int = 4

    fun load(prefs: SharedPreferences) { hour = prefs.getInt(KEY, 4).coerceIn(0, 8) }

    fun set(prefs: SharedPreferences, hour: Int) {
        this.hour = hour.coerceIn(0, 8)
        prefs.edit { putInt(KEY, this@DayCutoff.hour) }
    }
}

fun diaryDateLabel(at: Instant, zone: String): String = at.atZone(ZoneId.of(zone, ZoneId.SHORT_IDS)).toLocalDate().toString()

/** The waking day an instant belongs to: before the cutoff hour it still counts for the previous date. */
fun wakingDateLabel(at: Instant, zone: String, cutoffHour: Int = DayCutoff.hour): String {
    // The local clock hour, not a fixed offset, so daylight-saving mornings keep the cutoff.
    val local = at.atZone(ZoneId.of(zone, ZoneId.SHORT_IDS))
    return local.toLocalDate().minusDays(if (local.hour < cutoffHour) 1 else 0).toString()
}

/** The instant after its Swift Date (Double) round trip: the value a stored row reads back as. */
internal val Instant.stored: Instant get() = SwiftJson.decodeFromJsonElement(SwiftDate, SwiftJson.encodeToJsonElement(SwiftDate, this))

internal fun DiaryDatabase.Tx.trackingDay(id: UUID) = day(id) ?: throw DiaryError.NotFound

fun DiaryDatabase.startDay(at: Instant, expectedRevision: Long): TrackingDay = transaction(expectedRevision) { it.startDay(at) }

fun DiaryDatabase.dayAssignment(at: Instant): DayAssignment = read { it.dayAssignment(at) }

/**
 * iOS `rollOverDay`: starts the new waking day once the cutoff has passed, so logging never has to ask which day. Null when
 * there is no active day or it still covers [at]. A write that raced this one is retried once.
 */
fun DiaryDatabase.rollOverDay(at: Instant): TrackingDay? {
    val roll = {
        transaction(head().revision) { tx ->
            if (tx.head.activeDayID == null || tx.dayAssignment(at) is DayAssignment.Existing) null else tx.startDay(at)
        }
    }
    return try { roll() } catch (_: DiaryError.StaleRevision) { roll() }
}

/** iOS `wakingDayTitle`: "Yesterday" for the day before [relativeTo], otherwise e.g. "Tue, Oct 20". */
fun wakingDayTitle(resources: Resources, localDate: String, relativeTo: String? = null): String {
    val date = runCatching { LocalDate.parse(localDate) }.getOrElse { return localDate }
    if (relativeTo != null && runCatching { LocalDate.parse(relativeTo) }.getOrNull() == date.plusDays(1)) return resources.getString(R.string.yesterday_title)
    return date.format(DateTimeFormatter.ofPattern(resources.getString(R.string.diary_date_waking), resources.locale))
}

internal fun DiaryDatabase.Tx.startDay(at: Instant): TrackingDay {
    val day = resolveDay(newDayLabel(at), head.profile.timeZoneID, at)
    activateDay(day)
    resolveDayChoices(at, day.id)
    return day
}

internal fun DiaryDatabase.Tx.dayAssignment(at: Instant): DayAssignment {
    val id = head.activeDayID ?: return DayAssignment.NewDay
    // The active day holds until the cutoff passes; then the next activity starts a new day, so logging never asks.
    val day = trackingDay(id)
    val zone = head.profile.timeZoneID
    return if (day.localDate >= wakingDateLabel(at, zone)) DayAssignment.Existing(id) else DayAssignment.NewDay
}

/**
 * The waking date, unless the active day already covers it: then an explicit start before the cutoff opens the calendar date.
 * Never back a date (flying west); the active date itself stays, so a repeated start is idempotent.
 */
internal fun DiaryDatabase.Tx.newDayLabel(at: Instant): String {
    val zone = head.profile.timeZoneID
    val waking = wakingDateLabel(at, zone)
    val active = head.activeDayID?.let { trackingDay(it) }
    if (active == null || active.localDate < waking) return waking
    return diaryDateLabel(at, zone).takeIf { it >= active.localDate } ?: LocalDate.parse(active.localDate).plusDays(1).toString()
}

/** One day per date, whatever zone it was opened in; duplicates from older data resolve to the active day, then the earliest. */
internal fun DiaryDatabase.Tx.dayForDate(localDate: String): TrackingDay? {
    val days = days().filter { it.localDate == localDate }
    return days.firstOrNull { it.id == head.activeDayID } ?: days.minByOrNull { it.startAt }
}

internal fun DiaryDatabase.Tx.resolveDay(localDate: String, timeZoneID: String, at: Instant, newDayID: UUID? = null): TrackingDay {
    dayForDate(localDate)?.let {
        if (newDayID != null && newDayID != it.id) throw DiaryError.InvalidData("day")
        return it
    }
    if (newDayID != null && day(newDayID) != null) throw DiaryError.InvalidData("day")
    return TrackingDay(newDayID ?: UUID.randomUUID(), localDate, timeZoneID, at.stored, DayCompleteness.unknown).also(::putDay)
}

internal fun DiaryDatabase.Tx.activateDay(day: TrackingDay) {
    if (day(day.id) != day) throw DiaryError.InvalidData("day")
    if (head.activeDayID != day.id) {
        // As iOS: the new conversation's ID is not the current one nor any indexed segment.
        var boundary = UUID.randomUUID()
        while (boundary == head.activeConversationSegmentID || coachSegmentExists(boundary)) boundary = UUID.randomUUID()
        head = head.copy(activeDayID = day.id, activeConversationSegmentID = boundary)
    }
    head = head.copy(previousDayConfirmedAt = null)
}

internal fun DiaryDatabase.Tx.resolveDayChoices(at: Instant, dayID: UUID) {
    for (row in coachTurnsWithoutPhotos()) {
        if (row.needsDayChoice != true || row.state != CoachTurnState.needsClarification) continue
        if (diaryDateLabel(row.capturedAt, row.captureTimeZoneID) == diaryDateLabel(at, row.captureTimeZoneID)) {
            val turn = coachTurn(row.id) ?: throw DiaryError.InvalidData("coach turn")
            putCoachTurn(turn.copy(resolvedDayID = dayID, needsDayChoice = null))
        }
    }
}
