package com.yakov103.mivu.ui.coach

import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import com.yakov103.mivu.diary.DiaryRepository

/** The quick-prompt choices kept on this phone (iOS `coachSuggestions*` and `coachHiddenSuggestions`). */
class CoachPreferences(private val prefs: SharedPreferences) {
    var suggestionsEnabled by mutableStateOf(prefs.getBoolean(ENABLED, true))
        private set
    var suggestionsCollapsed by mutableStateOf(prefs.getBoolean(COLLAPSED, false))
        private set
    /** Chip IDs the person hid by long press. */
    var hidden by mutableStateOf(prefs.getString(HIDDEN, null).orEmpty().split(",").filter { it.isNotEmpty() }.toSet())
        private set

    /** Turning suggestions back on brings back every chip the person hid or collapsed. */
    fun enableSuggestions(on: Boolean) {
        suggestionsEnabled = on
        if (on) { hidden = emptySet(); suggestionsCollapsed = false }
        prefs.edit { putBoolean(ENABLED, on); if (on) { remove(HIDDEN); remove(COLLAPSED) } }
    }

    fun collapseSuggestions(on: Boolean) {
        suggestionsCollapsed = on
        prefs.edit { putBoolean(COLLAPSED, on) }
    }

    fun hide(id: String) {
        hidden += id
        prefs.edit { putString(HIDDEN, hidden.joinToString(",")) }
    }

    private companion object {
        const val ENABLED = "coachSuggestionsEnabled"
        const val COLLAPSED = "coachSuggestionsCollapsed"
        const val HIDDEN = "coachHiddenSuggestions"
    }
}

@Composable
fun rememberCoachPreferences(): CoachPreferences {
    val context = LocalContext.current
    return remember(context) { CoachPreferences(DiaryRepository.preferences(context)) }
}

/**
 * "Swipe right to reply." for one visit to Coach (iOS `coachReplyTipLeft`): the swipe has no visible control, so Pip names it
 * on the first three visits, and never again once the person has replied by swipe or menu.
 */
class ReplyTip(private val prefs: SharedPreferences) {
    var showing by mutableStateOf(false)
        private set
    private var offered = false

    /** Pip is free to say it; a visit offers it once. */
    fun offer() {
        if (offered || prefs.getInt(LEFT, 3) <= 0) return
        offered = true
        showing = true
    }

    /** It was on screen long enough to read, so this visit counts. */
    fun seen() = prefs.edit { putInt(LEFT, prefs.getInt(LEFT, 3) - 1) }

    fun end() { showing = false }

    fun replied() {
        offered = true
        showing = false
        prefs.edit { putInt(LEFT, 0) }
    }

    private companion object { const val LEFT = "coachReplyTipLeft" }
}

@Composable
internal fun rememberReplyTip(): ReplyTip {
    val context = LocalContext.current
    return remember(context) { ReplyTip(DiaryRepository.preferences(context)) }
}
