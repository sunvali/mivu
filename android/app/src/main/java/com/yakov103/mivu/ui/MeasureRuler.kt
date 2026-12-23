package com.yakov103.mivu.ui

import android.animation.ValueAnimator
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yakov103.mivu.R
import com.yakov103.mivu.locale
import com.yakov103.mivu.ui.progress.progressNumber
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged

// Port of ios/Mivu/Design/MeasureRuler.swift.

/**
 * A large number over a horizontal ruler that snaps to [step], for height, weight and other measures.
 * The number is a text field, so an exact value can always be typed and the ruler follows it; dragging the ruler writes
 * the number back through [onTextChange]. Tags: [tag] is the number field, `${tag}Ruler` the ruler.
 *
 * TalkBack and Switch Access see one adjustable control (range info, set progress, increase and decrease actions) that
 * moves one whole unit, or one haptic interval on fine rulers, at a time; arrow keys move one [step].
 *
 * @param range the values the ruler scrolls through; typed numbers outside it keep their text and sit at the nearest end
 * @param placeholder where the ruler rests while the text is empty
 * @param formatted replaces the text field with a read-only label, for values like 5′ 7″ that do not type as one number
 * @param majorEvery steps between labelled marks; by default every whole unit for 0.1 steps, else every 10
 * @param feedbackEvery steps between haptic ticks while dragging, so fine rulers tick only on round values
 * @param decimal whether a fraction can be typed; a coarse ruler may still take one, such as 62.5 g
 * @param enabled false dims the control and ignores input, while what it edits is still loading
 */
@Composable
fun MeasureRuler(
    title: String,
    text: String,
    onTextChange: (String) -> Unit,
    range: ClosedFloatingPointRange<Double>,
    step: Double,
    unit: String,
    placeholder: Double,
    tag: String,
    modifier: Modifier = Modifier,
    formatted: ((Double) -> String)? = null,
    majorEvery: Int? = null,
    feedbackEvery: Int = 1,
    enabled: Boolean = true,
    decimal: Boolean = step < 1,
) {
    val count = ((range.endInclusive - range.start) / step).roundToInt() + 1
    val major = majorEvery ?: if (step < 1) (1 / step).roundToInt() else 10
    val number = progressNumber(text)
    val current = number ?: placeholder
    fun valueAt(index: Int) = range.start + index * step
    fun indexOf(value: Double) = ((value - range.start) / step).roundToInt().coerceIn(0, count - 1)
    fun write(value: Double) = if (step < 1) String.format(Locale.ROOT, "%.1f", value) else value.roundToInt().toString()

    val density = LocalDensity.current
    val tickPx = with(density) { TickWidth.toPx() }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = indexOf(current))
    val haptic = LocalHapticFeedback.current
    var programmatic by remember { mutableStateOf(false) }
    // Keyed on the tick count: a unit switch reuses this ruler with a longer or shorter range.
    val centered by remember(count, tickPx) { derivedStateOf { ((state.firstVisibleItemIndex * tickPx + state.firstVisibleItemScrollOffset) / tickPx).roundToInt().coerceIn(0, count - 1) } }
    val latestNumber by rememberUpdatedState(number)
    val latestChange by rememberUpdatedState(onTextChange)

    // Dragging, and the snap that follows, write the number; typing never has the ruler rewrite it.
    LaunchedEffect(count) {
        snapshotFlow { if (state.isScrollInProgress && !programmatic) centered else -1 }.distinctUntilChanged().collect { index ->
            if (index < 0 || latestNumber?.let(::indexOf) == index) return@collect
            latestChange(write(valueAt(index)))
            if ((valueAt(index) / step).roundToInt() % feedbackEvery == 0) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
    }
    val focus = LocalFocusManager.current
    LaunchedEffect(count) { snapshotFlow { state.isScrollInProgress && !programmatic }.collect { if (it) focus.clearFocus() } }
    // Typing, or an accessibility action, moves the ruler; "Remove animations" makes it jump.
    LaunchedEffect(number) {
        val target = indexOf(number ?: return@LaunchedEffect)
        if (state.isScrollInProgress || target == centered) return@LaunchedEffect
        programmatic = true
        try { if (ValueAnimator.areAnimatorsEnabled()) state.animateScrollToItem(target) else state.scrollToItem(target) } finally { programmatic = false }
    }

    val swipe = max(1.0, step * feedbackEvery)
    fun adjust(to: Double) = onTextChange(write(((to / swipe).roundToInt() * swipe).coerceIn(range.start, range.endInclusive)))
    fun nudge(by: Double) = onTextChange(write((current + by).coerceIn(range.start, range.endInclusive)))
    val value = write(current).removeSuffix(".0").replace('.', DecimalFormatSymbols.getInstance(LocalResources.current.locale).decimalSeparator)
    val spoken = formatted?.invoke(current) ?: if (unit.isEmpty()) value else stringResource(R.string.amount_unit, value, unit)
    val increase = stringResource(R.string.manual_increase)
    val decrease = stringResource(R.string.manual_decrease)
    var focused by remember { mutableStateOf(false) }

    Column(modifier.fillMaxWidth().graphicsLayer { alpha = if (enabled) 1f else 0.5f }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Readout(title, text, onTextChange, formatted?.invoke(current), unit, placeholder, step, tag, enabled, decimal)
        // Numbers grow to the right on a scale in every language.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            BoxWithConstraints(
                Modifier.fillMaxWidth().height(64.dp).testTag(tag + "Ruler")
                    .border(if (focused) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else BorderStroke(0.dp, Color.Transparent), RoundedCornerShape(8.dp))
                    .onFocusChanged { focused = it.isFocused }
                    .onKeyEvent { event ->
                        if (!enabled) return@onKeyEvent false
                        val by = when (event.key) { Key.DirectionRight, Key.DirectionUp -> step; Key.DirectionLeft, Key.DirectionDown -> -step; else -> return@onKeyEvent false }
                        if (event.type == KeyEventType.KeyDown) nudge(by)
                        true
                    }
                    .focusable()
                    .clearAndSetSemantics {
                        contentDescription = title
                        if (!enabled) disabled()
                        stateDescription = spoken
                        val steps = (((range.endInclusive - range.start) / swipe).roundToInt() - 1).coerceAtLeast(0)
                        progressBarRangeInfo = ProgressBarRangeInfo(current.coerceIn(range).toFloat(), range.start.toFloat()..range.endInclusive.toFloat(), steps)
                        setProgress { if (enabled) adjust(it.toDouble()); enabled }
                        customActions = listOf(
                            CustomAccessibilityAction(increase) { adjust(current + swipe); true },
                            CustomAccessibilityAction(decrease) { adjust(current - swipe); true },
                        )
                    },
            ) {
                // Tick labels are a guide inside a fixed-height ruler; the number above scales fully.
                CompositionLocalProvider(LocalDensity provides Density(density.density, min(density.fontScale, 1.3f))) {
                    val edge = (maxWidth - TickWidth) / 2
                    val onSurface = MaterialTheme.colorScheme.onSurface
                    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
                    LazyRow(
                        Modifier.fillMaxWidth().height(64.dp).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                            drawContent()
                            drawRect(Brush.horizontalGradient(0f to Color.Transparent, 0.2f to Color.Black, 0.8f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
                        },
                        state = state, userScrollEnabled = enabled, contentPadding = PaddingValues(horizontal = edge), flingBehavior = rememberSnapFlingBehavior(state),
                    ) {
                        items(count) { i ->
                            val isMajor = i % major == 0
                            val isHalf = major % 2 == 0 && i % (major / 2) == 0
                            Box(Modifier.width(TickWidth).height(64.dp), contentAlignment = Alignment.TopCenter) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Box(Modifier.width(if (isMajor) 2.dp else 1.5.dp).height(if (isMajor) 32.dp else if (isHalf) 22.dp else 14.dp)
                                        .background(onSurface.copy(alpha = if (isMajor) 0.8f else if (isHalf) 0.45f else 0.25f)))
                                    if (isMajor) Text(formatted?.invoke(valueAt(i)) ?: write(valueAt(i)).removeSuffix(".0"), Modifier.wrapContentWidth(unbounded = true),
                                        style = MaterialTheme.typography.bodySmall, color = secondary, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                    Box(Modifier.align(Alignment.TopCenter).width(3.dp).height(40.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                }
            }
        }
    }
}

private val TickWidth = 10.dp

@Composable
private fun Readout(title: String, text: String, onTextChange: (String) -> Unit, fixed: String?, unit: String, placeholder: Double, step: Double, tag: String, enabled: Boolean, decimal: Boolean) {
    // Scales with the system font size up to 1.5x, so the largest settings still fit beside the unit.
    val fontScale = LocalDensity.current.fontScale
    // Start-aligned on purpose: a one-line field lays text out in unbounded width, where end alignment hides an untouched value.
    val numberStyle = MaterialTheme.typography.displayLarge.copy(
        fontSize = (56 * min(fontScale, 1.5f) / fontScale).sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum",
        color = MaterialTheme.colorScheme.onSurface,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.Bottom) {
        if (fixed != null) Text(fixed, style = numberStyle, maxLines = 1)
        else {
            var field by remember { mutableStateOf(TextFieldValue(text)) }
            LaunchedEffect(text) { if (field.text != text) field = TextFieldValue(text, TextRange(text.length)) }
            // The text keeps its "." for the model; the language's own decimal sign takes its place on screen.
            val point = DecimalFormatSymbols.getInstance(LocalResources.current.locale).decimalSeparator
            val decimalSign = remember(point) { VisualTransformation { TransformedText(AnnotatedString(it.text.replace('.', point)), OffsetMapping.Identity) } }
            var focused by remember { mutableStateOf(false) }
            // Selecting the whole number on focus lets typing replace it, like a scale's display. A frame later, because
            // the tap that focuses the field puts the cursor under the finger right after.
            LaunchedEffect(focused) {
                if (!focused) return@LaunchedEffect
                withFrameNanos {}
                field = field.copy(selection = TextRange(0, field.text.length))
            }
            BasicTextField(
                field, { value ->
                    val typed = value.text.filter { it.isDigit() || (decimal && (it == '.' || it == ',')) }.take(7)
                    field = value.copy(text = typed)
                    if (typed != text) onTextChange(typed)
                },
                Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp).width(IntrinsicSize.Min).testTag(tag)
                    .semantics { contentDescription = "$title, $unit".trimEnd(',', ' ') }
                    .onFocusChanged { focused = it.isFocused },
                enabled = enabled, singleLine = true, textStyle = numberStyle, visualTransformation = decimalSign,
                keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterEnd) {
                        if (text.isEmpty()) Text(placeholder.let { if (step < 1) String.format(Locale.ROOT, "%.1f", it) else it.roundToInt().toString() }.removeSuffix(".0").replace('.', point),
                            style = numberStyle.copy(color = MaterialTheme.colorScheme.onSurfaceVariant))
                        inner()
                    }
                },
            )
        }
        if (unit.isNotEmpty()) Text(unit, Modifier.padding(start = 6.dp, bottom = 10.dp), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
