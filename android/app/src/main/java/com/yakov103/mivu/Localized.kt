package com.yakov103.mivu

import android.content.res.Resources
import androidx.annotation.StringRes
import java.time.LocalDate
import java.time.format.DateTimeFormatter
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

/** A stored local date ("2026-10-24") the way the shown language writes it, or the stored label when it does not parse. */
fun Resources.date(localDate: String, @StringRes pattern: Int = R.string.date_month_day_year): String = runCatching {
    LocalDate.parse(localDate).format(DateTimeFormatter.ofPattern(getString(pattern), locale))
}.getOrDefault(localDate)
