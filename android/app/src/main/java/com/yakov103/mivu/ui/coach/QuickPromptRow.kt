package com.yakov103.mivu.ui.coach

import com.yakov103.mivu.locale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.R
import com.yakov103.mivu.ui.today.tabular
import java.text.NumberFormat
import java.util.UUID

// Port of the iOS quick-prompt row (ios/Mivu/Coach/CoachView.swift quickPromptRow, quickPromptChip, suggestionsToggle).

@Composable
internal fun QuickPromptRow(offer: (@Composable () -> Unit)?, prompts: List<QuickPrompt>, onCollapse: () -> Unit, onUse: (QuickPrompt) -> Unit, onHide: (QuickPrompt) -> Unit,
    mealPhoto: suspend (UUID, UUID) -> ByteArray?) {
    val scroll = rememberScrollState()
    Row(verticalAlignment = Alignment.CenterVertically) {
        SuggestionsToggle(collapsed = false, onCollapse)
        Row(
            // Only a row with more to scroll fades at its end, so it reads as more; chips that fit stay whole.
            Modifier.weight(1f).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                drawContent()
                if (scroll.canScrollForward) {
                    val edge = 48.dp.toPx() / size.width
                    drawRect(if (layoutDirection == LayoutDirection.Ltr) Brush.horizontalGradient(1 - edge to Color.Black, 1f to Color.Transparent)
                        else Brush.horizontalGradient(0f to Color.Transparent, edge to Color.Black), blendMode = BlendMode.DstIn)
                }
            }.horizontalScroll(scroll).testTag("coachQuickPrompts"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { offer?.invoke(); prompts.forEach { prompt -> PromptChip(prompt, { onUse(prompt) }, { onHide(prompt) }, mealPhoto) } }
    }
}

/** A bare glyph, so it reads as a control rather than another chip. */
@Composable
internal fun SuggestionsToggle(collapsed: Boolean, onToggle: () -> Unit) = IconButton(onToggle, Modifier.size(48.dp).testTag("coachSuggestionsToggle")) {
    Icon(painterResource(R.drawable.ic_expand_more), stringResource(if (collapsed) R.string.suggestions_show else R.string.suggestions_hide),
        Modifier.size(22.dp).rotate(if (collapsed) 180f else 0f), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Pip's offer beside what he noticed; it asks right away. */
@Composable
internal fun PipOfferChip(title: String, onSend: () -> Unit) {
    val touches = remember { MutableInteractionSource() }
    Box(Modifier.heightIn(min = 48.dp).clickable(touches, indication = null, role = Role.Button,
        onClickLabel = stringResource(R.string.pip_offer_action), onClick = onSend).testTag("coachPipOffer"), contentAlignment = Alignment.Center) {
        Capsule(tinted = true, touches, start = 12.dp, end = 8.dp) { Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1); SendDisc() }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PromptChip(prompt: QuickPrompt, onUse: () -> Unit, onHide: () -> Unit, mealPhoto: suspend (UUID, UUID) -> ByteArray?) {
    val colors = MaterialTheme.colorScheme
    val title = stringResource(prompt.title)
    val resources = LocalResources.current
    val kcal = prompt.kcal?.let { NumberFormat.getIntegerInstance(resources.locale).format(it) }
    val spoken = if (kcal == null) title else stringResource(R.string.prompt_spoken_calories, title, kcal)
    val touches = remember { MutableInteractionSource() }
    var menu by remember { mutableStateOf(false) }
    Box(
        Modifier.heightIn(min = 48.dp).combinedClickable(touches, indication = null, role = Role.Button,
            onClickLabel = stringResource(when {
                prompt.sends -> R.string.pip_offer_action
                prompt.action is QuickPrompt.Action.Camera -> R.string.prompt_hint_camera
                else -> R.string.prompt_hint_fill
            }),
            onLongClickLabel = stringResource(R.string.suggestion_hide), onLongClick = { menu = true }, onClick = onUse)
            .semantics { contentDescription = spoken }.testTag("coachQuickPrompt-${prompt.id}"),
        contentAlignment = Alignment.Center,
    ) {
        Capsule(tinted = kcal != null, touches, start = if (kcal != null) 4.dp else if (prompt.sends) 12.dp else 10.dp,
            end = if (prompt.sends) 8.dp else 12.dp, Modifier.clearAndSetSemantics {}) {
            (prompt.action as? QuickPrompt.Action.Relog)?.meal?.let { meal ->
                val photo = meal.photos.firstOrNull()
                Box(Modifier.clip(CircleShape)) { CoachPhoto(photo?.id, 28.dp) { photo?.let { mealPhoto(meal.id, it.id) } } }
            }
            // A question's arrow disc already marks it, so only fill chips lead with a symbol.
            prompt.icon?.let { Icon(painterResource(it), null, Modifier.size(18.dp), tint = colors.primary) }
            Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            kcal?.let { Text(it, style = MaterialTheme.typography.bodySmall.tabular(), color = colors.onSurfaceVariant, maxLines = 1) }
            if (prompt.sends) SendDisc()
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text(stringResource(R.string.suggestion_hide)) }, { menu = false; onHide() }, Modifier.heightIn(min = 48.dp))
        }
    }
}

/** The chip's visible shape: smaller than its 48 dp target, so the ripple stays on it. */
@Composable
private fun Capsule(tinted: Boolean, touches: MutableInteractionSource, start: Dp, end: Dp, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
        Row(
            modifier.clip(CircleShape).background(if (tinted) colors.primary.copy(alpha = 0.12f).compositeOver(colors.surface) else colors.surface)
                .then(if (tinted) Modifier else Modifier.border(1.dp, colors.outlineVariant.copy(alpha = 0.6f), CircleShape))
                .indication(touches, ripple()).heightIn(min = 36.dp).padding(start = start, end = end),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), content = content,
        )
    }
}

/** Echoes the Send button: this chip asks right away. */
@Composable
private fun SendDisc() = Icon(painterResource(R.drawable.ic_arrow_upward), null,
    Modifier.size(20.dp).background(MaterialTheme.colorScheme.primary, CircleShape).padding(4.dp), tint = MaterialTheme.colorScheme.onPrimary)
