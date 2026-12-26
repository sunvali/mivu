package com.yakov103.mivu.ui.diary

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.DayCompleteness
import com.yakov103.mivu.diary.DayDetail
import com.yakov103.mivu.diary.DayStatus
import com.yakov103.mivu.diary.dayStatus
import com.yakov103.mivu.diary.isTravelDay
import com.yakov103.mivu.diary.PortionValues
import com.yakov103.mivu.diary.Portions
import com.yakov103.mivu.ui.meal.LocalPortions
import com.yakov103.mivu.ui.meal.PortionTiles
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.isLargeText
import com.yakov103.mivu.ui.today.tabular
import java.text.NumberFormat
import java.util.UUID
import androidx.compose.ui.platform.LocalResources
import com.yakov103.mivu.locale
import com.yakov103.mivu.diary.shownUnit
import java.util.Locale

// Swift `.number.precision(.fractionLength(n))`: grouped, fixed decimals.
internal fun Double.fixed(digits: Int, locale: Locale): String =
    NumberFormat.getNumberInstance(locale).apply { minimumFractionDigits = digits; maximumFractionDigits = digits }.format(this)

/** iOS DaySections summary: the date and status chip, recorded intake, the kcal target and the morning weight. */
@Composable
internal fun DaySummaryCard(title: String, detail: DayDetail, activeDayID: UUID?, onSetSkipped: (Boolean) -> Unit,
                            modifier: Modifier = Modifier) {
    val totals = detail.totals
    val status = dayStatus(listOf(detail.day), activeDayID, detail.meals.any { it.revision > 0 })!!
    Surface(modifier.fillMaxWidth().testTag("diaryDaySummary"), shape = RoundedCornerShape(28.dp), color = MivuTheme.colors.summarySurface) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // Side by side when they fit, as iOS ViewThatFits; stacked otherwise.
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, Modifier.weight(1f, fill = false).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold)
                    if (isTravelDay(detail.day, detail.meals)) TravelDayIcon()
                }
                DayStatusChip(status, detail.day.completeness == DayCompleteness.untracked, onSetSkipped)
            }
            val plan = LocalPortions.current.shown
            NutritionSummary(totals.kcal, totals.protein, totals.carbs, totals.fat, totals.unknownItemCount > 0,
                used = plan?.let { Portions.used(detail.meals.filter { m -> m.revision > 0 }.flatMap { m -> m.items }, it.sizes) }, budget = plan?.budget)
            val target = detail.goal?.targets?.kcal?.takeIf { it > 0 }
            val kcal = totals.kcal
            val resources = LocalResources.current
            val targetLine = if (target != null && kcal != null) {
                stringResource(R.string.diary_kcal_of_target, kcal.fixed(0, resources.locale), target.fixed(0, resources.locale))
            } else null
            val weightLine = detail.weight?.let {
                stringResource(R.string.diary_morning_weight, NumberFormat.getNumberInstance(resources.locale).format(it.value), resources.shownUnit(it.unit))
            }
            if (target != null && kcal != null) {
                LinearProgressIndicator(
                    progress = { (minOf(kcal, target) / target).toFloat() },
                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                    trackColor = MaterialTheme.colorScheme.surface,
                    drawStopIndicator = {},
                )
            }
            listOfNotNull(targetLine, weightLine).takeIf { it.isNotEmpty() }?.let { lines ->
                Text(lines.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A plane beside a day whose meals were eaten on more than one clock. */
@Composable
internal fun TravelDayIcon() = Icon(painterResource(R.drawable.ic_flight), contentDescription = stringResource(R.string.travel_day),
    Modifier.size(18.dp).testTag("travelDay"), tint = MaterialTheme.colorScheme.onSurfaceVariant)

/**
 * iOS NutritionSummary: the [title], kcal at 48 sp in the accent, and protein, carbs and fat to one decimal. [trailing]
 * sits beside the kcal (below it at large text). [used] shows portions in place of grams, with the day's [budget] when there is one.
 */
@Composable
internal fun NutritionSummary(kcal: Double?, protein: Double?, carbs: Double?, fat: Double?, unknownNote: Boolean,
                              title: String? = stringResource(R.string.diary_recorded_intake), used: PortionValues? = null, budget: PortionValues? = null,
                              trailing: (@Composable () -> Unit)? = null) {
    val large = isLargeText()
    val locale = LocalResources.current.locale
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (title != null) Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AnimatedContent(
                kcal?.fixed(0, locale) ?: "—",
                transitionSpec = {
                    (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut()) using
                        SizeTransform(clip = false)
                },
                label = "kcal",
            ) { text ->
                Text(text, Modifier.testTag("nutritionEnergy"),
                    style = MaterialTheme.typography.displayMedium.tabular().copy(fontSize = 48.sp, lineHeight = 54.sp, letterSpacing = (-1).sp),
                    fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
            Text(stringResource(R.string.kcal_unit), Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (trailing != null && !large) { Spacer(Modifier.weight(1f)); Box(Modifier.padding(bottom = 4.dp)) { trailing() } }
        }
        if (trailing != null && large) trailing()
        val metrics = listOf(Triple(stringResource(R.string.protein), protein, MivuTheme.colors.protein), Triple(stringResource(R.string.carbs), carbs, MivuTheme.colors.carbs),
            Triple(stringResource(R.string.fat), fat, MivuTheme.colors.fat))
        if (used != null) PortionTiles(used, budget)
        else if (large) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { metrics.forEach { (t, v, c) -> Metric(t, v, c, inline = true) } }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                metrics.forEach { (t, v, c) -> Metric(t, v, c, Modifier.weight(1f)) }
            }
        }
        if (unknownNote) {
            Text(stringResource(R.string.today_some_unknown), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Metric(title: String, grams: Double?, color: Color, modifier: Modifier = Modifier, inline: Boolean = false) {
    val bar = @Composable { Box(Modifier.size(24.dp, 3.dp).background(color, CircleShape)) }
    val name = @Composable { Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface) }
    val locale = LocalResources.current.locale
    val value = @Composable {
        Text(grams?.let { stringResource(R.string.amount_grams, it.fixed(1, locale)) } ?: "—", style = MaterialTheme.typography.titleMedium.tabular(),
            fontWeight = FontWeight.SemiBold, color = color)
    }
    val merged = modifier.semantics(mergeDescendants = true) {}
    // Large text: one row per macro, the value at the end, so three macros do not fill the screen.
    if (inline) {
        Row(merged.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            bar(); Box(Modifier.weight(1f)) { name() }; value()
        }
    } else {
        Column(merged, verticalArrangement = Arrangement.spacedBy(4.dp)) { bar(); name(); value() }
    }
}

/** iOS DayStatusChip: shows open, closed or skipped; its menu skips the day or counts it again. */
@Composable
private fun DayStatusChip(status: DayStatus, isMarkedSkipped: Boolean, onSetSkipped: (Boolean) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(status.title)
    val description = stringResource(R.string.diary_day_status)
    Box {
        Surface(
            onClick = { open = true },
            modifier = Modifier.testTag("diaryDayStatusChip").clearAndSetSemantics {
                contentDescription = description
                stateDescription = title
                role = Role.DropdownList
                onClick { open = true; true }
            },
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Row(Modifier.heightIn(min = 48.dp).padding(start = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(8.dp).background(status.color, CircleShape))
                Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer)
                Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        DropdownMenu(open, onDismissRequest = { open = false }, shape = RoundedCornerShape(16.dp)) {
            Text(stringResource(R.string.diary_skipped_note), Modifier.padding(horizontal = 16.dp, vertical = 8.dp).width(220.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            DropdownMenuItem(
                text = { Text(stringResource(if (isMarkedSkipped) R.string.diary_count_day else R.string.diary_skip_day)) },
                onClick = { open = false; onSetSkipped(!isMarkedSkipped) },
                leadingIcon = { Icon(painterResource(if (isMarkedSkipped) R.drawable.ic_undo else R.drawable.ic_skip_next), contentDescription = null) },
            )
        }
    }
}
