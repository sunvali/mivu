package com.yakov103.mivu.ui.coach

import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import com.yakov103.mivu.locale
import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.CoachReply
import com.yakov103.mivu.ui.directedBy
import com.yakov103.mivu.ui.today.isLargeText
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID

// Port of ios/Mivu/Coach/CoachReplyQuote.swift and the Diary "Ask Pip" handoffs (HistoryView.askPipAction,
// MealDetailView.askPip).

/** What a Diary or meal screen asks Pip about; MivuApp turns it into the composer's quote and draft. */
sealed interface AskPip {
    /** A Diary date; [dayID] is null when the date has no recorded day, so only a draft names it. */
    data class Day(val dayID: UUID?, val localDate: String) : AskPip
    data class Meal(val mealID: UUID, val title: String) : AskPip
    data class Food(val mealID: UUID, val itemID: UUID, val name: String, val dayLocalDate: String?) : AskPip
    /** A workout, quoted as iOS `workoutPrompt` ("Strength · 45 min · Fri, Oct 23"). */
    data class Workout(val workoutID: UUID, val excerpt: String) : AskPip
    /** A weigh-in, quoted as iOS `weightPrompt` ("Weight · 72.5 kg · Fri, Oct 23"). */
    data class Weight(val weightID: UUID, val excerpt: String) : AskPip

    /** The quote (null for a date without a day) and the unsent message the composer starts with. */
    fun handoff(resources: Resources): Pair<CoachReply?, String?> {
        fun format(date: String, @StringRes pattern: Int) = runCatching {
            LocalDate.parse(date).format(DateTimeFormatter.ofPattern(resources.getString(pattern), resources.locale))
        }.getOrDefault(date)
        return when (this) {
            is Day -> format(localDate, R.string.coach_date_weekday_full).let { day ->
                if (dayID == null) null to resources.getString(R.string.coach_for_day_fill, day)
                else CoachReply(CoachReply.Target.Day(dayID), day.take(280)) to null
            }
            is Meal -> CoachReply(CoachReply.Target.Meal(mealID), title.ifBlank { resources.getString(R.string.meal) }.take(280)) to null
            is Food -> CoachReply(CoachReply.Target.Item(mealID, itemID), name.take(280)) to
                (dayLocalDate?.let { resources.getString(R.string.coach_about_food_day_fill, name, format(it, R.string.date_weekday_day_month)) }
                    ?: resources.getString(R.string.coach_about_food_fill, name))
            is Workout -> CoachReply(CoachReply.Target.Workout(workoutID), excerpt.take(280)) to null
            is Weight -> CoachReply(CoachReply.Target.Weight(weightID), excerpt.take(280)) to null
        }
    }
}

/** Who wrote the quoted content, as the person reads it. */
@get:StringRes
val CoachReply.author: Int get() = when (val t = target) {
    is CoachReply.Target.Message -> if (t.fromPip) R.string.coach_author_pip else R.string.coach_author_you
    is CoachReply.Target.Meal, is CoachReply.Target.Item, is CoachReply.Target.Day -> R.string.diary
    is CoachReply.Target.Weight, is CoachReply.Target.Workout -> R.string.progress
}

@get:StringRes
val CoachReply.composerTitle: Int get() = when (val t = target) {
    is CoachReply.Target.Message -> if (t.fromPip) R.string.coach_replying_pip else R.string.coach_replying_you
    is CoachReply.Target.Meal, is CoachReply.Target.Item, is CoachReply.Target.Day -> R.string.coach_from_diary
    is CoachReply.Target.Weight, is CoachReply.Target.Workout -> R.string.coach_from_progress
}

/** TalkBack's reading of a quote. */
@Composable
private fun spoken(reply: CoachReply): String {
    val target = reply.target
    return if (target is CoachReply.Target.Message && !target.fromPip) stringResource(R.string.coach_reply_to_you, reply.excerpt)
        else stringResource(R.string.coach_reply_to, stringResource(reply.author), reply.excerpt)
}

/** The quote at the top of the composer field: an accent rule, title and one-line excerpt, with a 48 dp Cancel reply. */
@Composable
fun CoachReplyBar(reply: CoachReply, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val label = spoken(reply)
    Row(
        modifier.padding(start = 6.dp, end = 2.dp, top = 6.dp).background(accent.copy(alpha = 0.07f), RoundedCornerShape(18.dp))
            .padding(start = 10.dp).height(IntrinsicSize.Min).testTag("coachReplyBar"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.padding(vertical = 8.dp).width(3.dp).fillMaxHeight().background(accent, CircleShape))
        Column(
            Modifier.weight(1f).padding(start = 8.dp, top = 6.dp, bottom = 6.dp).semantics(mergeDescendants = true) {
                contentDescription = label
            },
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(stringResource(reply.composerTitle), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = accent)
            // One line, two at large text sizes.
            Text(reply.excerpt, style = MaterialTheme.typography.bodySmall.directedBy(reply.excerpt), color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (isLargeText()) 2 else 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onCancel, Modifier.size(48.dp)) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.coach_cancel_reply), Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * The quote inside a sent message (iOS `CoachReplyQuote(inMessage: true)`): a white rule, the author and a two-line excerpt
 * on 14% black. [onOpen] shows the original; null leaves it a plain quote (a weight has no record to open yet).
 */
@Composable
fun CoachSentQuote(reply: CoachReply, onOpen: (() -> Unit)?) {
    val label = spoken(reply)
    val original = stringResource(R.string.coach_shows_original)
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.14f))
            .clearAndSetSemantics {
                contentDescription = label
                if (onOpen != null) { role = Role.Button; onClick(original) { onOpen(); true } }
            }
            .then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier)
            .heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 7.dp).height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.7f), CircleShape))
        Column(Modifier.padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(stringResource(reply.author), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Color.White)
            Text(reply.excerpt, style = MaterialTheme.typography.bodySmall.directedBy(reply.excerpt), color = Color.White.copy(alpha = 0.8f),
                maxLines = if (isLargeText()) 3 else 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
