package com.yakov103.mivu.ui.today

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.wakingDayTitle
import com.yakov103.mivu.progress.PipNotice
import com.yakov103.mivu.progress.WeeklyLetter
import com.yakov103.mivu.progress.offer
import com.yakov103.mivu.progress.text
import com.yakov103.mivu.ui.progress.PipBesideText
import com.yakov103.mivu.ui.progress.WeeklyLetterRow
import com.yakov103.mivu.ui.progress.progressNumber
import com.yakov103.mivu.ui.theme.MivuTheme
import java.text.NumberFormat
import kotlin.math.abs
import kotlinx.coroutines.launch
import com.yakov103.mivu.locale
import com.yakov103.mivu.diary.shownUnit
import java.util.Locale

// Port of ios/Mivu/Diary/MorningCheckInCard.swift (mockup frames 3 and 4).

/**
 * Shown after a new waking day starts: the last day's recap and an optional weigh-in. Nothing here blocks logging; the
 * first meal of the day hides it. [compact] is Coach's short weigh-in bubble above Pip, shown only while [MorningState.asking].
 */
@Composable
fun MorningCheckInCard(
    state: MorningState,
    unit: String,
    onUnit: (String) -> Unit,
    onSave: suspend (kg: Double) -> Boolean,
    onSkip: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onTellCoach: (() -> Unit)? = null,
    /** What Pip noticed in the diary; the full card only, since in Coach his bubble says it. */
    notice: PipNotice? = null,
    /** Sends the offer's message to Coach; null when nothing can answer it, so no link shows. */
    onOffer: ((message: String) -> Unit)? = null,
    /** Pip's unread letter about last week; that morning it takes the notice's place, so the card holds one thing from Pip. */
    letter: WeeklyLetter? = null,
    onLetter: (WeeklyLetter) -> Unit = {},
) {
    var weight by rememberSaveable(state.dayID) { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val focus = LocalFocusManager.current
    val resources = LocalResources.current
    val greeting = stringResource(state.greeting)
    val entered = progressNumber(weight)?.takeIf { it > 0 }?.let { if (unit == "lb") it * KG_PER_LB else it }?.takeIf { it in 20.0..400.0 }
    val save = {
        if (entered != null && !saving) scope.launch {
            saving = true
            focus.clearFocus()
            if (onSave(entered)) { weight = ""; haptic.performHapticFeedback(HapticFeedbackType.Confirm) }
            saving = false
        }
    }
    val field = @Composable { m: Modifier ->
        WeightField(weight, { weight = it }, unit, onUnit, state.lastKg?.let { display(it, unit, resources.locale) }, labelled = !compact, onDone = { save() }, m)
    }
    val saveButton = @Composable { m: Modifier ->
        Button({ save() }, m.heightIn(min = 48.dp).testTag("morningWeightSave"), enabled = entered != null && !saving) {
            if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.save))
        }
    }
    val skip = { focus.clearFocus(); onSkip() }

    if (compact) {
        if (!state.asking) return
        Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 2.dp) {
            Column(Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.checkin_weighed_in, greeting), Modifier.weight(1f).testTag("morningCheckIn"),
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    DismissButton(onDismiss)
                }
                Row(Modifier.padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    field(Modifier.weight(1f))
                    saveButton(Modifier)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    onTellCoach?.let { TextButton(it, Modifier.heightIn(min = 48.dp).testTag("morningTellCoach")) { Text(stringResource(R.string.checkin_tell_coach)) } }
                    Spacer(Modifier.weight(1f))
                    TextButton(skip, Modifier.heightIn(min = 48.dp).testTag("morningWeightSkip")) { Text(stringResource(R.string.checkin_skip)) }
                }
            }
        }
        return
    }

    WhiteCard(modifier) {
        Column(Modifier.padding(20.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(greeting, Modifier.weight(1f).semantics { heading() }.testTag("morningCheckIn"),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                DismissButton(onDismiss)
            }
            state.recap?.let { recap ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(wakingDayTitle(resources, recap.previous.localDate, relativeTo = state.localDate),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // Unknown while a meal waits for its estimate: a dash, not a false 0.
                    val kcal = recap.previous.totals.kcal
                    val whole = NumberFormat.getIntegerInstance(resources.locale)
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(kcal?.let(whole::format) ?: "—", Modifier.speaksUnknown(kcal == null), style = MaterialTheme.typography.headlineSmall.tabular(), fontWeight = FontWeight.Bold)
                        Text(recap.targetKcal?.let { stringResource(R.string.of_kcal, whole.format(it)) } ?: stringResource(R.string.kcal_unit), Modifier.padding(bottom = 3.dp),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (kcal != null) recap.targetKcal?.takeIf { it > 0 }?.let { target ->
                        val progressLabel = stringResource(R.string.checkin_intake_toward_goal)
                        LinearProgressIndicator(
                            progress = { minOf(kcal / target, 1.0).toFloat() },
                            modifier = Modifier.fillMaxWidth().semantics { contentDescription = progressLabel },
                            drawStopIndicator = {},
                        )
                    }
                }
            }
            if (letter != null) WeeklyLetterRow(letter, Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { onLetter(letter) })
            else if (notice != null) NoticeRow(notice, onOffer)
            if (state.asking) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    WeightLabel(stringResource(R.string.morning_weight))
                    field(Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(skip, Modifier.weight(1f).heightIn(min = 48.dp).testTag("morningWeightSkip")) { Text(stringResource(R.string.checkin_skip)) }
                        saveButton(Modifier.weight(1f))
                    }
                }
            } else {
                state.todayWeight?.let { entry ->
                    val kg = if (entry.unit == "lb") entry.value * KG_PER_LB else entry.value
                    Row(Modifier.heightIn(min = 48.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                        WeightLabel(stringResource(R.string.amount_unit, display(kg, unit, resources.locale), resources.shownUnit(unit)), Modifier.weight(1f))
                        // The weekly trend, not the day-to-day change: daily swings are mostly water.
                        state.trendKg?.let { trend ->
                            val sign = if (trend > 0) "+" else if (trend < 0) "−" else ""
                            Text(stringResource(R.string.checkin_trend_week, sign, display(abs(trend), unit, resources.locale), resources.shownUnit(unit)),
                                style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null, tint = MivuTheme.colors.success)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.checkin_set_for_today), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                        color = MivuTheme.colors.success)
                }
            }
        }
    }
}

/** Pip's one observation for the day, with at most one next step. */
@Composable
private fun NoticeRow(notice: PipNotice, onOffer: ((String) -> Unit)?) {
    val resources = LocalResources.current
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PipBesideText()
        Column(Modifier.weight(1f).heightIn(min = 44.dp), verticalArrangement = Arrangement.Center) {
            Text(notice.text(resources), Modifier.testTag("morningPipNotice"), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            // A quiet text link under his sentence, so the weigh-in stays the card's one real job.
            val offer = notice.offer(resources)
            if (offer != null && onOffer != null) Row(
                // The touch area reaches past the words; the words stay in line with the sentence.
                Modifier.offset(x = (-8).dp).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                    .clickable(onClickLabel = stringResource(R.string.pip_offer_action), role = Role.Button) { onOffer(offer.message) }
                    .padding(horizontal = 8.dp).testTag("morningPipOffer"),
                verticalAlignment = Alignment.CenterVertically) {
                Text(offer.title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary)
                Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun DismissButton(onDismiss: () -> Unit) {
    IconButton(onDismiss, Modifier.testTag("morningDismiss")) {
        Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.checkin_hide), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WeightLabel(text: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_monitor_weight), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge.tabular(), fontWeight = FontWeight.Medium)
    }
}

/** The weight field with its kg/lb menu; the placeholder is the last weight in the chosen unit. */
@Composable
private fun WeightField(
    value: String, onValue: (String) -> Unit, unit: String, onUnit: (String) -> Unit, placeholder: String?, labelled: Boolean,
    onDone: () -> Unit, modifier: Modifier,
) {
    val label = stringResource(if (unit == "lb") R.string.checkin_weight_pounds else R.string.checkin_weight_kilograms)
    val resources = LocalResources.current
    val unitLabel = stringResource(R.string.checkin_unit_spoken, resources.shownUnit(unit))
    var menu by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onValue,
        modifier.testTag("morningWeight").then(if (labelled) Modifier else Modifier.semantics { contentDescription = label }),
        label = if (labelled) ({ Text(label) }) else null,
        placeholder = { Text(placeholder ?: stringResource(R.string.weight)) },
        singleLine = true,
        textStyle = MaterialTheme.typography.titleLarge.tabular(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        trailingIcon = {
            Box {
                // Its own button inside the field's merged node, spoken as "Unit, kg".
                TextButton({ menu = true }, Modifier.heightIn(min = 48.dp).semantics { contentDescription = unitLabel }) {
                    Row(Modifier.clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically) {
                        Text(resources.shownUnit(unit))
                        Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = null)
                    }
                }
                DropdownMenu(menu, { menu = false }) {
                    listOf("kg", "lb").forEach { option ->
                        DropdownMenuItem({ Text(resources.shownUnit(option)) }, { menu = false; onUnit(option) })
                    }
                }
            }
        },
    )
}

/** Kilograms shown in [unit], one decimal. */
private fun display(kg: Double, unit: String, locale: Locale): String =
    NumberFormat.getNumberInstance(locale).apply { minimumFractionDigits = 1; maximumFractionDigits = 1 }.format(if (unit == "lb") kg / KG_PER_LB else kg)
