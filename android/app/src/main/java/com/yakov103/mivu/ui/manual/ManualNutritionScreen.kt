package com.yakov103.mivu.ui.manual

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.Portions
import com.yakov103.mivu.diary.shownUnit
import com.yakov103.mivu.locale
import com.yakov103.mivu.ui.CaptureDialog
import com.yakov103.mivu.ui.MeasureRuler
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.isLargeText
import com.yakov103.mivu.ui.today.tabular
import com.yakov103.mivu.ui.typedTextStyle
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.ceil
import kotlinx.coroutines.launch

/** iOS `ManualNutritionView` as an M3 full-screen dialog: Close and Save in the top bar, outlined fields, "Discard changes?" on back. */
@Composable
fun ManualNutritionScreen(
    model: ManualNutritionViewModel,
    onClose: () -> Unit,
    onSaved: (UUID) -> Unit,
    /** Saves a description into Coach under the given ID and opens it; null hides the describe box (no model can analyze). */
    askPip: (suspend (text: String, submissionID: UUID) -> Boolean)? = null,
    onSnapIt: (() -> Unit)? = null,
) {
    val draft = model.draft
    val focus = LocalFocusManager.current
    var description by rememberSaveable { mutableStateOf("") }
    var askID by rememberSaveable { mutableStateOf(UUID.randomUUID().toString()) }
    var asking by remember { mutableStateOf(false) }
    var askFailed by rememberSaveable { mutableStateOf(false) }
    var snapAfterDiscard by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(model.savedMealID) { model.savedMealID?.let(onSaved) }
    if (snapAfterDiscard) AlertDialog(
        onDismissRequest = { snapAfterDiscard = false },
        title = { Text(stringResource(R.string.composer_discard_title)) },
        text = { Text(stringResource(R.string.manual_discard_message)) },
        confirmButton = { TextButton({ snapAfterDiscard = false; onSnapIt?.invoke() }) { Text(stringResource(R.string.composer_discard), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ snapAfterDiscard = false }) { Text(stringResource(R.string.keep_editing)) } },
    )
    CaptureDialog(
        title = stringResource(if (model.appending) R.string.meal_add_food_manually else R.string.manual_title),
        closeTag = "cancelManualNutrition", saveTag = "saveManualNutrition",
        canSave = runCatching { draft.item(UUID.randomUUID()) }.isSuccess && !asking, saving = model.saving || asking,
        dirty = draft.isDirty || description.isNotEmpty(),
        discardMessage = stringResource(R.string.manual_discard_message),
        onClose = onClose, onSave = model::save,
    ) {
        val fieldsEnabled = !model.saving && !asking
        val pair = @Composable { first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit ->
            // Two across as the mockup; one per row at large text so labels and values keep their width.
            if (isLargeText()) { first(Modifier.fillMaxWidth()); second(Modifier.fillMaxWidth()) }
            else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { first(Modifier.weight(1f)); second(Modifier.weight(1f)) }
        }
        // iOS only disables Save; Android also names a blank field, once the person has left it.
        var nameLeft by rememberSaveable { mutableStateOf(false) }
        if (askPip != null) DescribeSection(
            description, { description = it; askID = UUID.randomUUID().toString(); askFailed = false }, asking, askFailed,
            onAsk = {
                asking = true; askFailed = false
                scope.launch { if (askPip(description.trim(), UUID.fromString(askID))) onClose() else askFailed = true; asking = false }
            },
            onPhoto = onSnapIt?.let { snap -> { if (draft.isDirty || description.isNotEmpty()) snapAfterDiscard = true else snap() } },
        )
        SectionTitle(stringResource(R.string.manual_food))
        Field(draft.name, { model.update(draft.copy(name = it)) }, stringResource(R.string.manual_food_name), "manualFoodName", Modifier.fillMaxWidth(),
            fieldsEnabled, error = stringResource(R.string.manual_food_name_missing).takeIf { nameLeft && draft.name.isBlank() },
            keyboard = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next), onLeave = { nameLeft = true })
        if (model.recentFoods.isNotEmpty()) RecentFoods(model.recentFoods, draft.name, fieldsEnabled) { focus.clearFocus(); model.update(draft.using(it)) }
        AmountCard(draft, fieldsEnabled, model::update)
        SectionTitle(stringResource(R.string.manual_nutrition_for_amount), Modifier.padding(top = 16.dp))
        NutrientField(draft.kcal, { model.update(draft.copy(kcal = it)) }, stringResource(R.string.energy_kcal), "manualCalories", Modifier.fillMaxWidth(), draft, fieldsEnabled)
        pair(
            { NutrientField(draft.protein, { v -> model.update(draft.copy(protein = v)) }, stringResource(R.string.protein_g), "manualProtein", it, draft, fieldsEnabled) },
            { NutrientField(draft.carbs, { v -> model.update(draft.copy(carbs = v)) }, stringResource(R.string.carbs_g), "manualCarbs", it, draft, fieldsEnabled) },
        )
        NutrientField(draft.fat, { model.update(draft.copy(fat = it)) }, stringResource(R.string.fat_g), "manualFat", Modifier.fillMaxWidth(), draft, fieldsEnabled,
            keyboard = Decimal.copy(imeAction = ImeAction.Done), onDone = { focus.clearFocus() })
        Text(stringResource(if (draft.usesRecentFood) R.string.manual_footer_recent else R.string.manual_footer),
            Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        model.recordedDay?.let { RecordedDay(it, model.appending) }
        model.message?.let {
            Text(it, Modifier.padding(4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        model.reconciledMealID?.let { id ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { onSaved(id) }.testTag("reconciledManualFood"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null, tint = MivuTheme.colors.success)
                Text(stringResource(R.string.manual_view_saved), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** iOS `describeSection`: the easy path first. Ask Pip saves the text into Coach; Photo hands over to Snap It. */
@Composable
private fun DescribeSection(
    text: String, onText: (String) -> Unit, asking: Boolean, failed: Boolean, onAsk: () -> Unit, onPhoto: (() -> Unit)?,
) {
    SectionTitle(stringResource(R.string.manual_describe_title))
    OutlinedTextField(
        text, onText, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("manualDescribe"), textStyle = typedTextStyle(), enabled = !asking, minLines = 1, maxLines = 4,
        label = { Text(stringResource(R.string.manual_describe_label)) }, placeholder = { Text(stringResource(R.string.manual_describe_example)) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
    // Stacked at large text so the labels never break mid-word.
    val large = isLargeText()
    val buttons = @Composable { fill: Modifier ->
        if (onPhoto != null) TextButton(onPhoto, fill.heightIn(min = 48.dp).testTag("manualSnapIt"), enabled = !asking) {
            Icon(painterResource(R.drawable.ic_photo_camera), contentDescription = null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.photo))
        }
        Button(onAsk, fill.heightIn(min = 48.dp).testTag("manualAskPip"), enabled = text.isNotBlank() && !asking) {
            Icon(painterResource(R.drawable.ic_auto_awesome), contentDescription = null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.ask_pip))
        }
    }
    if (large) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { buttons(Modifier.fillMaxWidth()) }
    else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        buttons(Modifier) // Photo at the start, Ask Pip at the end
    }
    if (failed) Text(stringResource(R.string.manual_ask_failed), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    Text(stringResource(R.string.manual_ask_note), Modifier.padding(horizontal = 4.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
}

/** iOS `recentRow`: foods logged before, one tap refills name, amount and nutrients. */
@Composable
private fun RecentFoods(foods: List<FoodItem>, name: String, enabled: Boolean, onUse: (FoodItem) -> Unit) {
    Text(stringResource(R.string.manual_recent_foods), Modifier.padding(start = 4.dp, top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        foods.forEach { food ->
            FilterChip(food.name == name, { onUse(food) }, { Text(food.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                Modifier.widthIn(max = if (isLargeText()) Dp.Infinity else 220.dp).heightIn(min = 48.dp).testTag("recentFood"), enabled)
        }
    }
}

/** iOS's amount section: the ruler, the unit, presets and what the amount adds up to, live. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AmountCard(draft: ManualNutritionDraft, enabled: Boolean, onChange: (ManualNutritionDraft) -> Unit) {
    val focus = LocalFocusManager.current
    val resources = LocalResources.current
    val mass = ManualNutritionDraft.isMass(draft.unit)
    // Grows to fit a typed amount, up to five times its usual end; larger typed amounts still save. Zero keeps labelled
    // marks on round numbers.
    val top = if (mass) 1000.0 else 10.0
    val end = (ceil((draft.amount ?: 0.0) / top) * top).coerceIn(top, top * 5)
    Surface(Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // A fresh ruler per unit, so its marks start clean.
            key(draft.unit) {
                MeasureRuler(stringResource(R.string.manual_amount), draft.quantity, { onChange(draft.withAmount(it.removeSuffix(".0"))) }, 0.0..end, if (mass) 5.0 else 0.5,
                    resources.shownUnit(draft.unit, draft.amount ?: 1.0), if (mass) 100.0 else 1.0, "manualAmount", feedbackEvery = if (mass) 10 else 2, enabled = enabled, decimal = true)
            }
            if (draft.amount == null) Text(stringResource(R.string.manual_amount_invalid), Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            val units = ManualNutritionDraft.UNITS + listOfNotNull(draft.unit.takeIf { it !in ManualNutritionDraft.UNITS })
            val unitLabel = stringResource(R.string.manual_unit)
            val choose = { unit: String -> if (unit != draft.unit) { focus.clearFocus(); onChange(draft.withUnit(unit)) } }
            // Four labels no longer fit across at large text, so they wrap instead of clipping.
            if (isLargeText()) FlowRow(Modifier.fillMaxWidth().selectableGroup().semantics { contentDescription = unitLabel },
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                units.forEach { unit ->
                    FilterChip(unit == draft.unit, { choose(unit) }, { Text(resources.shownUnit(unit)) }, Modifier.heightIn(min = 48.dp).testTag("manualUnit-$unit"), enabled)
                }
            } else SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().semantics { contentDescription = unitLabel }) {
                units.forEachIndexed { i, unit ->
                    SegmentedButton(unit == draft.unit, { choose(unit) },
                        SegmentedButtonDefaults.itemShape(i, units.size), Modifier.heightIn(min = 48.dp).testTag("manualUnit-$unit"), enabled, icon = {}) {
                        Text(resources.shownUnit(unit), maxLines = 1)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (if (mass) listOf(50.0, 100.0, 150.0, 200.0, 300.0) else listOf(0.5, 1.0, 1.5, 2.0)).forEach { value ->
                    val text = ManualNutritionDraft.text(value, 2)
                    val spoken = stringResource(R.string.amount_unit, text, resources.shownUnit(draft.unit, value))
                    FilterChip(draft.amount == value, { focus.clearFocus(); onChange(draft.withAmount(text)) },
                        { Text(if (value == 0.5 || value == 1.5) Portions.shown(value) else text) },
                        Modifier.heightIn(min = 48.dp).testTag("manualPreset-$text").semantics { contentDescription = spoken }, enabled)
                }
            }
            if (listOf(draft.kcal, draft.protein, draft.carbs, draft.fat).any { it.isNotEmpty() }) LiveSummary(draft)
        }
    }
}

/** Energy and the macro split follow the ruler live, so the effect of an amount is visible while dragging. */
@Composable
private fun LiveSummary(draft: ManualNutritionDraft) {
    val colors = MivuTheme.colors
    val locale = LocalResources.current.locale
    val grams = listOf(draft.protein, draft.carbs, draft.fat).map(ManualNutritionDraft::number)
    val macros = listOf(Triple(R.string.manual_protein_grams, colors.protein, 4), Triple(R.string.manual_carbs_grams, colors.carbs, 4), Triple(R.string.manual_fat_grams, colors.fat, 9))
    val legend = macros.zip(grams).mapNotNull { (macro, g) -> g?.let { stringResource(macro.first, it.amount(locale)) to macro.second } }
    val energy = draft.kcal.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.manual_kcal, it) }
    val spoken = (listOfNotNull(energy) + legend.map { it.first }).joinToString().ifEmpty { stringResource(R.string.value_unknown) }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).testTag("manualLiveSummary").clearAndSetSemantics { contentDescription = spoken },
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (draft.kcal.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(draft.kcal, Modifier.alignByBaseline(), style = MaterialTheme.typography.displaySmall.tabular(), fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.kcal_unit), Modifier.alignByBaseline(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // The split only adds up when every macro is known; unknown is not zero.
        val parts = macros.zip(grams).map { (macro, g) -> g?.takeIf { it.isFinite() && it >= 0 }?.let { (it * macro.third).toFloat() to macro.second } }
        if (parts.all { it != null } && parts.any { it!!.first > 0 }) Row(Modifier.fillMaxWidth().height(8.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            parts.filterNotNull().filter { it.first > 0 }.forEach { (weight, color) -> Box(Modifier.weight(weight).fillMaxHeight().background(color, CircleShape)) }
        }
        if (legend.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            legend.forEach { (text, color) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.size(8.dp).background(color, CircleShape))
                    Text(text, style = MaterialTheme.typography.labelMedium.tabular())
                }
            }
        }
    }
}

private fun Double.amount(locale: Locale) = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }.format(this)

private val Decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next)

@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(horizontal = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun NutrientField(
    value: String, onChange: (String) -> Unit, label: String, tag: String, modifier: Modifier, draft: ManualNutritionDraft, enabled: Boolean,
    keyboard: KeyboardOptions = Decimal, onDone: () -> Unit = {},
) = Field(value, onChange, label, tag, modifier, enabled, stringResource(R.string.manual_nutrient_invalid).takeIf { draft.nutrientInvalid(value) }, keyboard, onDone,
    // iOS shows "Unknown" in a blank row; an outlined field hides its placeholder under the label until focused.
    hint = stringResource(R.string.value_unknown).takeIf { value.isEmpty() })

@Composable
private fun Field(
    value: String, onChange: (String) -> Unit, label: String, tag: String, modifier: Modifier, enabled: Boolean,
    error: String? = null, keyboard: KeyboardOptions = KeyboardOptions.Default, onDone: () -> Unit = {}, hint: String? = null,
    onLeave: () -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, modifier.testTag(tag).onFocusChanged { if (focused && !it.isFocused) onLeave(); focused = it.isFocused }, enabled = enabled, singleLine = true,
        textStyle = typedTextStyle(), label = { Text(label) },
        isError = error != null,
        supportingText = (error ?: hint)?.let { { Text(it) } },
        keyboardOptions = keyboard,
        keyboardActions = KeyboardActions(onDone = { onDone() }),
    )
}

@Composable
private fun RecordedDay(localDate: String, appending: Boolean) {
    val date = dayDate(localDate)
    Surface(Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.manual_recorded_day), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(date, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(stringResource(if (appending) R.string.manual_time_kept else R.string.manual_time_unspecified),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A diary day's local date as a short weekday date ("Sat, Oct 24"), or the stored label if it does not parse. */
@Composable
internal fun dayDate(localDate: String): String {
    val locale = LocalResources.current.locale
    return runCatching {
        LocalDate.parse(localDate).format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEMMMd"), locale))
    }.getOrDefault(localDate)
}
