package com.yakov103.mivu.ui.manual

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.R
import com.yakov103.mivu.ui.CaptureDialog
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.isLargeText
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import androidx.compose.ui.platform.LocalConfiguration
import java.util.UUID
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
        title = { Text("Discard changes?") },
        text = { Text("Your unsaved food and nutrition will be discarded.") },
        confirmButton = { TextButton({ snapAfterDiscard = false; onSnapIt?.invoke() }) { Text("Discard changes", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ snapAfterDiscard = false }) { Text("Keep editing") } },
    )
    CaptureDialog(
        title = if (model.appending) "Add food manually" else "Enter nutrition",
        closeTag = "cancelManualNutrition", saveTag = "saveManualNutrition",
        canSave = runCatching { draft.item(UUID.randomUUID()) }.isSuccess && !asking, saving = model.saving || asking,
        dirty = draft.isDirty || description.isNotEmpty(),
        discardMessage = "Your unsaved food and nutrition will be discarded.",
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
        var unitLeft by rememberSaveable { mutableStateOf(false) }
        if (askPip != null) DescribeSection(
            description, { description = it; askID = UUID.randomUUID().toString(); askFailed = false }, asking, askFailed,
            onAsk = {
                asking = true; askFailed = false
                scope.launch { if (askPip(description.trim(), UUID.fromString(askID))) onClose() else askFailed = true; asking = false }
            },
            onPhoto = onSnapIt?.let { snap -> { if (draft.isDirty || description.isNotEmpty()) snapAfterDiscard = true else snap() } },
        )
        SectionTitle("Food")
        Field(draft.name, { model.update(draft.copy(name = it)) }, "Food name", "manualFoodName", Modifier.fillMaxWidth(),
            fieldsEnabled, error = "Enter a food name.".takeIf { nameLeft && draft.name.isBlank() },
            keyboard = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next), onLeave = { nameLeft = true })
        pair(
            { Field(draft.quantity, { v -> model.update(draft.copy(quantity = v)) }, "Amount", "manualAmount", it, fieldsEnabled,
                error = draft.amountError, keyboard = Decimal) },
            { Field(draft.unit, { v -> model.update(draft.copy(unit = v)) }, "Unit", "manualUnit", it, fieldsEnabled,
                error = "Enter a unit.".takeIf { unitLeft && draft.unit.isBlank() }, keyboard = KeyboardOptions(imeAction = ImeAction.Next),
                onLeave = { unitLeft = true }) },
        )
        SectionTitle("Nutrition for this amount", Modifier.padding(top = 16.dp))
        NutrientField(draft.kcal, { model.update(draft.copy(kcal = it)) }, "Energy (kcal)", "manualCalories", Modifier.fillMaxWidth(), draft, fieldsEnabled)
        pair(
            { NutrientField(draft.protein, { v -> model.update(draft.copy(protein = v)) }, "Protein (g)", "manualProtein", it, draft, fieldsEnabled) },
            { NutrientField(draft.carbs, { v -> model.update(draft.copy(carbs = v)) }, "Carbs (g)", "manualCarbs", it, draft, fieldsEnabled) },
        )
        NutrientField(draft.fat, { model.update(draft.copy(fat = it)) }, "Fat (g)", "manualFat", Modifier.fillMaxWidth(), draft, fieldsEnabled,
            keyboard = Decimal.copy(imeAction = ImeAction.Done), onDone = { focus.clearFocus() })
        Text("Enter at least one nutrient. Leave unknown values blank; zero means a known zero. Saved as entered manually.",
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
                Text("View previously saved food", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** iOS `describeSection`: the easy path first. Ask Pip saves the text into Coach; Photo hands over to Snap It. */
@Composable
private fun DescribeSection(
    text: String, onText: (String) -> Unit, asking: Boolean, failed: Boolean, onAsk: () -> Unit, onPhoto: (() -> Unit)?,
) {
    SectionTitle("Easier: just describe it")
    OutlinedTextField(
        text, onText, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("manualDescribe"), enabled = !asking, minLines = 1, maxLines = 4,
        label = { Text("Describe what you ate") }, placeholder = { Text("2 eggs and toast") },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
    // Stacked at large text so the labels never break mid-word.
    val large = isLargeText()
    val buttons = @Composable { fill: Modifier ->
        if (onPhoto != null) TextButton(onPhoto, fill.heightIn(min = 48.dp).testTag("manualSnapIt"), enabled = !asking) {
            Icon(painterResource(R.drawable.ic_photo_camera), contentDescription = null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Photo")
        }
        Button(onAsk, fill.heightIn(min = 48.dp).testTag("manualAskPip"), enabled = text.isNotBlank() && !asking) {
            Icon(painterResource(R.drawable.ic_auto_awesome), contentDescription = null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Ask Pip")
        }
    }
    if (large) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { buttons(Modifier.fillMaxWidth()) }
    else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        buttons(Modifier) // Photo at the start, Ask Pip at the end
    }
    if (failed) Text("Could not send to Pip. Your text is still here.", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    Text("Pip works out the nutrition. Know the exact numbers? Type them below.", Modifier.padding(horizontal = 4.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
}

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
) = Field(value, onChange, label, tag, modifier, enabled, draft.nutrientError(value), keyboard, onDone,
    // iOS shows "Unknown" in a blank row; an outlined field hides its placeholder under the label until focused.
    hint = "Unknown".takeIf { value.isEmpty() })

@Composable
private fun Field(
    value: String, onChange: (String) -> Unit, label: String, tag: String, modifier: Modifier, enabled: Boolean,
    error: String? = null, keyboard: KeyboardOptions = KeyboardOptions.Default, onDone: () -> Unit = {}, hint: String? = null,
    onLeave: () -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, modifier.testTag(tag).onFocusChanged { if (focused && !it.isFocused) onLeave(); focused = it.isFocused }, enabled = enabled, singleLine = true,
        label = { Text(label) },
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
                Text("Recorded day", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(date, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(if (appending) "The meal’s original day and time are kept." else "Time will be unspecified.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A diary day's local date as a short weekday date ("Sat, Oct 24"), or the stored label if it does not parse. */
@Composable
internal fun dayDate(localDate: String): String {
    val locale = LocalConfiguration.current.locales[0]
    return runCatching {
        LocalDate.parse(localDate).format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEMMMd"), locale))
    }.getOrDefault(localDate)
}
