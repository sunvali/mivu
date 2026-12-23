@file:UseSerializers(SwiftUUID::class)

package com.yakov103.mivu.diary

import com.yakov103.mivu.coach.coachJSON
import com.yakov103.mivu.coach.count
import com.yakov103.mivu.coach.ids
import com.yakov103.mivu.coach.swiftRounded
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

// Ports of ios/Mivu/Progress/DayReview.swift and ios/Mivu/Diary/DiaryDatabaseDayReview.swift.

/** Days that look missed or only half logged, as one Coach reply lists them. The app finds and counts them; the model never judges a day. */
@Serializable
data class DayReview(
    /** The dates that were checked, inclusive. */
    val from: String,
    val to: String,
    /** Oldest first. */
    val days: List<Day>,
    /** Null while the list waits for the person, and again after Undo. */
    val outcome: Outcome? = null,
    val undone: Boolean? = null,
) {
    /** [kcal] is null without food, or when a food's calories are unknown. */
    @Serializable data class Day(val localDate: String, val mealCount: Int, val kcal: Double? = null)

    /** What a skip changed, kept so Undo restores exactly that. */
    @Serializable
    data class Outcome(
        val skipped: List<String> = emptyList(),
        /** Days the person unticked; with food they are remembered as real. */
        val kept: List<String> = emptyList(),
        /** Earlier completeness per day row, where it was not `unknown`. */
        val before: Map<String, DayCompleteness> = emptyMap(),
        /** Day rows the skip added for dates that had none; Undo removes them again. */
        val added: List<String> = emptyList(),
        /** The average of the last 30 days, when this changed it. */
        val averageBefore: Double? = null,
        val averageAfter: Double? = null,
    )

    /** What a stored or restored turn may hold: a card stays bounded however it arrived. */
    val isValid: Boolean get() {
        val dates = days.map { it.localDate }.toSet()
        val touched = outcome?.let { it.skipped + it.kept }.orEmpty()
        return days.size in 1..MAXIMUM_DAYS && dates.size == days.size && (dates + from + to).all(::validLocalDate) &&
            days.all { it.mealCount >= 0 && it.kcal?.isFinite() != false } &&
            touched.toSet().size == touched.size && dates.containsAll(touched) &&
            (outcome?.before?.size ?: 0) <= 2 * MAXIMUM_DAYS && (outcome?.added?.size ?: 0) <= MAXIMUM_DAYS
    }

    /** The tool result of `review_days`. Numbers Pip repeats in prose are grounded by it. */
    fun output(): String {
        val (empty, logged) = days.partition { it.mealCount == 0 }
        return coachJSON(Listed.serializer(), Listed(shown = days.isNotEmpty(), checked_from = from, checked_to = to, count = days.size,
            first_date = days.firstOrNull()?.localDate,
            little_logged = logged.take(60).map { Listed.Logged(it.localDate, it.mealCount, it.kcal?.let(::swiftRounded)) },
            nothing_logged_count = empty.size, nothing_logged = modelDates(empty.map { it.localDate })))
    }

    /** How a later message reads this card, so "undo that" finds its key. */
    fun line(turnID: UUID): String {
        if (outcome == null) return "[days to skip shown, ${if (undone == true) "undone, all count again" else "nothing skipped yet"}: " +
            "${modelDates(days.map { it.localDate }).joinToString(", ")}]"
        val kept = if (outcome.kept.isEmpty()) "" else "; kept as real: " + modelDates(outcome.kept).joinToString(", ")
        return "[skipped days key=${operationKey(turnID)}: ${modelDates(outcome.skipped).joinToString(", ")}$kept]"
    }

    companion object {
        const val MAXIMUM_DAYS = 366

        /** Consecutive dates as first and last, oldest first. */
        fun runs(dates: List<String>): List<Pair<String, String>> = dates.sorted().fold(emptyList()) { runs, date ->
            val last = runs.lastOrNull()
            if (last != null && shift(last.second, 1) == date) runs.dropLast(1) + (last.first to date) else runs + (date to date)
        }

        fun modelDates(dates: List<String>) = runs(dates).map { (first, last) -> if (first == last) first else "$first to $last" }

        fun operationKey(turnID: UUID) = "${turnID.swift}/skip_days"

        /** The turn whose skip this key names; the model may send the turn's key or one write's longer key. */
        fun turnID(operationKey: String): UUID? = operationKey.split("/", limit = 3)
            .let { if (it.size > 1 && it[1] == "skip_days") swiftUUID(it[0]) else null }

        const val REVIEW_DESCRIPTION = "Find days that look missed (nothing logged) or only half logged, and show them on a card where the person unticks days that were real and skips the rest with one tap. Read-only: it skips nothing by itself. Dates are inclusive; null dates check the last 30 days. Today, days before the first log and days already skipped are never included."
        const val SKIP_DESCRIPTION = "Skip past days right away so they stay out of averages; their food is kept. only_unfinished true finds and skips just the missed and half-logged days of the period, null dates meaning the last 30 days. only_unfinished false skips every day from from_date to to_date, which are then required. keep_dates lists days inside the period that the person said were real. undo_change with the returned undo_key restores all of them."

        /** Joined to the stable rules of every request that offers the tools; it never changes, so the cacheable prefix holds. */
        const val INSTRUCTION = "Skipping days: a skipped day keeps its food and stays out of averages and statistics. Asking to cancel, ignore, skip, exclude, remove or clear days means skip them; never delete meals for it. The app decides which days were missed or only half logged, so never list or judge them yourself from the context. To see, check, choose or go through such days, call review_days: the app shows the list with its own button, so say in one short line what it found, invite them to untick days that were real, and never ask for a confirmation in words. To find and skip them in one go, such as detect my missing or half days and ignore them, call skip_days with only_unfinished true at once, without asking first. Past dates they name, such as cancel December 3 to 9, are skip_days with only_unfinished false and those dates, one call per separate period. Leave the dates null when they name no period. Today, and counting a skipped day again, use set_day_coverage. When they only say they missed logging or were away for days, offer to find those days in one short line and skip nothing yet. "
    }
}

// The model reads these keys, so they are spelled as iOS sends them.
@Suppress("PropertyName") @Serializable
private data class Listed(val saved: Boolean = false, val shown: Boolean, val checked_from: String, val checked_to: String, val count: Int,
    val first_date: String?, val little_logged: List<Logged>, val nothing_logged_count: Int, val nothing_logged: List<String>) {
    @Serializable data class Logged(val date: String, val meals: Int, val kcal: Double?)
}

@Suppress("PropertyName") @Serializable
private data class Skipped(val saved: Boolean, val skipped_count: Int, val skipped: List<String>, val kept_as_real: List<String>,
    val checked_from: String, val checked_to: String, val undo_key: String? = null, val average_kcal_before: Double? = null,
    val average_kcal_after: Double? = null)

private const val LOCAL_DATE = "json_extract(CAST(payload AS TEXT), '$.localDate')"

private fun shift(date: String, days: Long) = LocalDate.parse(date).plusDays(days).toString()

/** One calendar date with its day rows; several can share a date after a zone change. */
private class LoggedDay(val localDate: String, val rows: List<TrackingDay>, val mealCount: Int, val isPending: Boolean,
    /** What Progress counts: the foods whose calories are known. */
    val countedKcal: Double?, hasUnknownKcal: Boolean) {
    val isSkipped = rows.isNotEmpty() && rows.all { it.completeness == DayCompleteness.untracked }
    val isConfirmed = rows.any { it.completeness == DayCompleteness.complete }
    val listed = DayReview.Day(localDate, mealCount, if (hasUnknownKcal) null else countedKcal)
}

/** Every date from [from] through [to], oldest first, whether or not a day exists for it. */
private fun DiaryDatabase.Tx.loggedDays(from: String, to: String): List<LoggedDay> {
    val byDate = boundedRecords("day", TrackingDay.serializer(), "$LOCAL_DATE BETWEEN ? AND ?", listOf(from, to), "ordinal", 10_000).groupBy { it.localDate }
    return generateSequence(from) { shift(it, 1) }.takeWhile { it <= to }.map { date ->
        val rows = byDate[date].orEmpty()
        val meals = rows.flatMap { dayMeals(it.id) }
        val saved = meals.filter { it.revision > 0 }
        val kcal = saved.flatMap { it.items }.map { it.nutrition.kcal }
        LoggedDay(date, rows, saved.size, meals.any { it.hasUnresolvedInput }, kcal.filterNotNull().takeIf { it.isNotEmpty() }?.sum(), null in kcal)
    }.toList()
}

private fun DiaryDatabase.Tx.today(now: Instant): String {
    val waking = wakingDateLabel(now, head.profile.timeZoneID)
    // The open day can trail the clock before it rolls over, or lead it after flying west.
    return head.activeDayID?.let { minOf(trackingDay(it).localDate, waking) } ?: waking
}

private fun LoggedDay.isOpen(head: Head) = rows.any { it.id == head.activeDayID }

/**
 * The period's days that are not skipped yet; with [onlyUnfinished], those with nothing logged or under half of that day's
 * calorie target. Never today, never before the first log, at most a year back.
 */
private fun DiaryDatabase.Tx.dayReview(from: String?, to: String?, onlyUnfinished: Boolean, now: Instant): DayReview {
    val yesterday = shift(today(now), -1)
    val last = minOf(to ?: yesterday, yesterday)
    val firstLogged = query("SELECT MIN(json_extract(CAST(d.payload AS TEXT), '$.localDate')) FROM day d WHERE EXISTS (SELECT 1 FROM meal m " +
        "WHERE m.parent = d.id AND json_extract(CAST(m.payload AS TEXT), '$.revision') > 0)", emptyList()) { it.moveToFirst(); it.getString(0) }
    val first = maxOf(from ?: shift(last, -29), firstLogged ?: last, shift(yesterday, 1L - DayReview.MAXIMUM_DAYS))
    if (firstLogged == null || first > last) return DayReview(minOf(first, last), last, emptyList())
    val goals = goals()
    val days = loggedDays(first, last).filter { day ->
        if (day.isSkipped || day.isOpen(head)) return@filter false
        if (!onlyUnfinished) return@filter true
        if (day.isPending || day.isConfirmed) return@filter false
        if (day.mealCount == 0) return@filter true
        val kcal = day.listed.kcal
        val target = goalOn(day.localDate, goals)?.targets?.kcal
        kcal != null && target != null && target > 0 && kcal * 2 < target
    }
    return DayReview(first, last, days.map { it.listed })
}

/** As Progress shows it: the mean of closed days with known calories in the 30 days ending today. */
private fun DiaryDatabase.Tx.monthAverage(now: Instant): Double? {
    val end = today(now)
    return loggedDays(shift(end, -29), end).filter { !it.isSkipped && !it.isOpen(head) }.mapNotNull { it.countedKcal }
        .takeIf { it.isNotEmpty() }?.average()
}

/** Marks the days and returns what they were, joined to an earlier skip of the same turn so one Undo covers both. The caller stores it. */
private fun DiaryDatabase.Tx.commitSkip(found: DayReview, keep: Set<String>, turn: CoachTurn, now: Instant): DayReview {
    val averageBefore = monthAverage(now)
    val (kept, skipped) = found.days.map { it.localDate }.partition(keep::contains)
    val before = mutableMapOf<String, DayCompleteness>()
    val added = mutableListOf<String>()
    val zone = head.profile.timeZoneID
    val stored = found.days.firstOrNull()?.let { first ->
        boundedRecords("day", TrackingDay.serializer(), "$LOCAL_DATE BETWEEN ? AND ?", listOf(first.localDate, found.days.last().localDate), "ordinal", 10_000)
    }.orEmpty().groupBy { it.localDate }
    putDays(found.days.flatMap { day ->
        val isKept = day.localDate in keep
        val rows = stored[day.localDate].orEmpty()
        rows.filter { it.completeness != DayCompleteness.unknown }.forEach { before[it.id.swift] = it.completeness }
        // An empty day the person keeps has nothing to count, so it stays as it was.
        if (isKept && day.mealCount == 0) return@flatMap emptyList()
        rows.ifEmpty {
            listOf(TrackingDay(UUID.randomUUID(), day.localDate, zone, diaryDateOnlyInstant(day.localDate, zone).stored, DayCompleteness.unknown))
                .onEach { added += it.id.swift }
        }.map { it.copy(completeness = if (isKept) DayCompleteness.complete else DayCompleteness.untracked) }
    })
    val outcome = DayReview.Outcome(skipped, kept, before, added, averageBefore, monthAverage(now))
    val earlier = turn.dayReview
    val prior = earlier?.outcome ?: return found.copy(outcome = outcome, undone = null)
    return DayReview(minOf(earlier.from, found.from), maxOf(earlier.to, found.to), (earlier.days + found.days).sortedBy { it.localDate },
        outcome.copy(skipped = (prior.skipped + skipped).sorted(), kept = (prior.kept + kept).sorted(), before = before + prior.before,
            added = added + prior.added, averageBefore = prior.averageBefore))
}

/** Coach's own skip; returns the tool result. */
internal fun DiaryDatabase.Tx.skipDays(from: String?, to: String?, onlyUnfinished: Boolean, keep: Set<String>, turnID: UUID, now: Instant): String {
    val turn = coachTurnWithoutPhotos(turnID) ?: throw DiaryError.NotFound
    // A day an earlier period of this message kept is settled.
    val settled = turn.dayReview?.outcome?.kept.orEmpty().toSet()
    val found = dayReview(from, to, onlyUnfinished, now).let { r -> r.copy(days = r.days.filter { it.localDate !in settled }) }
    if (found.days.isEmpty()) return coachJSON(Skipped.serializer(), Skipped(false, 0, emptyList(), emptyList(), found.from, found.to))
    val review = commitSkip(found, keep, turn, now)
    putDayReview(turnID, review)
    val (kept, skipped) = found.days.map { it.localDate }.partition(keep::contains)
    return coachJSON(Skipped.serializer(), Skipped(true, skipped.size, DayReview.modelDates(skipped), DayReview.modelDates(kept), found.from, found.to,
        DayReview.operationKey(turnID), review.outcome?.averageBefore?.let(::swiftRounded), review.outcome?.averageAfter?.let(::swiftRounded)))
}

/** Restores each day only while it is still as the skip left it; returns the dates that count again. */
internal fun DiaryDatabase.Tx.undoDaySkip(turnID: UUID): List<String> {
    val review = coachTurnWithoutPhotos(turnID)?.dayReview ?: throw DiaryError.NotFound
    val outcome = review.outcome ?: throw DiaryError.StaleRevision
    putDayReview(turnID, review.copy(outcome = null, undone = true))
    // A diary that names a missing day can be neither exported nor backed up, so such a day stays.
    val removable = if (outcome.added.isEmpty()) emptySet() else outcome.added.toSet() - namedDayIDs()
    val dates = outcome.skipped.toSet() to outcome.kept.toSet()
    val touched = dates.first + dates.second
    val restored = mutableListOf<TrackingDay>()
    if (touched.isNotEmpty()) for (row in boundedRecords("day", TrackingDay.serializer(), "$LOCAL_DATE BETWEEN ? AND ?",
        listOf(touched.min(), touched.max()), "ordinal", 10_000)) {
        val written = when (row.localDate) {
            in dates.first -> DayCompleteness.untracked
            in dates.second -> DayCompleteness.complete
            else -> continue
        }
        if (row.completeness != written) continue
        if (row.id.swift in removable && row.id != head.activeDayID && !dayHasRecords(row.id)) removeDay(row.id)
        else restored += row.copy(completeness = outcome.before[row.id.swift] ?: DayCompleteness.unknown)
    }
    putDays(restored)
    return outcome.skipped
}

private fun DiaryDatabase.Tx.dayHasRecords(id: UUID) = count("SELECT EXISTS(SELECT 1 FROM meal WHERE parent = ?1) OR " +
    "EXISTS(SELECT 1 FROM weight WHERE parent = ?1) OR EXISTS(SELECT 1 FROM workout WHERE parent = ?1) OR " +
    "EXISTS(SELECT 1 FROM coach_segment WHERE trackingDayID = ?1)", listOf(id.swift)) == 1

/** Days the chat names, and days foods were entered on by hand, which a moved meal still names. One pass, however many days are undone. */
private fun DiaryDatabase.Tx.namedDayIDs(): Set<String> = ids("""
    WITH turn AS (SELECT CAST(payload AS TEXT) AS json FROM coach_turn), named AS (
    SELECT json_extract(json, '$.resolvedDayID') AS id FROM turn UNION SELECT json_extract(json, '$.activeDayID') FROM turn
    UNION SELECT json_extract(receipt.value, '$.dayID') FROM turn, json_each(turn.json, '$.receipts') AS receipt
    UNION SELECT target.value FROM submission, json_tree(CAST(submission.payload AS TEXT), '$.manualAcceptance.target') AS target WHERE target.key = 'dayID')
    SELECT id FROM named WHERE id IS NOT NULL""", emptyList()).map { it.swift }.toSet()

/** Missed and half-logged days of a period, or of the last 30 days; changes nothing. */
fun DiaryDatabase.dayReview(from: String?, to: String?, now: Instant = Instant.now()): DayReview =
    read { it.dayReview(from, to, onlyUnfinished = true, now) }

/** Half-logged days of the last 14, for Pip's notice. */
fun DiaryDatabase.halfLoggedDayCount(now: Instant = Instant.now()): Int = read { tx ->
    val from = shift(wakingDateLabel(now, tx.head.profile.timeZoneID), -14)
    tx.dayReview(from, null, onlyUnfinished = true, now).days.count { it.mealCount > 0 }
}

/** The list card's button: skips its days except [keep]. A day that changed since the list was made, or was skipped elsewhere, is left alone. */
fun DiaryDatabase.skipReviewedDays(turnID: UUID, keep: Set<String>, now: Instant = Instant.now()) = atHead { tx ->
    val turn = tx.coachTurnWithoutPhotos(turnID) ?: throw DiaryError.NotFound
    val review = turn.dayReview ?: throw DiaryError.NotFound
    if (review.outcome != null || review.days.isEmpty()) throw DiaryError.StaleRevision
    val live = tx.dayReview(review.days.first().localDate, review.days.last().localDate, onlyUnfinished = false, now).days.toSet()
    val skipped = tx.commitSkip(review.copy(days = review.days.filter(live::contains)), keep, turn, now)
    tx.putDayReview(turnID, skipped.copy(days = review.days))
}

fun DiaryDatabase.undoDaySkip(turnID: UUID) { atHead { it.undoDaySkip(turnID) } }
