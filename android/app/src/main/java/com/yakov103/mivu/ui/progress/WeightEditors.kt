package com.yakov103.mivu.ui.progress

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.date
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.shownUnit
import com.yakov103.mivu.ui.CaptureDialog
import com.yakov103.mivu.ui.MeasureRuler
import com.yakov103.mivu.ui.manual.dayDate

/** iOS `MorningWeightEditorView` ("Add weight manually") and `WeightCorrectionView` ("Edit weight") as an M3 full-screen dialog. */
@Composable
fun WeightEditorScreen(model: WeightEditorViewModel, onClose: () -> Unit) {
    LaunchedEffect(model.saved) { if (model.saved) onClose() }
    val correcting = model.correcting
    val unit = LocalResources.current.shownUnit(model.unit)
    CaptureDialog(
        title = stringResource(if (correcting) R.string.weight_edit else R.string.add_weight_manually),
        closeTag = "cancelWeight", saveTag = "saveWeight",
        canSave = model.valid && model.loaded, saving = model.saving, dirty = model.dirty,
        discardTitle = stringResource(if (correcting) R.string.weight_discard_correction else R.string.weight_discard_entry), discardMessage = null,
        onClose = onClose, onSave = model::save, textSave = true,
    ) {
        EditorSection(if (correcting) stringResource(R.string.weight_morning_on, LocalResources.current.date(model.localDate ?: "")) else stringResource(R.string.morning_weight))
        if (!correcting) model.localDate?.let { EditorNote(stringResource(R.string.weight_waking_day, dayDate(it))) }
        val showError = model.value.isNotBlank() && !model.valid
        WeightRuler(stringResource(if (correcting) R.string.weight_in_unit else R.string.weight_with_unit, unit), model.value, { model.value = it }, model.unit, "weightInput",
            placeholder = model.initial?.value ?: if (model.unit == "lb") 154.0 else 70.0, enabled = model.loaded && !model.saving)
        if (showError) Text(stringResource(if (correcting) R.string.weight_invalid_correction else R.string.weight_invalid, unit),
            Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error)
        EditorNote(stringResource(when {
            correcting -> R.string.weight_note_correcting
            model.dayID == null -> R.string.weight_note_today
            else -> R.string.weight_note_day
        }))
        model.loadError?.let { LoadError(it, stringResource(R.string.weight_retry_load), model::load) }
    }
    model.saveError?.let { SaveFailed(stringResource(R.string.weight_save_failed), it) { model.saveError = null } }
}

/** A weight typed or dragged on a ruler, under its visible name. */
@Composable
internal fun WeightRuler(title: String, text: String, onChange: (String) -> Unit, unit: String, tag: String, placeholder: Double, enabled: Boolean = true) {
    Text(title, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.titleSmall)
    MeasureRuler(title, text, onChange, if (unit == "lb") 66.0..550.0 else 30.0..250.0, 0.1, LocalResources.current.shownUnit(unit), Math.round(placeholder * 10) / 10.0, tag, enabled = enabled)
}

/** A section label, as the mockup's primary-coloured group titles. */
@Composable
internal fun EditorSection(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
}

@Composable
internal fun EditorNote(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** An outlined number field: the iOS validation line shows as its error supporting text. */
@Composable
internal fun EditorField(
    value: String, onChange: (String) -> Unit, label: String, tag: String, modifier: Modifier = Modifier.fillMaxWidth(),
    enabled: Boolean = true, error: String? = null, keyboard: KeyboardType = KeyboardType.Decimal, last: Boolean = false,
) {
    OutlinedTextField(
        value, onChange, modifier.heightIn(min = 48.dp).testTag(tag), enabled = enabled, singleLine = true,
        label = { Text(label) },
        isError = error != null,
        supportingText = error?.let { { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = if (last) ImeAction.Done else ImeAction.Next),
    )
}

@Composable
internal fun LoadError(message: String, retry: String, onRetry: () -> Unit) {
    Text(message, Modifier.padding(4.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error)
    TextButton(onRetry, Modifier.heightIn(min = 48.dp)) { Text(retry) }
}

/** iOS's "Could not save …" alert: OK closes it and the draft stays. */
@Composable
internal fun SaveFailed(title: String, message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onDismiss, Modifier.heightIn(min = 48.dp).testTag("saveFailedOK")) { Text(stringResource(R.string.ok)) } },
    )
}
