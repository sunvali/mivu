package com.yakov103.mivu.ui.coach

import androidx.compose.foundation.layout.Box
import com.yakov103.mivu.locale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.CoachPick
import com.yakov103.mivu.diary.Portions
import com.yakov103.mivu.diary.TrackingPlan
import com.yakov103.mivu.ui.directedBy
import com.yakov103.mivu.ui.meal.FoodCheckMark
import com.yakov103.mivu.ui.meal.LocalPortions
import com.yakov103.mivu.ui.meal.PortionPills
import com.yakov103.mivu.ui.meal.portionTexts
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.isLargeText
import com.yakov103.mivu.ui.today.tabular
import java.util.UUID

// Port of ios/Mivu/Coach/CoachPicksView.swift.

/**
 * Pip's picks: options for a meal not eaten yet. The cards are history and never change; "I had this" asks Coach to log one.
 * [watching]: the person watches something now, so the ask-the-kitchen line shows even when no card has a mark.
 * [onHad] gets the message to send; null on an older exchange, where the cards stay and the button leaves.
 */
@Composable
internal fun CoachPicksCards(picks: List<CoachPick>, dayID: UUID?, watching: Boolean, onHad: ((String) -> Unit)?) {
    // Portions show only for today's plan, as on a receipt card.
    val display = LocalPortions.current
    val plan = display.shown.takeIf { dayID != null && dayID == display.dayID }
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.testTag("coachPicks"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.picks_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        picks.forEach { PickCard(it, plan, onHad) }
        // Under the cards, where a new reply lands, so the grams and portions read as estimates too.
        Text(stringResource(R.string.picks_estimates), style = MaterialTheme.typography.bodySmall, color = secondary)
        // Never a promise: a mark is read off a menu, and only the kitchen knows how a dish is made.
        if (watching || picks.any { pick -> pick.checks.orEmpty().any { it.label != null } }) Row(Modifier.semantics(mergeDescendants = true) {}.testTag("coachPicksKitchen"),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(painterResource(R.drawable.ic_error), contentDescription = null, Modifier.size(with(LocalDensity.current) { 16.sp.toDp() }), tint = MaterialTheme.colorScheme.onSurface)
            Text(stringResource(R.string.picks_kitchen), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun PickCard(pick: CoachPick, plan: TrackingPlan?, onHad: ((String) -> Unit)?) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val values = pick.nutrition
    val resources = LocalResources.current
    val kcal = values.kcal?.let { CoachReceiptPresentation.whole(it, resources.locale) }
    // Hedged on the card itself, so no calorie number stands alone as a fact.
    val energy = kcal?.let { stringResource(R.string.picks_about_kcal, it) } ?: stringResource(R.string.picks_energy_unknown)
    val macros = if (values.carbs == null && values.protein == null && values.fat == null) null
        else CoachReceiptPresentation.macros(resources, values.carbs, values.protein, values.fat)
    val counts = plan?.let { Portions.counts(pick.groups, values, it.sizes) }
    val portions = portionTexts(counts)
    val marks = pick.checks.orEmpty().filter { it.label != null }
    val spoken = (listOf(pick.name, kcal?.let { stringResource(R.string.picks_about_calories, it) } ?: energy, pick.reason) +
        portions.ifEmpty { listOfNotNull(macros) } + marks.map { stringResource(it.label!!) }).joinToString(", ")
    Column(Modifier.fillMaxWidth().background(MivuTheme.colors.summarySurface, RoundedCornerShape(16.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.fillMaxWidth().testTag("coachPick").clearAndSetSemantics { contentDescription = spoken }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val energyText = @Composable { Text(energy, style = MaterialTheme.typography.labelLarge.tabular(), color = MaterialTheme.colorScheme.primary) }
            if (isLargeText()) {
                Text(pick.name, style = MaterialTheme.typography.bodyLarge.directedBy(pick.name), fontWeight = FontWeight.SemiBold)
                energyText()
            } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f).alignByBaseline()) { Text(pick.name, style = MaterialTheme.typography.bodyLarge.directedBy(pick.name), fontWeight = FontWeight.SemiBold) }
                Row(Modifier.alignByBaseline()) { energyText() }
            }
            Text(pick.reason, style = MaterialTheme.typography.bodyMedium.directedBy(pick.reason), color = secondary)
            if (plan != null) PortionPills(counts, Modifier.padding(top = 2.dp))
            else if (macros != null) Text(macros, style = MaterialTheme.typography.bodySmall.tabular(), color = secondary)
            marks.forEach { FoodCheckMark(it) }
        }
        if (onHad != null) {
            val message = stringResource(R.string.picks_had_dish, pick.name)
            val hint = stringResource(R.string.picks_had_hint)
            // Never disabled while Coach works: a tap then only queues the message. Spoken with the dish, so several buttons can be told apart.
            FilledTonalButton({ onHad(message) }, Modifier.heightIn(min = 48.dp).testTag("coachPickHad")
                .semantics { contentDescription = message; onClick(hint, null) }) { Text(stringResource(R.string.picks_had)) }
        }
    }
}
