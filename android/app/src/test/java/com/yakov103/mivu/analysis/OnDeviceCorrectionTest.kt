package com.yakov103.mivu.analysis

import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.NutritionProvenance
import com.yakov103.mivu.diary.NutritionValues
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

/** Pure correction rules: each reading mirrors what an on-device model returns; anything unclear changes nothing. */
class OnDeviceCorrectionTest {
    private fun food(name: String, quantity: Double, unit: String, kcal: Double, carbs: Double = 10.0) = FoodItem(
        UUID.randomUUID(), name, quantity, unit, NutritionValues(kcal, carbs, 4.0, 2.0),
        NutritionProvenance.estimate, "Synthetic", false, emptyMap(),
    )

    private fun change(item: FoodItem, message: String, change: LocalFix.Change, number: Double, unit: String, among: List<FoodItem> = emptyList()) =
        runBlocking { OnDeviceCorrection.correction(item, among, message) { _, _ -> LocalFix(change, number, unit) } }

    @Test fun readsAmountsAndCalories() {
        val toast = food("Toast", 2.0, "slice", 43.0)
        val butter = food("Butter", 1.0, "tablespoon", 104.0)
        val rice = food("Rice", 200.0, "g", 260.0)
        assertEquals(FoodCorrection(kcal = 160.0), change(toast, "About the Toast from Tue 22 Dec: 2 slices of toast are about 160 kcal", LocalFix.Change.total, 2.0, "slice"))
        assertEquals(FoodCorrection(quantity = 1.0, kcal = 80.0), change(toast, "1 slice, 80 kcal", LocalFix.Change.total, 1.0, "slice"))
        assertEquals(FoodCorrection(quantity = 1.0), change(toast, "I only had one slice of toast, not two", LocalFix.Change.share, 1.0, "slice"))
        for (message in listOf("just one", "comí solo una rebanada", "съел только один кусок", "אכלתי רק פרוסה אחת", "only a slice")) {
            assertEquals(message, FoodCorrection(quantity = 1.0), change(toast, message, LocalFix.Change.total, 1.0, "slice"))
        }
        assertEquals(FoodCorrection(quantity = 3.0), change(toast, "one more slice", LocalFix.Change.more, 1.0, "slice"))
        assertEquals(FoodCorrection(quantity = 0.5), change(toast, "I had half a slice", LocalFix.Change.share, 0.5, "slice"))
        assertEquals(FoodCorrection(quantity = 100.0), change(rice, "I ate half", LocalFix.Change.share, 0.5, "g"))
        assertEquals(FoodCorrection(quantity = 150.0), change(rice, "150g", LocalFix.Change.total, 150.0, "g"))
        assertEquals(FoodCorrection(quantity = 1.0, unit = "teaspoon"), change(butter, "it was only one teaspoon", LocalFix.Change.share, 1.0, "teaspoon"))
        assertEquals(FoodCorrection(removes = true), change(toast, "delete it", LocalFix.Change.remove, 0.0, ""))
    }

    @Test fun askPipPrefixIsStrippedInEveryShippedLanguage() {
        val en = food("Toast", 2.0, "slice", 43.0)
        val he = food("טוסט", 2.0, "פרוסות", 43.0)
        val es = food("Tostada", 2.0, "rebanada", 43.0)
        val ru = food("Тост", 2.0, "кус.", 43.0)
        assertEquals(FoodCorrection(kcal = 160.0), runBlocking {
            OnDeviceCorrection.correction(en, emptyList(), "About the Toast from Tue 22 Dec: it was 160 kcal") { _, _ -> fail("asked model"); LocalFix(LocalFix.Change.unclear) }
        })
        assertEquals(FoodCorrection(kcal = 160.0), runBlocking {
            OnDeviceCorrection.correction(he, emptyList(), "לגבי טוסט (יום ג׳, 22 בדצמ׳): זה 160 קלוריות") { _, _ -> fail("asked model"); LocalFix(LocalFix.Change.unclear) }
        })
        assertEquals(FoodCorrection(kcal = 160.0), runBlocking {
            OnDeviceCorrection.correction(es, emptyList(), "Sobre Tostada (mar, 22 dic): son 160 calorías") { _, _ -> fail("asked model"); LocalFix(LocalFix.Change.unclear) }
        })
        // Russian "за" in the prefix ("за вт, 22 дек.") must not trip the per-serving check.
        assertEquals(FoodCorrection(kcal = 160.0), runBlocking {
            OnDeviceCorrection.correction(ru, emptyList(), "О продукте «Тост» за вт, 22 дек.: это 160 ккал") { _, _ -> fail("asked model"); LocalFix(LocalFix.Change.unclear) }
        })
    }

    @Test fun aCountedFoodCanBeItsOwnUnit() {
        val eggs = food("boiled eggs", 2.0, "pieces", 140.0)
        assertEquals(FoodCorrection(quantity = 3.0), change(eggs, "make it three eggs", LocalFix.Change.total, 3.0, "eggs"))
        assertEquals(FoodCorrection(quantity = 3.0), change(eggs, "one more egg", LocalFix.Change.more, 1.0, "egg"))
        assertEquals(FoodCorrection(quantity = 1.0), change(food("eggs", 2.0, "large", 140.0), "I only had 1 egg", LocalFix.Change.total, 1.0, "egg"))
        assertEquals(FoodCorrection(quantity = 1.0), change(food("ביצים", 2.0, "יחידות", 140.0), "רק ביצה אחת", LocalFix.Change.total, 1.0, "ביצה"))
        assertEquals(FoodCorrection(quantity = 1.0), change(food("яйца", 2.0, "штуки", 140.0), "только 1 яйцо", LocalFix.Change.total, 1.0, " яйцо"))
        assertNull("Not two sandwiches", change(food("egg sandwich", 1.0, "piece", 300.0), "it had 2 eggs", LocalFix.Change.total, 2.0, "eggs"))
        assertNull("Not three bags", change(food("Chips", 1.0, "bag", 150.0), "3 chips", LocalFix.Change.total, 3.0, "chips"))
        assertNull("Not one gram", change(food("Chicken", 200.0, "g", 330.0), "one chicken", LocalFix.Change.total, 1.0, "chicken"))
        assertNull("Not three chickens", change(food("Chicken", 1.0, "piece", 200.0), "with 3 chips", LocalFix.Change.total, 3.0, "chips"))
    }

    @Test fun caloriesAloneNeverAskTheModelForAnAmount() {
        val toast = food("Toast", 2.0, "slice", 43.0)
        for (message in listOf("it's about 160 kcal", "calories: 160", "change the calories to 160.", "תשנה את הקלוריות ל-160",
            "it was 160 calories", "זה 160 קלוריות", "son 160 calorías", "это 160 ккал")) {
            val result = runBlocking {
                OnDeviceCorrection.correction(toast, emptyList(), message) { _, text ->
                    fail("Asked about $text")
                    LocalFix(LocalFix.Change.total, 160.0, "slice")
                }
            }
            assertEquals(message, FoodCorrection(kcal = 160.0), result)
        }
    }

    @Test fun unclearMessagesChangeNothing() {
        val toast = food("Toast", 2.0, "slice", 43.0)
        val chicken = food("Chicken", 200.0, "g", 330.0)
        assertNull("Not 1 kcal", change(toast, "the calories are wrong, I only had 1 slice", LocalFix.Change.total, 1.0, "slice"))
        assertNull("Not 1 kcal", change(toast, "the calories are wrong it was 1 slice", LocalFix.Change.total, 1.0, "slice"))
        assertNull("Not down to one slice", change(toast, "one more slice, 240 kcal", LocalFix.Change.more, 1.0, "slice"))
        assertNull(change(toast, "why so low?", LocalFix.Change.unclear, 0.0, ""))
        assertNull(change(toast, "80 kcal per slice", LocalFix.Change.total, 1.0, "slice"))
        assertNull(change(toast, "one cup", LocalFix.Change.total, 1.0, "cup"))
        assertNull("The number is not in the message", change(toast, "it was 3", LocalFix.Change.total, 5.0, "slice"))
        assertNull(change(chicken, "it has 60 g protein", LocalFix.Change.total, 60.0, "g"))
        // Measured misreadings: another food as more of this one, and invented grams.
        assertNull(change(toast, "add cheese", LocalFix.Change.more, 1.0, "slice"))
        assertNull(change(toast, "add cheese", LocalFix.Change.total, 1.0, "slice"))
        assertNull(change(toast, "it was rye bread", LocalFix.Change.remove, 0.0, "bread"))
        assertNull(change(toast, "I ate another slice", LocalFix.Change.total, 1.0, "slice"))
        assertNull(change(chicken, "one cup", LocalFix.Change.total, 80.0, "g"))
        assertNull(change(chicken, "I ate half", LocalFix.Change.share, 40.0, "g"))
        assertNull("Already saved that way", change(toast, "2 slices", LocalFix.Change.total, 2.0, "slice"))
    }

    @Test fun namingAnotherFoodInTheMealChangesNothing() {
        val toast = food("Toast", 2.0, "slice", 43.0)
        val butter = food("Butter", 1.0, "tablespoon", 104.0)
        assertNull(change(toast, "About the Toast from Tue 22 Dec: the butter was 50 kcal", LocalFix.Change.total, 50.0, "kcal", among = listOf(toast, butter)))
        assertNull(change(toast, "About the Toast from Tue 22 Dec: delete the butter", LocalFix.Change.remove, 0.0, "", among = listOf(toast, butter)))
        // Hebrew attaches "ה" ("the") to the noun: "החמאה" still names "חמאה".
        val heToast = food("טוסט", 2.0, "פרוסות", 43.0)
        val heButter = food("חמאה", 1.0, "כף", 104.0)
        assertNull(change(heToast, "לגבי טוסט: למחוק את החמאה", LocalFix.Change.remove, 0.0, "", among = listOf(heToast, heButter)))
    }

    @Test fun parseFixAcceptsValidJsonAndRejectsMalformed() {
        assertEquals(LocalFix(LocalFix.Change.total, 3.0, "egg"), OnDeviceInference.parseFix("""```json
            {"change":"total","number":3,"unit":"egg","extra":true}
            ```""".trimIndent()))
        assertEquals(LocalFix(LocalFix.Change.remove, 0.0, ""), OnDeviceInference.parseFix("""{"change":"remove","number":null,"unit":null}"""))
        for (bad in listOf("""{}""", """{"change":"cook"}""", """{"change":"total","number":1e999}""", "not json", "")) {
            try { OnDeviceInference.parseFix(bad); fail(bad) } catch (_: ResponsesClient.Failure.Malformed) {}
        }
    }
}
