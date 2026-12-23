package com.yakov103.mivu.quick

import android.content.Context
import android.content.Intent
import com.yakov103.mivu.MainActivity
import com.yakov103.mivu.MivuApplication
import com.yakov103.mivu.coach.CoachReplyNotification
import com.yakov103.mivu.coach.MealNotification
import java.util.UUID

/**
 * iOS `QuickLogRequest`: the one intent shape that launcher shortcuts, the Snap It tile and widgets open the app with.
 * It only chooses a screen; it never captures anything by itself.
 */
enum class QuickAction(val action: String) {
    SnapIt("com.yakov103.mivu.action.SNAP_IT"),
    OpenCoach("com.yakov103.mivu.action.OPEN_COACH"),
    Today("com.yakov103.mivu.action.TODAY"),
    /** A Coach reply notification: iOS only selects the Coach tab, without focusing the composer. */
    CoachReply("com.yakov103.mivu.action.COACH_REPLY"),
    /** A meal notification: opens that meal over Today. */
    Meal("com.yakov103.mivu.action.MEAL");

    companion object {
        /** The action alone decides which screen opens, as any app can start the exported activity. */
        fun from(intent: Intent?): QuickAction? = intent?.action?.let { action -> entries.firstOrNull { it.action == action } }
    }
}

fun quickIntent(context: Context, action: QuickAction): Intent = Intent(action.action).setClass(context, MainActivity::class.java)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

/**
 * Publishes a quick action for the shell, which consumes it once a diary is ready; any other intent changes nothing. Open Coach
 * carrying a reply notification's turn only selects Coach; the extra is never trusted beyond that. A meal's ID is read only as
 * a UUID, and an unknown one shows "Meal unavailable".
 */
fun MivuApplication.receive(intent: Intent?) {
    val action = QuickAction.from(intent) ?: return
    val reply = action == QuickAction.OpenCoach && runCatching { intent!!.hasExtra(CoachReplyNotification.TURN) }.getOrDefault(false)
    if (action == QuickAction.Meal) openedMeal = runCatching { UUID.fromString(intent!!.getStringExtra(MealNotification.MEAL)) }.getOrNull()
    quickRequest.value = if (reply) QuickAction.CoachReply else action
}
