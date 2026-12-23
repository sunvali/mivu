package com.yakov103.mivu.coach

import android.content.res.Resources
import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.CoachTurn
import com.yakov103.mivu.diary.CoachTurnState
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.quick.QuickAction
import com.yakov103.mivu.quick.quickIntent
import com.yakov103.mivu.ui.coach.coachReplyText
import java.text.BreakIterator
import java.util.UUID

/**
 * iOS `CoachReplyNotification`: the Coach's answer to a shared message, posted once the background run finishes. Like iOS, it
 * is not shown while Mivu is on screen, where the Coach tab already shows the reply.
 */
object CoachReplyNotification {
    const val TURN = "coachTurnID"
    const val ASKED = "coachNotificationsAsked"
    internal const val CHANNEL = "coach"

    /** Null while the turn is still running, and for turns that saved a meal: the meal notification covers those. */
    fun text(resources: Resources, turn: CoachTurn): Pair<String, String>? {
        if (turn.pendingMealID != null) return null
        val title = resources.getString(R.string.coach_title)
        return when (turn.state) {
            CoachTurnState.captured, CoachTurnState.analyzing -> null
            CoachTurnState.completed -> coachReplyText(turn.assistantText ?: "").text.trim().takeIf { it.isNotEmpty() }?.let { title to cut(it) }
            CoachTurnState.needsClarification -> title to resources.getString(R.string.coach_needs_answer)
            CoachTurnState.needsRetry, CoachTurnState.waitingForNetwork, CoachTurnState.waitingForConnection -> title to resources.getString(R.string.coach_notification_saved)
        }
    }

    /** iOS `prefix(179) + "…"` beyond 180 characters, counted as user-perceived characters (a flag or ZWJ family is one). */
    private fun cut(reply: String): String {
        val breaks = BreakIterator.getCharacterInstance().apply { setText(reply) }
        val end = breaks.next(179)
        return if (end == BreakIterator.DONE || breaks.next(2) == BreakIterator.DONE) reply else reply.substring(0, end) + "…"
    }

    fun post(context: Context, turn: CoachTurn) {
        text(context.resources, turn)?.let { add(context, "coach-reply-${turn.id}", it.first, it.second, open(context, turn.id)) }
    }

    /** Tagged like the reply, so a reply that still arrives replaces this one. */
    fun postSaved(context: Context, turnID: UUID) = add(context, "coach-reply-$turnID", context.getString(R.string.coach_title),
        context.getString(R.string.coach_notification_saved), open(context, turnID))

    /** Opens Coach at the latest exchange, as iOS sets openCoach; the turn ID rides along as iOS userInfo does. */
    internal fun open(context: Context, turnID: UUID): PendingIntent = PendingIntent.getActivity(context, 0,
        quickIntent(context, QuickAction.OpenCoach).putExtra(TURN, turnID.toString()), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /**
     * True once, the first time a finished reply could be announced and the person was not asked yet (iOS
     * `requestPermissionIfNeeded`); a denial is never asked again.
     */
    fun shouldAskPermission(context: Context): Boolean {
        val prefs = DiaryRepository.preferences(context)
        if (Build.VERSION.SDK_INT < 33 || prefs.getBoolean(ASKED, false) ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return false
        prefs.edit().putBoolean(ASKED, true).apply()
        return true
    }

    /** Posts on the Coach channel; a later one with the same [tag] replaces it. */
    internal fun add(context: Context, tag: String, title: String, body: String, open: PendingIntent) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT).setName(context.getString(R.string.coach_replies_channel)).build())
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_pip)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(tag, 0, notification)
    }
}
