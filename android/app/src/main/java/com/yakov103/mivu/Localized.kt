package com.yakov103.mivu

import android.content.res.Resources
import java.util.Locale

/**
 * The language the app shows, with the phone's region: numbers and dates follow the words around them, so a phone in a
 * language Mivu does not ship reads English throughout.
 */
val Resources.locale: Locale
    get() {
        val shown = Locale.forLanguageTag(getString(R.string.app_language)).let { shown -> Locale.getDefault().takeIf { it.language == shown.language } ?: shown }
        if (shown.country.isNotEmpty()) return shown
        // A language picked for Mivu alone has no region; the phone's own languages follow it in the list.
        val phone = configuration.locales
        val region = (0 until phone.size()).firstNotNullOfOrNull { phone[it].country.ifEmpty { null } } ?: return shown
        return Locale.Builder().setLocale(shown).setRegion(region).build()
    }
