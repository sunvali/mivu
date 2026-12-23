package com.yakov103.mivu.ui.coach

import androidx.compose.ui.platform.LocalResources
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.R
import com.yakov103.mivu.coach.CoachCommittedReceipt
import com.yakov103.mivu.diary.CoachReceiptTarget
import com.yakov103.mivu.diary.CoachUndoState
import com.yakov103.mivu.diary.Portions
import com.yakov103.mivu.ui.closedArrow
import com.yakov103.mivu.ui.directedBy
import com.yakov103.mivu.ui.meal.FoodCheckMark
import com.yakov103.mivu.ui.meal.LocalPortions
import com.yakov103.mivu.ui.meal.PortionPills
import com.yakov103.mivu.ui.meal.portionTexts
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.isLargeText
import com.yakov103.mivu.ui.today.tabular

// Port of iOS CoachReceiptView (ios/Mivu/Coach/CoachReceiptView.swift:153-315) in the mockup's card layout.

/** A saved meal or workout: what the receipt committed, how the record stands now, Undo and Review / Edit. */
@Composable
fun CoachReceiptCard(
    receipt: CoachCommittedReceipt,
    target: CoachReceiptTarget,
    undo: CoachUndoState?,
    onUndo: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    /** An Undo of this receipt is being written; the button waits for it, as iOS. */
    undoing: Boolean = false,
) {
    val presentation = CoachReceiptPresentation(LocalResources.current, receipt, target)
    val large = isLargeText()
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (undo != CoachUndoState.Undone) Icon(painterResource(R.drawable.ic_check_circle), null, Modifier.size(18.dp), tint = MivuTheme.colors.success)
                Text(if (undo == CoachUndoState.Undone) stringResource(R.string.card_undone) else presentation.committedStatus, style = MaterialTheme.typography.labelLarge,
                    color = if (undo == CoachUndoState.Undone) secondary else MivuTheme.colors.success)
            }
            // One TalkBack stop: "Oatmeal with banana, 427 kcal".
            val title = presentation.removedRecord ?: title(receipt) ?: stringResource(R.string.meal)
            val spoken = listOfNotNull(title, presentation.committedNutrition).joinToString(", ")
            Row(Modifier.clearAndSetSemantics { contentDescription = spoken }, verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, Modifier.weight(1f).padding(bottom = 2.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                presentation.committedNutrition?.let { energy ->
                    val kcal = presentation.committedKcal
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(kcal ?: energy, style = MaterialTheme.typography.headlineSmall.tabular(), fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary)
                        if (kcal != null) Text(stringResource(R.string.kcal_unit), Modifier.padding(bottom = 3.dp), style = MaterialTheme.typography.bodySmall, color = secondary)
                    }
                }
            }
            presentation.committedMacros?.let { macros ->
                // "Carbs 62 g · Protein 14 g · Fat 13 g", each part in its Today colour.
                val colors = listOf(MivuTheme.colors.carbs, MivuTheme.colors.protein, MivuTheme.colors.fat)
                FlowRow(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    macros.split(" · ").forEachIndexed { i, part ->
                        Text(part, style = MaterialTheme.typography.labelMedium.tabular(), fontWeight = FontWeight.Medium, color = colors[i])
                    }
                }
            }
            listOfNotNull(presentation.nutritionCompleteness, presentation.changeNotice, presentation.targetNotice).forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = secondary)
            }
            if (presentation.itemRows.isNotEmpty()) Details(presentation)
            val review = @Composable {
                if (!presentation.isRemoval && (receipt.mealID != null || receipt.workoutID != null)) FilledTonalButton(
                    onClick = onOpen,
                    // Android has no workout detail yet; a workout receipt shows the action without opening it.
                    enabled = target is CoachReceiptTarget.Meal,
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                ) {
                    Icon(painterResource(R.drawable.ic_edit), null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(R.string.card_review))
                }
            }
            val undoButton = @Composable {
                if (undo == CoachUndoState.Available) TextButton(onClick = onUndo, Modifier.heightIn(min = 48.dp), enabled = !undoing,
                    contentPadding = ButtonDefaults.TextButtonWithIconContentPadding) {
                    Icon(painterResource(R.drawable.ic_undo), null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(R.string.undo))
                }
            }
            if (large) {
                Column(Modifier.padding(vertical = 4.dp)) { review(); undoButton() }
            } else {
                Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    undoButton(); Spacer(Modifier.weight(1f)); review()
                }
            }
        }
    }
}

/** The receipt's foods; null when it has none, and the card says "Meal". */
private fun title(receipt: CoachCommittedReceipt) = receipt.items.take(3).joinToString(", ") { it.name }.ifEmpty { null }

/** iOS CoachReceiptDisclosureStyle: the whole row toggles each dish's amount and calories. Marked foods and portions always show, as on iOS. */
@Composable
private fun Details(presentation: CoachReceiptPresentation) {
    val rows = presentation.itemRows
    val removed = stringResource(R.string.coach_food_removed)
    val details = presentation.estimateLabel ?: stringResource(R.string.card_nutrition_details)
    // Today's plan only for a card of today's records; an earlier day's card stays in grams.
    val display = LocalPortions.current
    val plan = display.shown.takeIf { presentation.receipt.dayID.let { it != null && it == display.dayID } }
    val marked = plan != null || rows.any { it.checks.isNotEmpty() || it.removed }
    var opened by rememberSaveable(presentation.receipt.operationKey) { mutableStateOf(false) }
    val open = opened || marked
    val expanded = stringResource(if (open) R.string.expanded else R.string.collapsed)
    Column(Modifier.animateContentSize()) {
        if (marked) Text(details, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium)
        else Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clickable(role = Role.Button) { opened = !opened }
                .semantics { stateDescription = expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(details, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Icon(painterResource(R.drawable.ic_arrow_drop_down), null, Modifier.rotate(if (open) 0f else closedArrow()),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (open) rows.forEach { row ->
            val counts = plan?.let { Portions.counts(row.groups, row.nutrition, it.sizes) }
            val spoken = (listOf(row.name, row.amount, if (row.kcal == "—") stringResource(R.string.card_calories_unknown) else stringResource(R.string.card_calories, row.kcal)) + portionTexts(counts) +
                row.checks.mapNotNull { check -> check.label?.let { stringResource(it) } } + listOfNotNull(removed.takeIf { row.removed })).joinToString(", ")
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).clearAndSetSemantics { contentDescription = spoken }.testTag("coachReceiptFood"),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Name and amount share what the calories leave, so a long name gets the whole row.
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(row.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium.directedBy(row.name))
                        Text(row.amount, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(row.kcal, style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                PortionPills(counts)
                row.checks.forEach { FoodCheckMark(it) }
                if (row.removed) Text(removed, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
