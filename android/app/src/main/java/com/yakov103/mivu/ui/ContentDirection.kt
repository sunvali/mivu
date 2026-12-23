package com.yakov103.mivu.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection

// Port of ios/Mivu/Design/TextDirection.swift.

/**
 * The direction text carries by itself: that of the script with more letters, so "KitKat שוקולד" reads right to left; a tie
 * goes right to left. Null when the text has no letters.
 */
internal fun contentDirection(text: CharSequence): TextDirection? {
    val letters = text.codePoints().filter(Character::isAlphabetic).toArray()
    if (letters.isEmpty()) return null
    // Hebrew, Arabic, Syriac, Thaana, NKo and their presentation forms.
    val right = letters.count { it in 0x0590..0x08FF || it in 0xFB1D..0xFDFF || it in 0xFE70..0xFEFF }
    return if (right * 2 >= letters.size) TextDirection.Rtl else TextDirection.Ltr
}

/** Lays out what a person or Pip wrote, [text], by its own content, whatever language the app shows. */
internal fun TextStyle.directedBy(text: CharSequence): TextStyle = contentDirection(text)?.let { copy(textDirection = it) } ?: this

/** The style of a field a person writes sentences in: it reads in the direction of what they type. */
@Composable
internal fun typedTextStyle(): TextStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content)

/** How far to turn the down arrow of something closed so it points onward: right, or left in a right-to-left language. */
@Composable
internal fun closedArrow(): Float = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 90f else -90f
