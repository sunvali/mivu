package com.yakov103.mivu.ui

import androidx.compose.ui.text.style.TextDirection
import org.junit.Assert.assertEquals
import org.junit.Test

class ContentDirectionTest {
    @Test fun theScriptWithMoreLettersDecides() {
        for (text in listOf("סלט עוף", "سلطة", "200 גרם סלט", "200 g סלט", "KitKat שוקולד", "قهوة مع حليب")) assertEquals(text, TextDirection.Rtl, contentDirection(text))
        for (text in listOf("Chicken salad", "Pizza with פיצה", "Салат")) assertEquals(text, TextDirection.Ltr, contentDirection(text))
        for (text in listOf("200 🍕", "740", "")) assertEquals(text, null, contentDirection(text))
    }
}
