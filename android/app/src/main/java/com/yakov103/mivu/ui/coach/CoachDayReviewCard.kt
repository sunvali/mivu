package com.yakov103.mivu.ui.coach

import com.yakov103.mivu.locale
import androidx.compose.ui.platform.LocalResources
import android.icu.text.DateIntervalFormat
import android.icu.util.DateInterval
import android.icu.util.TimeZone
import android.icu.util.ULocale
import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.DayReview
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.isLargeText
import com.yakov103.mivu.ui.today.tabular
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.delay

// Port of ios/Mivu/Coach/CoachDayReviewView.swift.

private const val SHORT_LIST = 5

/** The days Pip found: ticked days are skipped with one tap, and one Undo brings them all back. */
@Composable
internal fun CoachDayReviewCard(
    review: DayReview,
    /** Days the person unticked; the screen keeps them, so scrolling the card away does not tick them again. */
    kept: Set<String>,
    /** A skip or its Undo is being written. */
    changing: Boolean,
    onKeep: (dates: List<String>, keep: Boolean) -> Unit,
    onSkip: () -> Unit,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier,
) = Surface(modifier.fillMaxWidth().testTag("coachDayReview"), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
        // The card replaces itself, so TalkBack hears what happened instead of losing its place in silence.
        val said = review.outcome?.let { doneTitle(it) } ?: stringResource(R.string.days_undone)
        val view = LocalView.current
        var shown by remember { mutableStateOf(review.outcome) }
        LaunchedEffect(review.outcome) {
            if (shown == review.outcome) return@LaunchedEffect
            view.announceForAccessibility(said)
            delay(500) // one button lands where the other was, so the second tap of a double tap would reverse the first
            shown = review.outcome
        }
        fun settled(action: () -> Unit) { if (shown == review.outcome) action() }
        if (review.outcome == null) DayList(review, kept, !changing, { dates, keep -> settled { onKeep(dates, keep) } }, { settled(onSkip) })
        else Done(review, review.outcome, !changing) { settled(onUndo) }
    }
}

@Composable
private fun DayList(review: DayReview, kept: Set<String>, enabled: Boolean, onKeep: (List<String>, Boolean) -> Unit, onSkip: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val locale = LocalResources.current.locale
    val (logged, empty) = review.days.partition { it.mealCount > 0 }
    val count = review.days.count { it.localDate !in kept }
    var showsAll by rememberSaveable { mutableStateOf(false) }
    // One more row than the short list takes no more room than the button would.
    val shortened = !showsAll && logged.size > SHORT_LIST + 1
    Text(stringResource(R.string.days_to_skip), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    if (review.undone == true) Text(stringResource(R.string.days_undone), Modifier.padding(top = 2.dp),
        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    val divider = colors.outlineVariant.copy(alpha = 0.6f)
    (if (shortened) logged.take(SHORT_LIST) else logged).forEach { day ->
        val meals = pluralStringResource(R.plurals.day_meals, day.mealCount, day.mealCount)
        val detail = day.kcal?.let { stringResource(R.string.day_meals_kcal, meals, whole(it, locale)) } ?: meals
        DayRow(weekday(day.localDate, locale), detail, day.localDate !in kept, enabled) { onKeep(listOf(day.localDate), !it) }
        HorizontalDivider(color = divider)
    }
    if (shortened) {
        TextButton({ showsAll = true }, Modifier.heightIn(min = 48.dp).testTag("coachDayReviewShowAll"), contentPadding = PaddingValues(0.dp)) {
            Text(pluralStringResource(R.plurals.days_show_all, logged.size, logged.size))
        }
        HorizontalDivider(color = divider)
    }
    if (empty.isNotEmpty()) {
        val dates = empty.map { it.localDate }
        DayRow(pluralStringResource(R.plurals.days_nothing_logged, dates.size, dates.size), shownDates(dates, locale), !kept.containsAll(dates), enabled) { onKeep(dates, !it) }
    }
    Button(onSkip, Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 48.dp).testTag("coachDayReviewSkip"), enabled = enabled) {
        Text(if (count == 0) stringResource(R.string.days_count_all) else pluralStringResource(R.plurals.days_skip, count, count), textAlign = TextAlign.Center)
    }
    Text(stringResource(R.string.days_skip_note), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
}

@Composable
private fun DayRow(title: String, detail: String, ticked: Boolean, enabled: Boolean, onTick: (Boolean) -> Unit) {
    // Ticked means skipped, so TalkBack says what a tap does.
    val hint = stringResource(if (ticked) R.string.days_hint_count else R.string.days_hint_skip)
    Row(Modifier.fillMaxWidth().semantics { onClick(hint, null) }.toggleable(ticked, enabled = enabled, role = Role.Checkbox, onValueChange = onTick).heightIn(min = 56.dp).padding(vertical = 8.dp).testTag("coachDayReviewRow"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(detail, style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Checkbox(ticked, null, enabled = enabled)
    }
}

@Composable
private fun doneTitle(outcome: DayReview.Outcome) = when {
    outcome.skipped.isNotEmpty() -> pluralStringResource(R.plurals.days_skipped, outcome.skipped.size, outcome.skipped.size)
    outcome.kept.isNotEmpty() -> stringResource(R.string.days_stay_counted)
    else -> stringResource(R.string.days_settled)
}

@Composable
private fun Done(review: DayReview, outcome: DayReview.Outcome, enabled: Boolean, onUndo: () -> Unit) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val locale = LocalResources.current.locale
    val dates = outcome.skipped.ifEmpty { outcome.kept }
    val spokenUndo = stringResource(R.string.days_undo_spoken)
    val undo = @Composable {
        if (dates.isNotEmpty()) OutlinedButton(onUndo, Modifier.heightIn(min = 48.dp).testTag("coachDayReviewUndo").semantics { contentDescription = spokenUndo }, enabled) {
            Text(stringResource(R.string.undo))
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(painterResource(R.drawable.ic_check_circle), null, Modifier.size(24.dp), tint = MivuTheme.colors.success)
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(doneTitle(outcome), Modifier.testTag("coachDayReviewDone"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (dates.isNotEmpty()) Text(shownDates(dates, locale), style = MaterialTheme.typography.bodyMedium.tabular(), color = secondary)
            }
            if (!isLargeText()) undo()
        }
        if (isLargeText()) undo()
        val (before, after) = outcome.averageBefore to outcome.averageAfter
        // Only a change worth mentioning.
        if (before != null && after != null && abs(before - after) >= 10) Text(stringResource(R.string.days_average, whole(before, locale), whole(after, locale)),
            style = MaterialTheme.typography.bodyMedium)
        if (review.days.any { it.mealCount > 0 && it.localDate in outcome.skipped }) Text(stringResource(R.string.days_meals_stay),
            style = MaterialTheme.typography.bodySmall, color = secondary)
    }
}

private fun whole(value: Double, locale: Locale) = NumberFormat.getIntegerInstance(locale).format(value)

private fun weekday(date: String, locale: Locale) =
    LocalDate.parse(date).format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEMMMd"), locale))

/** "Dec 1 – 4, Dec 7 – 9"; a long scattered list reads as its first and last day. */
internal fun shownDates(dates: List<String>, locale: Locale): String {
    val all = DayReview.runs(dates)
    val format = DateIntervalFormat.getInstance("MMMd", ULocale.forLocale(locale)).apply { timeZone = TimeZone.GMT_ZONE }
    fun millis(date: String) = LocalDate.parse(date).toEpochDay() * 86_400_000L
    return (if (all.size > 4) listOf(all.first().first to all.last().second) else all)
        .joinToString(", ") { (first, last) -> format.format(DateInterval(millis(first), millis(last))) }
}
