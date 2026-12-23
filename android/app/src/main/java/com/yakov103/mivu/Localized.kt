package com.yakov103.mivu

import android.content.res.Resources
import java.util.Locale

/**
 * The language the app shows, with the phone's region: numbers and dates follow the words around them, so a phone in a
 * language Mivu does not ship reads English throughout.
 */
val Resources.locale: Locale
    get() = Locale.forLanguageTag(getString(R.string.app_language)).let { shown -> Locale.getDefault().takeIf { it.language == shown.language } ?: shown }
