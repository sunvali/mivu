package com.yakov103.mivu.coach

import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.SubmissionState
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Synthetic facts only; ports CoachReplyCheck.swift. */
class CoachReplyCheckTest {
    private val turnID = UUID.randomUUID()
    private fun receipt(kcal: Double, state: SubmissionState = SubmissionState.saved) = CoachCommittedReceipt(
        "$turnID/food/2026-10-24", turnID, mealID = UUID.randomUUID(), committedRevision = 1, submissionState = state,
        items = listOf(CoachCommittedItem(UUID.randomUUID(), "Synthetic soup", 1.0, "bowl", NutritionValues(kcal = kcal)),
            CoachCommittedItem(UUID.randomUUID(), "Synthetic bread", 2.0, "slice", NutritionValues(kcal = 120.0))))

    @Test fun replyCheckRejectsUngroundedNumbers() {
        val receipts = listOf(receipt(335.0))
        val id = "12345678-1234-4123-8123-123456789012"
        val allowed = CoachReplyCheck.allowedNumbers(listOf("""{"daily":{"kcal":1,234.5},"id":"$id"}""", "target 2000"), receipts)
        assertFalse(CoachReplyCheck.passes("That meal is about **470** kcal.", allowed, receipts))
        assertFalse(CoachReplyCheck.passes("You have 812 kcal left.", allowed, receipts))
        // Fragments of an ID never ground a number.
        assertFalse(CoachReplyCheck.passes("About 12345678 kcal, 4123 g.", allowed, receipts))
        assertFalse(CoachReplyCheck.passes("  ", allowed, receipts))
        // A review-first estimate may not be described as saved.
        val review = listOf(receipt(335.0, SubmissionState.awaitingReview))
        assertFalse(CoachReplyCheck.passes("I saved your soup.", CoachReplyCheck.allowedNumbers(emptyList(), review), review))
    }

    @Test fun groundedReplyPasses() {
        val receipts = listOf(receipt(335.0))
        val allowed = CoachReplyCheck.allowedNumbers(listOf("Today 1,234.5 of 2000 kcal, down -0.4 kg on 2026-10-24"), receipts)
        // Meal total 455 rounds to 460; item and source values, their rounding and sign-free magnitudes are allowed.
        assertTrue(CoachReplyCheck.passes("That meal is about **460** kcal; you are at 1,235 of 2,000 kcal.", allowed, receipts))
        assertTrue(CoachReplyCheck.passes("Down 0.4 kg, 2 slices of bread, 335 kcal soup on 2026-10-24.", allowed, receipts))
        assertTrue(CoachReplyCheck.passes("Nice work today.", allowed, receipts))
    }

    private fun review() = listOf(receipt(335.0, SubmissionState.awaitingReview))
    private fun general(prose: String, allowedSource: String, receipts: List<CoachCommittedReceipt> = emptyList(), claimsSave: Boolean = false) =
        CoachReplyCheck.passes(prose, CoachReplyCheck.allowedNumbers(listOf(allowedSource), receipts), receipts, claimsSave = claimsSave, generalFacts = true)

    @Test fun hedgedGeneralFoodFactPassesOnlyWhenAllowed() {
        val prose = "Plain Greek yogurt has about 10 g protein per 100 g."
        assertTrue(general(prose, """{"kcal":500}"""))
        assertFalse(CoachReplyCheck.passes(prose, CoachReplyCheck.allowedNumbers(listOf("""{"kcal":500}"""), emptyList()), emptyList()))
    }

    @Test fun generalFactsNeedAHedgeAndCannotDescribeTheDiary() {
        val source = """{"kcal":500}"""
        assertFalse(general("Greek yogurt has 10 g protein per 100 g.", source))
        assertFalse(general("You have about 600 kcal left.", source))
        assertFalse(general("You\u2019re at about 900 kcal.", source))
        assertTrue(general("You're at **500** kcal today. A pot of Greek yogurt adds about 17 g protein.", source))
        // The comparison shape the rules teach passes; the same numbers in one sentence do not.
        assertTrue(general("The salad is about 300 kcal. That fits the 500 left today.", source))
        assertFalse(general("The salad, about 300 kcal, fits the 500 you have left.", source))
        // shortcut: only the shipped languages have a diary word list, so any other grounds every number.
        assertFalse(general("Aujourd'hui une pomme contient environ ~95 kcal.", source))
    }

    @Test fun hedgedNumbersOutsideClearlyEnglishProseStayGrounded() {
        val source = """{"kcal":500}"""
        // German, Dutch and Italian share words such as "in", "is" and "per" with English.
        assertFalse(general("Heute sind in der Schale ~3000 kcal.", source))
        assertFalse(general("Het is in de schaal ~3000 kcal per dag.", source))
        assertFalse(general("Per oggi hai ~3000 kcal in totale.", source))
        assertFalse(general("In der Schale sind ca. ~3000 kcal, \u00fcber den Tag.", source))
        assertTrue(general("Plain Greek yogurt has about 10 g protein per 100 g.", source))
    }

    @Test fun hedgedGeneralFactsPassInEveryShippedLanguage() {
        for (fact in listOf("בפרוסת פיצה יש ~285 קק״ל.", "ב-Greek yogurt יש ~10 גרם חלבון.", "Una manzana mediana tiene aproximadamente 95 kcal.",
            "El pollo a la plancha suele tener alrededor de 165 kcal.", "В яблоке примерно 95 ккал.", "Обычно в йогурте около 10 г белка.")) assertTrue(fact, general(fact, "{}"))
        for (diary in listOf("נשארו לך ~600 קק״ל היום.", "אכלת ~1800 קק״ל.", "Hoy llevas ~1800 kcal y te quedan ~200.", "Has comido aproximadamente 1800 kcal, pero el día es largo.",
            "Tienes aproximadamente 600 kcal y el margen es muy bueno.", "Сегодня у тебя осталось ~600 ккал.", "Вы набрали около 2000 ккал.", "Это примерно 300. ТВОЯ НОРМА ~2100 ккал."))
            assertFalse(diary, general(diary, "{}"))
        // An English sentence about the diary is caught inside another language too.
        assertFalse(general("זה בסדר גמור ונשמע טעים מאוד. You have ~600 left.", "{}"))
        // Neighbours of the shipped languages ground every number.
        for (other in listOf("Hoje você comeu aproximadamente 1800 kcal.", "Oggi il pollo tiene ~300 kcal.", "Днес остават около 600 ккал.", "Сьогодні ~600 ккал.", "اليوم ~600 سعرة."))
            assertFalse(other, general(other, "{}"))
    }

    @Test fun savedTurnsStayStrictEvenWithGeneralFacts() {
        val receipts = listOf(receipt(335.0))
        assertFalse(general("Dinner is about 700 kcal.", "{}", receipts))
    }

    @Test fun reviewOnlyTurnsMayUseGeneralFactsButNeverClaimALog() {
        assertTrue(general("A slice is typically about 280 kcal, fine as a treat.", "{}", review()))
        assertFalse(general("I logged it, a slice is about 280 kcal.", "{}", review()))
        assertFalse(general("It is typically about 280 kcal.", "{}", review(), claimsSave = true))
    }

    @Test fun markerIsStrippedAndReported() {
        val split = CoachReplyCheck.splitSaveClaim("Saved.\n<saved/>\n")
        assertEquals("Saved.", split.text)
        assertTrue(split.claimsSave)
        assertFalse(CoachReplyCheck.splitSaveClaim("Looks good.").claimsSave)
        assertEquals("Looks good.", CoachReplyCheck.splitSaveClaim("Looks good.").text)
        for (reply in listOf("Saved.\n<saved />", "Saved.\n<Saved/>", "Saved.\n`<saved/>`", "Saved. < saved >")) {
            val each = CoachReplyCheck.splitSaveClaim(reply)
            assertTrue(reply, each.claimsSave)
            assertEquals(reply, "Saved.", each.text)
        }
    }

    @Test fun markerOnAnAwaitingReviewMealFails() {
        val allowed = CoachReplyCheck.allowedNumbers(emptyList(), review())
        assertFalse(CoachReplyCheck.passes("Waiting for you.", allowed, review(), claimsSave = true))
        assertTrue(CoachReplyCheck.passes("Waiting for your review.", allowed, review(), claimsSave = false))
    }

    private fun numbers(text: String) = CoachReplyCheck.numbers(text).map { it?.toPlainString() }

    @Test fun commaDecimalReadsAsOneNumber() {
        assertEquals(listOf("73.5"), numbers("73,5 \u043a\u0433"))
        assertEquals(listOf("2.25"), numbers("2,25"))
        assertEquals(listOf("1240"), numbers("1,240 kcal"))
        assertEquals(listOf("1240"), numbers("1\u202F240 kcal"))
        assertEquals(listOf("1240.5"), numbers("1\u00A0240,5"))
        assertEquals(listOf("3", "4", "5"), numbers("3, 4 and 5"))
        assertEquals(listOf("1240"), numbers("1 240 kcal"))
        assertEquals(listOf("2", "300"), numbers("2 eggs, 300 g"))
    }

    @Test fun readsDigitsInAnyScript() {
        assertEquals(listOf("740"), numbers("\u0667\u0664\u0660 kcal"))
        assertEquals(listOf("740"), numbers("\u096d\u096a\u0966 kcal"))
        assertEquals(listOf("73.6"), numbers("\u0667\u0663\u066b\u0666 \u0643\u063a"))
        assertEquals(listOf("1240"), numbers("\u0661\u066c\u0662\u0664\u0660"))
    }

    @Test fun ungroundedForeignDigitsFail() {
        assertFalse(CoachReplyCheck.passes("\u0667\u0664\u0660 kcal", emptySet(), emptyList()))
        assertTrue(CoachReplyCheck.passes("\u0667\u0664\u0660 kcal", CoachReplyCheck.allowedNumbers(listOf("""{"kcal":740}"""), emptyList()), emptyList()))
    }

    @Test fun hyphenBetweenDigitsIsNotAMinus() {
        assertEquals(listOf("450", "460"), numbers("Between 450-460 kcal."))
        assertEquals(listOf("-5"), numbers("down -5 kg"))
    }
}
