package com.yakov103.mivu.ui.meal

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.FoodGroup
import com.yakov103.mivu.diary.PortionValues
import com.yakov103.mivu.diary.Portions
import com.yakov103.mivu.diary.TrackingPlan
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.isLargeText
import com.yakov103.mivu.ui.today.tabular
import java.util.UUID

// Port of ios/Mivu/Diary/PortionViews.swift.

/**
 * The portions [plan] of the day on screen (null when it counts calories and grams), the day it belongs to, and the
 * Portions | Grams switch. A card for another day must not borrow the plan.
 */
data class PortionDisplay(val plan: TrackingPlan? = null, val dayID: UUID? = null, val showGrams: Boolean = false, val setShowGrams: (Boolean) -> Unit = {}) {
    /** The plan to draw portions with, or null to draw grams. */
    val shown: TrackingPlan? get() = plan.takeUnless { showGrams }
}

val LocalPortions = compositionLocalOf { PortionDisplay() }

/** The iOS @AppStorage key. */
const val PORTIONS_SHOW_GRAMS = "portionsShowGrams"

internal val FoodGroup.color: Color @Composable get() = when (this) {
    FoodGroup.protein -> MivuTheme.colors.protein
    FoodGroup.carb -> MivuTheme.colors.carbs
    FoodGroup.fat -> MivuTheme.colors.fat
}
@get:StringRes internal val FoodGroup.title get() = when (this) {
    FoodGroup.protein -> R.string.portion_protein; FoodGroup.carb -> R.string.portion_carb; FoodGroup.fat -> R.string.portion_fat
}
@get:StringRes internal val FoodGroup.portionsTitle get() = when (this) {
    FoodGroup.protein -> R.string.portion_protein_title; FoodGroup.carb -> R.string.portion_carb_title; FoodGroup.fat -> R.string.portion_fat_title
}
@get:StringRes internal val FoodGroup.sizeTitle get() = when (this) {
    FoodGroup.protein -> R.string.portion_protein_size; FoodGroup.carb -> R.string.portion_carb_size; FoodGroup.fat -> R.string.portion_fat_size
}

/** "2 protein": a count with its group. */
@Composable
private fun FoodGroup.counted(shown: String) = stringResource(when (this) {
    FoodGroup.protein -> R.string.portion_protein_count; FoodGroup.carb -> R.string.portion_carb_count; FoodGroup.fat -> R.string.portion_fat_count
}, shown)

/** "2 protein · 1 carb"; null when nothing shows above zero. */
@Composable
internal fun portionLine(used: PortionValues): String? = Portions.shown(used).map { (group, shown) -> group.counted(shown) }.joinToString(" · ").ifEmpty { null }

/** What one food costs: "2 protein", or "Free"; empty when nothing counts. */
@Composable
internal fun portionTexts(counts: Map<FoodGroup, String>?): List<String> =
    if (counts?.isEmpty() == true) listOf(stringResource(R.string.portion_free)) else counts.orEmpty().map { (group, shown) -> group.counted(shown) }

/** Flips Today and the meal screens between portions and exact grams; it never changes the plan. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PortionSwitch() {
    val display = LocalPortions.current
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf(false to R.string.portion_switch_portions, true to R.string.portion_switch_grams).forEachIndexed { i, (grams, name) ->
            SegmentedButton(display.showGrams == grams, { display.setShowGrams(grams) }, SegmentedButtonDefaults.itemShape(i, 2),
                Modifier.heightIn(min = 48.dp).testTag(if (grams) "portionSwitch-grams" else "portionSwitch-portions")) { Text(stringResource(name)) }
        }
    }
}

/** Portions per group, with the budget and what is left when the day has one. Stacked at large text. */
@Composable
internal fun PortionTiles(used: PortionValues, budget: PortionValues? = null) {
    if (isLargeText()) Column(Modifier.testTag("portionTiles"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        FoodGroup.entries.forEach { Tile(it, used[it] ?: 0.0, budget?.get(it), Modifier.fillMaxWidth()) }
    } else Row(Modifier.testTag("portionTiles"), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FoodGroup.entries.forEach { Tile(it, used[it] ?: 0.0, budget?.get(it), Modifier.weight(1f)) }
    }
}

@Composable
private fun Tile(group: FoodGroup, used: Double, budget: Double?, modifier: Modifier) {
    val eaten = Portions.shown(used)
    val gap = budget?.let { Portions.gap(used, it) }
    val over = gap != null && gap < 0
    val caption = gap?.let { stringResource(if (over) R.string.portion_over else R.string.portion_left, Portions.shown(it)) }
    val title = stringResource(group.portionsTitle)
    val spoken = if (budget != null && caption != null) stringResource(R.string.portion_spoken, title, eaten, Portions.shown(budget), caption) else "$title, $eaten"
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.testTag("portionTile-${group.name}").clearAndSetSemantics { contentDescription = spoken }, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        // Without a budget, large text keeps the count beside its name, so a meal's foods stay within reach.
        val oneRow = budget == null && isLargeText()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(8.dp).background(group.color, CircleShape))
            Text(stringResource(group.title), if (oneRow) Modifier.weight(1f) else Modifier, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            if (oneRow) Text(eaten, style = MaterialTheme.typography.titleMedium.tabular(), fontWeight = FontWeight.SemiBold)
        }
        if (!oneRow) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text(eaten, style = MaterialTheme.typography.titleMedium.tabular(), fontWeight = FontWeight.SemiBold)
            if (budget != null) Text(stringResource(R.string.portion_of, Portions.shown(budget)), style = MaterialTheme.typography.bodyMedium.tabular(), color = secondary)
        }
        if (budget != null && budget > 0) LinearProgressIndicator({ (used / budget).coerceIn(0.0, 1.0).toFloat() }, Modifier.fillMaxWidth(),
            color = group.color, trackColor = MaterialTheme.colorScheme.surface, drawStopIndicator = {})
        // Over is said with a symbol and words, never by colour alone.
        if (caption != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (over) Icon(painterResource(R.drawable.ic_warning), contentDescription = null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurface)
            Text(caption, style = MaterialTheme.typography.bodySmall, color = if (over) MaterialTheme.colorScheme.onSurface else secondary)
        }
    }
}

/** What one food cost, beside its amount: "2 protein", or "Free". Read out as part of the food's row. */
@Composable
internal fun PortionPills(counts: Map<FoodGroup, String>?, modifier: Modifier = Modifier) {
    val colors = if (counts?.isEmpty() == true) listOf(MaterialTheme.colorScheme.primary) else counts.orEmpty().keys.map { it.color }
    if (colors.isNotEmpty()) FlowRow(modifier.testTag("portionPills"), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        portionTexts(counts).forEachIndexed { i, text ->
            Text(text, Modifier.background(colors[i].copy(alpha = 0.12f), CircleShape).padding(horizontal = 8.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = colors[i])
        }
    }
}
