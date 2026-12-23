package com.yakov103.mivu.ui.meal

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.FoodGroup
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.NutritionProvenance
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.Portions
import com.yakov103.mivu.diary.SwiftJson
import com.yakov103.mivu.diary.TrackingPlan
import com.yakov103.mivu.diary.diaryCorrectedItem
import com.yakov103.mivu.diary.shownUnit
import com.yakov103.mivu.diary.validateItems
import com.yakov103.mivu.locale
import com.yakov103.mivu.ui.CaptureDialog
import com.yakov103.mivu.ui.diary.fixed
import com.yakov103.mivu.ui.directedBy
import com.yakov103.mivu.ui.manual.ManualNutritionDraft
import com.yakov103.mivu.ui.manual.SectionTitle
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.MacroChip
import com.yakov103.mivu.ui.today.isLargeText
import com.yakov103.mivu.ui.today.tabular
import com.yakov103.mivu.ui.typedTextStyle
import java.util.UUID

/**
 * An open iOS `FoodItemEditor`: the food as it was ([itemJson]), the meal revision and review it belongs to, the typed
 * text and the nutrients the person typed themselves. Serializable so `SavedStateHandle` keeps it through process death.
 */
data class FoodEdit(
    val itemJson: String,
    val revision: Int,
    val submissionID: UUID?,
    val name: String,
    val quantity: String,
    val unit: String,
    val kcal: String,
    val carbs: String,
    val protein: String,
    val fat: String,
    val explicitNutrients: Set<String> = emptySet(),
    /** The portion groups as chosen here; null until a chip is touched on a food that was never grouped. */
    val groups: List<String>? = null,
) : java.io.Serializable {
    val item: FoodItem get() = SwiftJson.decodeFromString(FoodItem.serializer(), itemJson)

    val dirty get() = this != start(item, revision, submissionID)

    /** The food saving would send, or null while a field is invalid (iOS `edited`). */
    fun edited(): FoodItem? {
        val amount = number(quantity)
        if (name.isBlank() || unit.isEmpty() || amount == null || !amount.isFinite() || amount < 0 || amount > 100_000) return null
        val values = listOf(kcal, carbs, protein, fat).map { text ->
            if (text.isEmpty()) null else number(text)?.takeIf { it.isFinite() && it >= 0 && it <= 10_000_000 } ?: return null
        }
        val updated = item.copy(name = name, quantity = amount, unit = unit, nutrition = NutritionValues(values[0], values[1], values[2], values[3]),
            provenance = NutritionProvenance.user, groups = groups)
        return updated.takeIf { runCatching { validateItems(listOf(it)) }.isSuccess }
    }

    /** What saving would record, by the store's own scaling rule. */
    fun preview(): FoodItem? = edited()?.let { runCatching { diaryCorrectedItem(it, item, explicitNutrients) }.getOrNull() }

    fun nutrient(key: String, text: String) = when (key) {
        "kcal" -> copy(kcal = text)
        "carbs" -> copy(carbs = text)
        "protein" -> copy(protein = text)
        else -> copy(fat = text)
    }.copy(explicitNutrients = explicitNutrients + key)

    /**
     * This draft moved onto [latest] at [revision] after the meal changed: fields the person changed keep their text and
     * typed nutrients stay explicit; the rest follow the reloaded food, as the store requires for unchanged nutrients.
     */
    fun rebased(latest: FoodItem, revision: Int): FoodEdit {
        val was = start(item, this.revision, submissionID)
        val now = start(latest, revision, submissionID)
        fun field(mine: String, before: String, after: String) = if (mine != before) mine else after
        fun nutrient(key: String, mine: String, after: String) = if (key in explicitNutrients) mine else after
        return now.copy(
            name = field(name, was.name, now.name), quantity = field(quantity, was.quantity, now.quantity), unit = field(unit, was.unit, now.unit),
            kcal = nutrient("kcal", kcal, now.kcal), carbs = nutrient("carbs", carbs, now.carbs),
            protein = nutrient("protein", protein, now.protein), fat = nutrient("fat", fat, now.fat), explicitNutrients = explicitNutrients,
            groups = if (groups != was.groups) groups else now.groups,
        )
    }

    companion object {
        fun start(item: FoodItem, revision: Int, submissionID: UUID?) = FoodEdit(
            SwiftJson.encodeToString(FoodItem.serializer(), item), revision, submissionID, item.name, item.quantity.plain(), item.unit,
            item.nutrition.kcal.plain(), item.nutrition.carbs.plain(), item.nutrition.protein.plain(), item.nutrition.fat.plain(),
            groups = item.groups,
        )
    }
}

private fun number(text: String) = ManualNutritionDraft.number(text)

/** A typed value without a trailing ".0" ("200", "0.5"); blank when unknown. */
private fun Double?.plain() = this?.toBigDecimal()?.stripTrailingZeros()?.toPlainString().orEmpty()

private val Decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next)

/**
 * iOS `FoodItemEditor` as an M3 full-screen dialog: the portion with quick multiples, a live preview, "More details" for the
 * name and nutrients, Ask Pip, and Delete food or (for a meal's only food) Delete meal. Failures show in [snackbar].
 */
@Composable
internal fun FoodItemEditor(
    edit: FoodEdit,
    /** The plan of the meal's day, whichever way Today is flipped: a count can be fixed while reading grams. */
    plan: TrackingPlan?,
    saving: Boolean,
    snackbar: SnackbarHostState,
    canDeleteFood: Boolean,
    canDeleteMeal: Boolean,
    onChange: (FoodEdit) -> Unit,
    onClose: () -> Unit,
    onSave: (FoodItem) -> Unit,
    onAskPip: () -> Unit,
    onDelete: () -> Unit,
) {
    val item = remember(edit.itemJson) { edit.item }
    var showDetails by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    // The screen owns back (and Escape), so an edited draft always asks before it is discarded.
    Dialog(onClose, DialogProperties(dismissOnBackPress = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        CaptureDialog(
            title = stringResource(R.string.food_edit_title), closeTag = "cancelEditItem", saveTag = "saveItem",
            canSave = edit.preview() != null, saving = saving, dirty = edit.dirty,
            discardMessage = stringResource(R.string.food_discard_message),
            onClose = onClose, onSave = { edit.edited()?.let(onSave) }, snackbar = snackbar,
        ) {
            val enabled = !saving
            Text(edit.name.ifBlank { item.name }, Modifier.padding(horizontal = 4.dp, vertical = 4.dp).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall.directedBy(edit.name.ifBlank { item.name }), fontWeight = FontWeight.Bold)
            SectionTitle(stringResource(R.string.amount_eaten), Modifier.padding(top = 8.dp))
            // The saved unit shows in the app's language and stays as it was saved until the person types another one.
            val shownUnit = LocalResources.current.shownUnit(item.unit)
            FieldPair(
                { Field(edit.quantity, { onChange(edit.copy(quantity = it)) }, stringResource(R.string.manual_amount), "itemQuantity", it, enabled, Decimal) },
                { Field(if (edit.unit == item.unit) shownUnit else edit.unit, { onChange(edit.copy(unit = if (it == shownUnit) item.unit else it)) }, stringResource(R.string.manual_unit), "itemUnit", it, enabled, KeyboardOptions(imeAction = ImeAction.Next)) },
            )
            PortionChips(item.quantity, number(edit.quantity)) { onChange(edit.copy(quantity = it.plain())) }
            if (plan != null) CountsAs(edit, plan, enabled) { onChange(edit.copy(groups = it)) }
            SectionTitle(stringResource(R.string.food_this_food), Modifier.padding(top = 16.dp))
            Preview(edit.preview())
            MoreDetailsToggle(showDetails) { showDetails = !showDetails }
            AnimatedVisibility(showDetails) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(edit.name, { onChange(edit.copy(name = it)) }, stringResource(R.string.food_name_label), "itemName", Modifier.fillMaxWidth(), enabled,
                        KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next))
                    Field(edit.kcal, { onChange(edit.nutrient("kcal", it)) }, stringResource(R.string.energy_kcal), "itemCalories", Modifier.fillMaxWidth(), enabled, Decimal,
                        hint = stringResource(R.string.value_unknown).takeIf { edit.kcal.isEmpty() })
                    FieldPair(
                        { Field(edit.protein, { v -> onChange(edit.nutrient("protein", v)) }, stringResource(R.string.protein_g), "itemProtein", it, enabled, Decimal,
                            hint = stringResource(R.string.value_unknown).takeIf { edit.protein.isEmpty() }) },
                        { Field(edit.carbs, { v -> onChange(edit.nutrient("carbs", v)) }, stringResource(R.string.carbs_g), "itemCarbs", it, enabled, Decimal,
                            hint = stringResource(R.string.value_unknown).takeIf { edit.carbs.isEmpty() }) },
                    )
                    Field(edit.fat, { onChange(edit.nutrient("fat", it)) }, stringResource(R.string.fat_g), "itemFat", Modifier.fillMaxWidth(), enabled,
                        Decimal.copy(imeAction = ImeAction.Done), hint = stringResource(R.string.value_unknown).takeIf { edit.fat.isEmpty() })
                    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
                    Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val resources = LocalResources.current
                        Text(item.sourceCaption(resources), style = MaterialTheme.typography.bodyMedium, color = secondary)
                        if (item.reference.isNotEmpty()) Text(shownReference(resources, item.reference), style = MaterialTheme.typography.bodyMedium, color = secondary)
                        if (item.uncertain) Text(stringResource(R.string.food_uncertain), style = MaterialTheme.typography.bodyMedium, color = secondary)
                        Text(stringResource(R.string.food_edit_note),
                            style = MaterialTheme.typography.bodySmall, color = secondary)
                    }
                }
            }
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilledTonalButton(onAskPip, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("askPipAboutFood"), enabled = enabled) {
                    Icon(painterResource(R.drawable.ic_auto_awesome), contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.food_ask_pip_fix))
                }
                if (canDeleteFood || canDeleteMeal) {
                    val error = MaterialTheme.colorScheme.error
                    TextButton({ confirmDelete = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .testTag(if (canDeleteFood) "deleteFood" else "deleteMealFromFood"), enabled = enabled,
                        colors = ButtonDefaults.textButtonColors(contentColor = error)) {
                        Icon(painterResource(R.drawable.ic_delete), contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(if (canDeleteFood) R.string.food_delete else R.string.delete_meal))
                    }
                    if (!canDeleteFood) Text(stringResource(R.string.food_only_food_note), Modifier.padding(horizontal = 4.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (confirmDelete) {
            if (canDeleteFood) ConfirmDelete(stringResource(R.string.profiles_delete_title, item.name), stringResource(R.string.food_delete_message),
                stringResource(R.string.food_delete), "confirmDeleteFood", { confirmDelete = false; onDelete() }, { confirmDelete = false })
            else ConfirmDelete(stringResource(R.string.delete_meal_title), stringResource(R.string.delete_meal_message),
                stringResource(R.string.delete_meal), "confirmDeleteMeal", { confirmDelete = false; onDelete() }, { confirmDelete = false })
        }
    }
}

/** Two fields across; one per row at large text so labels and values keep their width. */
@Composable
private fun FieldPair(first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit) {
    if (isLargeText()) { first(Modifier.fillMaxWidth()); second(Modifier.fillMaxWidth()) }
    else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { first(Modifier.weight(1f)); second(Modifier.weight(1f)) }
}

@Composable
private fun Field(
    value: String, onChange: (String) -> Unit, label: String, tag: String, modifier: Modifier, enabled: Boolean,
    keyboard: KeyboardOptions, hint: String? = null,
) = OutlinedTextField(
    value, onChange, modifier.testTag(tag), enabled = enabled, singleLine = true, label = { Text(label) },
    // iOS shows "Unknown" in a blank row; an outlined field hides its placeholder under the label until focused.
    supportingText = hint?.let { { Text(it) } },
    textStyle = typedTextStyle().tabular(), keyboardOptions = keyboard,
)

/** Which portion groups this food counts in, for a person whose list differs from Pip's. */
@Composable
private fun CountsAs(edit: FoodEdit, plan: TrackingPlan, enabled: Boolean, onPick: (List<String>) -> Unit) {
    val counts = Portions.counts(edit.groups, (edit.preview() ?: edit.item).nutrition, plan.sizes)
    SectionTitle(stringResource(R.string.counts_as), Modifier.padding(top = 16.dp))
    val chip = @Composable { title: Int, selected: Boolean, tag: String, modifier: Modifier, groups: List<String> ->
        Surface(
            { onPick(groups) }, modifier.heightIn(min = 48.dp).testTag("countsAs-$tag").semantics { role = Role.Checkbox; this.selected = selected }, enabled = enabled,
            shape = CircleShape,
            color = if (selected) MaterialTheme.colorScheme.primary else MivuTheme.colors.summarySurface,
            contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        ) {
            Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
    val chips = @Composable { modifier: Modifier ->
        FoodGroup.entries.forEach { chip(it.title, edit.groups?.contains(it.name) == true, it.name, modifier, Portions.toggling(it, edit.groups)) }
        chip(R.string.portion_free, edit.groups?.isEmpty() == true, "free", modifier, emptyList())
    }
    // Four chips do not fit side by side at large text.
    if (isLargeText()) Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { chips(Modifier.fillMaxWidth()) }
    else Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { chips(Modifier.weight(1f)) }
    val counted = portionTexts(counts).joinToString(" · ").ifEmpty { "0" }
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).padding(horizontal = 4.dp).semantics(mergeDescendants = true) {}.testTag("foodCountsFor"),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.counts_for), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(counted, style = MaterialTheme.typography.bodyLarge.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Text(stringResource(R.string.counts_as_note), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** iOS portion chips: half, the original, one and a half and double the saved amount. */
@Composable
private fun PortionChips(original: Double, current: Double?, onPick: (Double) -> Unit) {
    val chips = listOf(Triple(0.5, "½×", R.string.food_scale_half), Triple(1.0, "1×", R.string.food_scale_original),
        Triple(1.5, "1½×", R.string.food_scale_one_and_half), Triple(2.0, "2×", R.string.food_scale_double))
    Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        chips.forEach { (factor, title, name) ->
            val spoken = stringResource(R.string.food_scale_spoken, stringResource(name))
            val value = original * factor
            val selected = current == value
            Surface(
                { onPick(value) },
                Modifier.weight(1f).heightIn(min = 48.dp).testTag("foodScale" + if (factor == 0.5 || factor == 1.5) factor.toString() else factor.toInt().toString())
                    .semantics { contentDescription = spoken; this.selected = selected },
                shape = CircleShape,
                color = if (selected) MaterialTheme.colorScheme.primary else MivuTheme.colors.summarySurface,
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            ) {
                Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.signed_figure, title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun Preview(result: FoodItem?) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MivuTheme.colors.summarySurface) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            KcalFigure(result?.nutrition?.kcal, "foodPreviewCalories")
            if (result != null) {
                val n = result.nutrition
                val resources = LocalResources.current
                val chips = listOf(Triple(stringResource(R.string.protein), n.protein, MivuTheme.colors.protein),
                    Triple(stringResource(R.string.carbs), n.carbs, MivuTheme.colors.carbs), Triple(stringResource(R.string.fat), n.fat, MivuTheme.colors.fat))
                val large = isLargeText()
                if (large) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    chips.forEach { (t, v, c) -> MacroChip(t, v?.let { resources.getString(R.string.amount_grams, it.fixed(1, resources.locale)) }, c, Modifier.fillMaxWidth(), inline = true) }
                } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    chips.forEach { (t, v, c) -> MacroChip(t, v?.let { resources.getString(R.string.amount_grams, it.fixed(1, resources.locale)) }, c, Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** A large kcal figure read as one phrase ("380 kcal"); "—" while there is no valid value. */
@Composable
internal fun KcalFigure(kcal: Double?, tag: String, missing: String? = null) {
    val text = kcal?.fixed(0, LocalResources.current.locale) ?: "—"
    val spoken = if (kcal == null && missing != null) missing else stringResource(R.string.amount_kcal, text)
    Row(
        Modifier.testTag(tag).clearAndSetSemantics { contentDescription = spoken },
        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(text, style = MaterialTheme.typography.displayMedium.tabular().copy(fontSize = 44.sp, lineHeight = 50.sp),
            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.kcal_unit), Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun MoreDetailsToggle(
    expanded: Boolean, title: String = stringResource(R.string.meal_more_details), tag: String = "foodMoreDetails",
    /** Inside a card: that card's side padding, so the title lines up with the rest of it. */
    inset: Dp? = null, onToggle: () -> Unit,
) {
    val angle by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
    val state = stringResource(if (expanded) R.string.expanded else R.string.collapsed)
    Surface(
        onToggle,
        Modifier.fillMaxWidth().padding(top = if (inset == null) 8.dp else 0.dp).heightIn(min = 48.dp).testTag(tag)
            .semantics { stateDescription = state; role = Role.Button },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Row(Modifier.padding(horizontal = inset ?: 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = null, Modifier.rotate(angle))
        }
    }
}
