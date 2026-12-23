package com.yakov103.mivu.progress

import android.content.SharedPreferences
import android.content.res.Resources
import androidx.core.content.edit
import com.yakov103.mivu.R
import com.yakov103.mivu.coach.CoachDailyProgress
import com.yakov103.mivu.diary.DayStatus
import com.yakov103.mivu.diary.RecentMeal
import com.yakov103.mivu.locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.UUID
import kotlin.math.abs

// Port of ios/Mivu/Progress/WeeklyLetter.swift.

/** Pip's letter about one finished week. Every count is made here from the diary, never by a model. Serializable so an open letter survives rotation. */
data class WeeklyLetter(
    /** The week's Monday and Sunday, yyyy-MM-dd. */
    val start: String,
    val end: String,
    /** Two to four facts, then one idea. */
    val lines: List<Line>,
) : java.io.Serializable {
    sealed interface Line : java.io.Serializable {
        data class Logged(val days: Int) : Line
        data class LoggedNear(val days: Int, val near: Int) : Line
        data class Favourite(val name: String, val meals: Int) : Line
        data object ProteinUp : Line
        data object ProteinSteady : Line
        /** The week's average weight against the week before, in kilograms, signed; at least 0.1 either way. */
        data class Weight(val kg: Double) : Line
        data object WeightSteady : Line
        data class Idea(val idea: WeeklyLetter.Idea) : Line
    }

    enum class Idea { Protein, Lighter, Fuller, KeepGoing }

    /** What the shared picture shows: weight and protein stay on the phone, and so does a tip, which says what the week lacked. */
    val sharedLines: List<Line> get() = lines.mapNotNull {
        when (it) {
            Line.ProteinUp, Line.ProteinSteady, is Line.Weight, Line.WeightSteady -> null
            is Line.Idea -> Line.Idea(Idea.KeepGoing)
            is Line.Logged, is Line.LoggedNear, is Line.Favourite -> it
        }
    }

    /** "Nov 30 – Dec 6", as Progress › Calendar titles the same week. */
    fun dates(resources: Resources): String = ProgressInsights.weekTitle(resources, LocalDate.parse(start), LocalDate.parse(end))

    companion object {
        /** The last full Monday-to-Sunday week before [today]: the weeks Progress › Calendar draws. */
        fun week(today: String): List<String> {
            val monday = LocalDate.parse(today).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusDays(7)
            return (0L..6L).map { monday.plusDays(it).toString() }
        }

        /**
         * Null under four logged days or under two facts. [reports] may hold the week before too; [meals] come newest first.
         * [weightChangeKg] is the report's own week-on-week change for the week's Sunday, the number the morning check-in
         * shows: it exists only with three weigh-in days in each week, and averages out the daily swings that are mostly water.
         */
        fun compose(week: List<String>, reports: List<CoachDailyProgress>, weightChangeKg: Double?, meals: List<RecentMeal>): WeeklyLetter? {
            val byDate = reports.associateBy { it.localDate }
            val days = week.mapNotNull { byDate[it] }
            // Progress's own count of logged days and its own band, so the letter and that screen never disagree.
            val logged = days.count { it.status != null && it.foodTotals?.kcal != null }
            if (logged < 4) return null
            val bands = days.mapNotNull(ProgressInsights::band)
            val near = bands.count { it == ProgressBand.Near }
            val monday = LocalDate.parse(week.first())
            val now = protein(days)
            val then = protein((1L..7L).mapNotNull { byDate[monday.minusDays(it).toString()] })
            val facts = listOfNotNull(
                if (near * 2 > bands.size) Line.LoggedNear(logged, near) else Line.Logged(logged),
                favourite(meals.filter { it.localDate in week }),
                // Multiplied through so the 10% edges stay exact.
                if (now == null || then == null) null
                else if (then > 0 && now * 10 >= then * 11) Line.ProteinUp
                else Line.ProteinSteady.takeIf { abs(now - then) * 10 <= then },
                weightChangeKg?.let { if (abs(it) < 0.1) Line.WeightSteady else Line.Weight(it) },
            )
            return if (facts.size < 2) null else WeeklyLetter(week.first(), week.last(), facts + Line.Idea(idea(days)))
        }

        /** The food in the most meals, at least two. A meal counts a food once; the newest spelling names it and wins a tie. */
        private fun favourite(meals: List<RecentMeal>): Line? {
            val names = meals.flatMap { recent -> recent.meal.items.map { it.name.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() } }
            // groupBy keeps first-seen order and maxBy takes the first of equals, so the newest food wins.
            val most = names.groupBy { it.lowercase() }.values.maxByOrNull { it.size }?.takeIf { it.size >= 2 } ?: return null
            return Line.Favourite(most.first(), most.size)
        }

        /** Average protein on closed days, as Progress averages; null under three known days. */
        private fun protein(days: List<CoachDailyProgress>): Double? =
            days.filter { it.status == DayStatus.Closed }.mapNotNull { it.foodTotals?.protein }.takeIf { it.size >= 3 }?.average()

        /** Protein first, with the daily notice's 80% and 60% on one week; then calories 20% off on three days, in one direction. */
        private fun idea(days: List<CoachDailyProgress>): Idea {
            val closed = days.filter { it.status == DayStatus.Closed }
            val short = closed.mapNotNull(PipNotices::shortOfProtein)
            if (short.size >= 3 && short.count { it } * 10 >= short.size * 6) return Idea.Protein
            return when (PipNotices.over(closed.map(PipNotices::drift))) {
                true -> Idea.Lighter
                false -> Idea.Fuller
                null -> Idea.KeepGoing
            }
        }
    }
}

/** One whole sentence per case, so translations keep their grammar. None carries calories, grams or portions. */
fun WeeklyLetter.Line.text(resources: Resources, unit: String): String = when (this) {
    is WeeklyLetter.Line.Logged -> resources.getString(R.string.pip_letter_logged, days)
    is WeeklyLetter.Line.LoggedNear -> resources.getString(R.string.pip_letter_logged_near, days, near)
    // The person's own words: kept short, and isolated so a Hebrew name inside an English sentence keeps its order.
    is WeeklyLetter.Line.Favourite -> resources.getQuantityString(R.plurals.pip_letter_favourite, meals, "\u2068${shortName(name)}\u2069", meals)
    WeeklyLetter.Line.ProteinUp -> resources.getString(R.string.pip_letter_protein_up)
    WeeklyLetter.Line.ProteinSteady -> resources.getString(R.string.pip_letter_protein_steady)
    is WeeklyLetter.Line.Weight -> {
        val amount = NumberFormat.getNumberInstance(resources.locale).apply { minimumFractionDigits = 1; maximumFractionDigits = 1 }
            .format(abs(kg) / if (unit == "lb") 0.45359237 else 1.0)
        resources.getString(if (kg < 0) R.string.pip_letter_weight_down else R.string.pip_letter_weight_up, amount,
            resources.getString(if (unit == "lb") R.string.unit_lb else R.string.unit_kg))
    }
    WeeklyLetter.Line.WeightSteady -> resources.getString(R.string.pip_letter_weight_steady)
    is WeeklyLetter.Line.Idea -> resources.getString(when (idea) {
        WeeklyLetter.Idea.Protein -> R.string.pip_letter_idea_protein
        WeeklyLetter.Idea.Lighter -> R.string.pip_letter_idea_lighter
        WeeklyLetter.Idea.Fuller -> R.string.pip_letter_idea_fuller
        WeeklyLetter.Idea.KeepGoing -> R.string.pip_letter_idea_keep_going
    })
}

/** 40 characters as a person counts them, never half an emoji. */
internal fun shortName(name: String): String {
    val end = java.text.BreakIterator.getCharacterInstance().apply { setText(name) }.let { breaks -> repeat(40) { breaks.next() }; breaks.current() }
    return if (end < name.length) name.substring(0, end) + "…" else name
}

/** Whether one week's letter was opened, and the day the morning card carried it. Small and disposable, like the notice log. */
@Serializable
data class WeeklyLetterMark(
    /** The week's Sunday. */
    val week: String,
    val opened: Boolean = false,
    val morningDay: String? = null,
)

class WeeklyLetterStore(private val preferences: SharedPreferences) {
    /** The saved mark when it is about [week]; a new week starts unread. */
    fun mark(profileID: UUID, week: String): WeeklyLetterMark = preferences.getString(KEY + profileID, null)
        ?.let { runCatching { Json.decodeFromString(WeeklyLetterMark.serializer(), it) }.getOrNull() }
        ?.takeIf { it.week == week } ?: WeeklyLetterMark(week)

    fun save(mark: WeeklyLetterMark, profileID: UUID) =
        preferences.edit { putString(KEY + profileID, Json.encodeToString(WeeklyLetterMark.serializer(), mark)) }

    companion object { const val KEY = "pipLetter." }
}
