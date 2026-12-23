package com.yakov103.mivu

import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yakov103.mivu.coach.CoachEngine
import com.yakov103.mivu.diary.shownUnit
import java.time.DayOfWeek
import java.time.temporal.WeekFields
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** What the phone's languages, or one picked for Mivu alone, mean for words, numbers and the week. */
@RunWith(AndroidJUnit4::class)
class AppLanguageTest {
    private fun phone(languages: String): Resources = InstrumentationRegistry.getInstrumentation().targetContext.let { context ->
        context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocales(LocaleList.forLanguageTags(languages)) }).resources
    }

    @Test fun aLanguagePickedForMivuKeepsThePhonesRegion() {
        val resources = phone("he,en-IL")
        assertEquals("IL", resources.locale.country)
        assertEquals("Hebrew", CoachEngine.appLanguage(resources))
        assertEquals(DayOfWeek.SUNDAY, WeekFields.of(resources.locale).firstDayOfWeek)
    }

    @Test fun aLanguageMivuDoesNotShipReadsEnglish() {
        assertEquals("English", CoachEngine.appLanguage(phone("fr-FR")))
    }

    @Test fun hebrewPluralsAgreeWithTheNumber() {
        val resources = phone("he-IL")
        assertEquals(3, listOf(1, 2, 5).map { resources.getQuantityString(R.plurals.coach_photos, it, it) }.toSet().size)
    }

    @Test fun aSavedUnitAgreesWithItsNumber() {
        assertEquals(listOf("יחידה", "יחידות"), listOf(1.0, 2.0).map { phone("he-IL").shownUnit("piece", it) })
        assertEquals(listOf("porción", "porciones"), listOf(0.5, 1.5).map { phone("es-MX").shownUnit("servings", it) })
        assertEquals("piece", phone("en-US").shownUnit("piece", 2.0))
    }

    @Test fun russianPluralsAgreeWithTheNumber() {
        val resources = phone("ru-RU")
        val (one, few, many) = listOf(1, 3, 5).map { resources.getQuantityString(R.plurals.pip_notice_half_logged, it, it).filterNot(Char::isDigit) }
        assertEquals(listOf(one, few, many), listOf(21, 22, 11).map { resources.getQuantityString(R.plurals.pip_notice_half_logged, it, it).filterNot(Char::isDigit) })
        assertEquals(3, setOf(one, few, many).size)
    }

    @Test fun aSignStaysBesideItsFigureInHebrew() {
        assertEquals("\u2066~1,360\u2069", phone("he-IL").getString(R.string.signed_figure, "~1,360"))
        assertEquals("~1,360", phone("en-US").getString(R.string.signed_figure, "~1,360"))
    }
}
