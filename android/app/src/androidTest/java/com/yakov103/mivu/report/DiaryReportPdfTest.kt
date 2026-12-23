package com.yakov103.mivu.report

import android.content.res.Configuration
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.yakov103.mivu.diary.DayCompleteness
import com.yakov103.mivu.diary.DiaryMeal
import com.yakov103.mivu.diary.DiaryProfile
import com.yakov103.mivu.diary.DiarySnapshot
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.NutritionProvenance
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.TrackingDay
import com.yakov103.mivu.diary.WeightEntry
import java.io.File
import java.time.Instant
import java.util.Locale
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Synthetic diaries, parsed back with the platform renderer. */
class DiaryReportPdfTest {
    private val folder = File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "report-test")

    private fun pageCount(file: File) = PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
        renderer.openPage(0).close()
        renderer.pageCount
    }

    @Test fun pdfHasPageCountFooterAndOpens() {
        val profile = DiaryProfile(UUID.randomUUID(), "Sample", "en", "UTC", "")
        val days = (1..20).map { TrackingDay(UUID.randomUUID(), "2026-10-%02d".format(it), "UTC", Instant.parse("2026-10-%02dT06:00:00Z".format(it)), DayCompleteness.complete) }
        val meals = days.flatMap { day ->
            (0 until 4).map { n ->
                DiaryMeal(UUID.randomUUID(), day.id, day.startAt, day.startAt.plusSeconds(3600L * (n + 1)), 1, items = listOf(
                    FoodItem(UUID.randomUUID(), "Sample meal $n", 1.0, "serving", NutritionValues(450.0, 50.0, 30.0, 15.0), NutritionProvenance.user, "", false, emptyMap()),
                ), photos = emptyList(), submissions = emptyList())
            }
        }
        val weights = days.mapIndexed { index, day -> WeightEntry(UUID.randomUUID(), day.id, day.startAt, 74.0 - index * 0.1, "kg") }
        val report = DiaryReport(InstrumentationRegistry.getInstrumentation().targetContext.resources, DiarySnapshot(1, 1, profile, days, meals, weights, deletedMealIDs = emptyList()), null, null)
        val file = report.write(DiaryReport.Format.PDF, folder).single()
        assertEquals("Mivu report 2026-10-01 to 2026-10-20.pdf", file.name)
        // 80 meal rows overflow one meal page: the summary plus at least two meal pages.
        assertTrue(pageCount(file) >= 3)
        folder.deleteRecursively()
    }

    @Test fun hebrewStartsAtTheRightEdge() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        /** The horizontal ink of the title block, as shares of the page. */
        fun title(tag: String): ClosedFloatingPointRange<Float> {
            val resources = context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }).resources
            val profile = DiaryProfile(UUID.randomUUID(), "Sample", "en", "UTC", "")
            val file = DiaryReport(resources, DiarySnapshot(1, 1, profile, emptyList(), emptyList(), emptyList(), deletedMealIDs = emptyList()), null, null)
                .write(DiaryReport.Format.PDF, folder).single()
            val page = createBitmap(595, 842).apply { eraseColor(Color.WHITE) }
            PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                renderer.openPage(0).use { it.render(page, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT) }
            }
            folder.deleteRecursively()
            val ink = (0 until 595).filter { x -> (44 until 86).any { y -> Color.luminance(page.getPixel(x, y)) < 0.5f } }
            return ink.first() / 595f..ink.last() / 595f
        }
        assertTrue("${title("en-US")}", title("en-US").let { it.start < 0.08f && it.endInclusive < 0.6f })
        assertTrue("${title("he-IL")}", title("he-IL").let { it.start > 0.4f && it.endInclusive > 0.92f })
    }

    @Test fun emptyRangeStillMakesAReport() {
        val profile = DiaryProfile(UUID.randomUUID(), "Sample", "en", "UTC", "")
        val report = DiaryReport(InstrumentationRegistry.getInstrumentation().targetContext.resources, DiarySnapshot(1, 1, profile, emptyList(), emptyList(), emptyList(), deletedMealIDs = emptyList()), null, null)
        val file = report.write(DiaryReport.Format.PDF, folder).single()
        assertEquals("Mivu report empty.pdf", file.name)
        assertEquals(2, pageCount(file))
        folder.deleteRecursively()
    }
}
