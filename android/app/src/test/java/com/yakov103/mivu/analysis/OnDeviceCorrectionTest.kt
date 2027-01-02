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

    @Test fun leftoversAreSubtractedOnlyWhenUnambiguous() {
        val toast = food("Toast", 2.0, "slice", 160.0)
        for (message in listOf("I left a quarter.", "השארתי רבע", "Dejé un cuarto", "Я оставил четверть")) {
            assertEquals(message, FoodCorrection(quantity = 1.5), change(toast, message, LocalFix.Change.share, 0.25, ""))
        }
        assertEquals(FoodCorrection(quantity = 0.5), change(toast, "I left three quarters", LocalFix.Change.share, 0.75, ""))
        assertEquals(FoodCorrection(quantity = 1.0), change(toast, "I left half", LocalFix.Change.share, 0.5, ""))
        assertEquals(FoodCorrection(quantity = 0.5), change(toast, "I ate a quarter", LocalFix.Change.share, 0.25, ""))
        assertNull(change(toast, "I left a quarter of a slice", LocalFix.Change.share, 0.25, "slice"))
        assertNull(change(toast, "I left a quarter?", LocalFix.Change.remove, 0.0, ""))
    }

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
        assertNull(change(heToast, "לגבי טוסט: בחמאה יש 50 קלוריות", LocalFix.Change.total, 50.0, "", among = listOf(heToast, heButter)))
        // Russian noun declensions ("масле" for "Масло") also name the other food.
        val ruToast = food("Тост", 2.0, "кус.", 43.0)
        val ruButter = food("Масло", 1.0, "ст. л.", 104.0)
        assertNull(change(ruToast, "О продукте «Тост»: в масле 50 ккал", LocalFix.Change.total, 50.0, "", among = listOf(ruToast, ruButter)))
    }

    @Test fun adversarialWrongNumberCasesAreDeclined() {
        val toast = food("Toast", 2.0, "slice", 43.0)
        val chicken = food("Chicken", 200.0, "g", 330.0)
        val oil = food("Oil", 1.0, "tablespoon", 120.0)
        val eggs = food("Eggs", 2.0, "piece", 140.0)
        val butter = food("Butter", 15.0, "g", 108.0)

        // Two calorie numbers ("change 43 kcal to 160") must never turn 160 into 160 slices.
        assertNull(change(toast, "change 43 kcal to 160", LocalFix.Change.total, 160.0, "slice"))
        // Questions, negations, and calorie deltas must never overwrite calories.
        for (msg in listOf("is this really 300 kcal?", "definitely not 300 kcal", "-50 kcal", "add 50 kcal", "50 kcal less", "200 kcal too high")) {
            assertNull(msg, change(toast, msg, LocalFix.Change.unclear, 0.0, ""))
        }
        // Per-serving phrasings and extra nutrient words.
        assertNull(change(toast, "80 kcal a slice", LocalFix.Change.total, 1.0, "slice"))
        assertNull(change(chicken, "165 kcal / 100g", LocalFix.Change.total, 100.0, "g"))
        assertNull(change(chicken, "165 kcal in 100g", LocalFix.Change.total, 100.0, "g"))
        assertNull(change(toast, "80 קלוריות לפרוסה", LocalFix.Change.total, 1.0, "פרוסה"))
        assertNull(change(chicken, "165 ккал на 100 г", LocalFix.Change.total, 100.0, "г"))
        assertNull(change(chicken, "tiene 30 g de proteina", LocalFix.Change.total, 30.0, "g"))
        assertNull(change(chicken, "20g fats", LocalFix.Change.total, 20.0, "g"))
        // Space-grouped thousands in Russian must not split "1 200 ккал" into quantity 1 + 200 kcal.
        assertEquals(FoodCorrection(kcal = 1200.0), change(chicken, "это 1 200 ккал", LocalFix.Change.total, 1.0, "g"))
        // Unanchored colons must not strip "per piece" or another food.
        assertNull(change(eggs, "Egg per piece: 80 kcal", LocalFix.Change.total, 1.0, "piece"))
        assertNull(change(eggs, "Butter, not Eggs: 50 kcal", LocalFix.Change.total, 50.0, "piece", among = listOf(eggs, butter)))
        // Ask Pip prefix with edited space/newline after colon still strips the date.
        assertEquals(FoodCorrection(kcal = 160.0), change(toast, "About the Toast from Tue 22 Dec:160 kcal", LocalFix.Change.total, 22.0, "slice"))
        // Incompatible unit returned in English for an abbreviation/translation must never save as item.unit.
        assertNull(change(chicken, "1 lb", LocalFix.Change.total, 1.0, "pound"))
        assertNull(change(butter, "1 tsp", LocalFix.Change.total, 1.0, "teaspoon"))
        assertNull(change(toast, "una taza", LocalFix.Change.total, 1.0, "cup"))
        assertNull(change(toast, "era pan de centeno", LocalFix.Change.remove, 0.0, "rye bread"))
        // Hallucinated convertible unit not named in message must be declined.
        assertNull(change(oil, "make it 2", LocalFix.Change.total, 2.0, "teaspoon"))
        // Hallucinated decimals, non-quantity "a", and ungrounded "more" must be declined.
        assertNull(change(toast, "a bit smaller", LocalFix.Change.share, 0.5, "slice"))
        assertNull(change(toast, "seems like a lot", LocalFix.Change.total, 1.0, "slice"))
        assertNull(change(toast, "cámbialo a más grande", LocalFix.Change.total, 1.0, "slice"))
        assertNull(change(toast, "I ate more toast", LocalFix.Change.more, 2.0, "slice"))
        assertNull(change(toast, "toast was dry", LocalFix.Change.more, 1.0, "slice"))
        // Fractions: "1 1/2 slices" -> 1.5, and "1/2 slice" never grounds 2.
        assertEquals(FoodCorrection(quantity = 1.5), change(toast, "1 1/2 slices", LocalFix.Change.total, 1.5, "slice"))
        assertNull(change(toast, "1/2 slice", LocalFix.Change.total, 2.0, "slice"))
        // "half of the slices" / "half the eggs" multiplies saved quantity rather than setting 0.5.
        assertEquals(FoodCorrection(quantity = 1.0), change(toast, "I ate half of the slices", LocalFix.Change.share, 0.5, "slices"))
        assertEquals(FoodCorrection(quantity = 2.0), change(food("Eggs", 4.0, "pieces", 280.0), "half the eggs", LocalFix.Change.share, 0.5, "eggs"))
    }

    @Test fun amountReductionsAndChoicesAreDeclinedInAllLanguagesWhileNormalPhrasesStillWork() {
        val toast = food("Toast", 3.0, "slice", 180.0)
        val eggs = food("Eggs", 2.0, "pieces", 140.0)
        val butter = food("Butter", 1.0, "tablespoon", 104.0)
        val heToast = food("טוסט", 3.0, "פרוסות", 180.0)
        val esToast = food("Tostada", 3.0, "rebanadas", 180.0)
        val ruToast = food("Тост", 3.0, "кус.", 180.0)

        val enDeclines = listOf("one slice less", "1 less", "take one off", "remove one slice", "remove 1 slice", "2 or 3 slices", "two or three slices", "2-3 slices")
        val heDeclines = listOf("פרוסה אחת פחות", "1 פחות", "להוריד פרוסה אחת", "להסיר פרוסה אחת", "תוריד פרוסה", "2 או 3 פרוסות", "שתיים או שלוש פרוסות", "פרוסה או שתיים")
        val esDeclines = listOf("una rebanada menos", "1 menos", "quita una rebanada", "quítale 1 rebanada", "2 o 3 rebanadas", "dos o tres rebanadas", "2 a 3 rebanadas")
        val ruDeclines = listOf("на один кусок меньше", "на 1 меньше", "минус 1", "убери один кусок", "убери кусок", "2 или 3 куска", "два или три куска", "кусок или два", "два-три куска")

        for ((item, phrases) in listOf(toast to enDeclines, heToast to heDeclines, esToast to esDeclines, ruToast to ruDeclines)) {
            val readings = listOf(
                LocalFix(LocalFix.Change.total, 1.0, item.unit),
                LocalFix(LocalFix.Change.total, 2.0, item.unit),
                LocalFix(LocalFix.Change.more, 1.0, item.unit),
                LocalFix(LocalFix.Change.share, 1.0, item.unit),
                LocalFix(LocalFix.Change.remove, 0.0, ""),
            )
            for (phrase in phrases) {
                for (reading in readings) {
                    assertNull("$phrase ($reading)", change(item, phrase, reading.change, reading.number, reading.unit))
                }
            }
        }

        // Normal phrases must still work as before.
        assertEquals(FoodCorrection(quantity = 3.0), change(eggs, "make it three eggs", LocalFix.Change.total, 3.0, "eggs"))
        assertEquals(FoodCorrection(quantity = 2.0), change(toast, "2 slices", LocalFix.Change.total, 2.0, "slice"))
        assertEquals(FoodCorrection(quantity = 4.0), change(toast, "another slice", LocalFix.Change.more, 1.0, "slice"))
        assertEquals(FoodCorrection(removes = true), change(butter, "delete the butter", LocalFix.Change.remove, 0.0, ""))
        assertEquals(FoodCorrection(removes = true), change(toast, "remove the toast", LocalFix.Change.remove, 0.0, ""))
        assertEquals(FoodCorrection(removes = true), change(toast, "I didn't have it", LocalFix.Change.remove, 0.0, ""))
        assertEquals(FoodCorrection(quantity = 2.0), change(toast, "no, it was 2 slices", LocalFix.Change.total, 2.0, "slice"))
        assertEquals(FoodCorrection(quantity = 0.5), change(toast, "half a slice", LocalFix.Change.share, 0.5, "slice"))
        assertEquals(FoodCorrection(removes = true), change(food("חמאה", 1.0, "כף", 104.0), "למחוק את החמאה", LocalFix.Change.remove, 0.0, ""))
        assertEquals(FoodCorrection(removes = true), change(food("Mantequilla", 1.0, "cucharada", 104.0), "quita la mantequilla", LocalFix.Change.remove, 0.0, ""))
        assertEquals(FoodCorrection(removes = true), change(food("Масло", 1.0, "ст. л.", 104.0), "убери масло", LocalFix.Change.remove, 0.0, ""))
        assertEquals(FoodCorrection(quantity = 2.0), change(esToast, "no, eran 2 rebanadas", LocalFix.Change.total, 2.0, "rebanadas"))
        assertEquals(FoodCorrection(quantity = 2.0), change(ruToast, "нет, было 2 куска", LocalFix.Change.total, 2.0, "кус."))
        assertEquals(FoodCorrection(quantity = 2.0), change(heToast, "לא, זה היה 2 פרוסות", LocalFix.Change.total, 2.0, "פרוסות"))
        assertEquals(FoodCorrection(quantity = 25.0), change(food("Grapes", 10.0, "piece", 35.0), "twenty-five pieces", LocalFix.Change.total, 25.0, "piece"))
        assertEquals(FoodCorrection(removes = true), change(food("2% milk", 1.0, "cup", 120.0), "delete the 2% milk", LocalFix.Change.remove, 0.0, ""))
    }

    private val total = LocalFix.Change.total
    private val share = LocalFix.Change.share
    private val remove = LocalFix.Change.remove
    private val eggs = food("Egg", 2.0, "egg", 140.0)
    private val toasts = listOf("en" to food("Toast", 4.0, "slice", 320.0), "es" to food("Tostada", 4.0, "rebanadas", 320.0),
        "he" to food("טוסט", 4.0, "פרוסות", 320.0), "ru" to food("Тост", 4.0, "ломтика", 320.0)).toMap()

    @Test fun aLeftShareIsReadInEveryOrdinaryWording() {
        for ((language, message, left) in listOf(
            Triple("en", "About the Toast from Tue 22 Dec: I left 1/4", 0.25), Triple("en", "I left a quarter of it", 0.25), Triple("en", "I left a quarter of the toast", 0.25),
            Triple("en", "I didn't eat a quarter", 0.25), Triple("en", "I didn’t finish half", 0.5), Triple("es", "dejé la mitad", 0.5), Triple("es", "dejé tres cuartos", 0.75),
            Triple("es", "no comí la mitad", 0.5), Triple("he", "השארתי חצי", 0.5), Triple("he", "השארתי שלושה רבעים", 0.75), Triple("he", "לא אכלתי רבע", 0.25),
            Triple("ru", "оставила половину", 0.5), Triple("ru", "оставил три четверти", 0.75), Triple("ru", "не съел четверть", 0.25), Triple("ru", "оставил половину тоста", 0.5),
        )) assertEquals(message, FoodCorrection(quantity = 4 * (1 - left)), change(toasts.getValue(language), message, share, left, ""))
        // A share of one slice, or an unstated share, is something else.
        for ((language, message, number) in listOf(
            Triple("es", "dejé un cuarto de rebanada", 0.25), Triple("he", "השארתי רבע פרוסה", 0.25), Triple("ru", "я оставил четверть ломтика", 0.25),
            Triple("en", "I didn't finish it, a quarter is left", 0.25), Triple("en", "I left one slice", 1.0), Triple("en", "I left some of it", 0.5), Triple("en", "I ate some of it", 0.5),
            Triple("es", "sobró una rebanada", 1.0), Triple("he", "נשארה פרוסה אחת", 1.0), Triple("ru", "остался один ломтик", 1.0),
        )) for (kind in listOf(share, total)) assertNull("$message, $kind", change(toasts.getValue(language), message, kind, number, toasts.getValue(language).unit))
        assertNull(change(food("Eggs", 2.0, "pieces", 140.0), "I left a quarter of the egg", share, 0.25, "egg"))
    }

    @Test fun whatWasNotEatenIsNotTheTotal() {
        for ((language, message) in listOf(
            "en" to "I skipped one slice", "en" to "I didn't eat one slice", "en" to "I gave one slice away", "en" to "I threw one slice away",
            "es" to "me salté una rebanada", "es" to "no comí una rebanada", "es" to "tiré una rebanada",
            "he" to "דילגתי על פרוסה אחת", "he" to "לא אכלתי פרוסה אחת", "he" to "זרקתי פרוסה אחת",
            "ru" to "я пропустил один ломтик", "ru" to "не съел один ломтик", "ru" to "выбросила один ломтик", "ru" to "на один ломтик поменьше",
        )) for (kind in LocalFix.Change.entries) assertNull("$message, $kind", change(toasts.getValue(language), message, kind, 1.0, toasts.getValue(language).unit))
        assertEquals(FoodCorrection(removes = true), change(toasts.getValue("en"), "I skipped it", remove, 0.0, ""))
    }

    @Test fun choicesAreNoTotalButOneStatedAmountIs() {
        val toast = toasts.getValue("en")
        for (message in listOf("2 to 3 slices", "two to three slices", "between 2 and 3 slices")) assertNull(message, change(toast, message, total, 3.0, "slices"))
        assertNull(change(toast, "150-200 kcal", total, 200.0, ""))
        for (message in listOf("another 50 kcal", "otras 50 kcal", "ещё 50 ккал", "добавь 50 ккал", "עוד 50 קלוריות", "תוסיף 50 קלוריות")) assertNull(message, change(toast, message, total, 50.0, ""))
        assertEquals(FoodCorrection(quantity = 3.0), change(toast, "change it from 2 to 3", total, 3.0, "slice"))
        assertEquals(FoodCorrection(quantity = 2.0), change(toast, "2 slices or so", total, 2.0, "slice"))
        assertEquals(FoodCorrection(quantity = 25.0), change(food("Rice", 200.0, "g", 260.0), "only twenty-five g", total, 25.0, "g"))
        // A fraction read as its whole number.
        for ((language, message, number) in listOf(Triple("en", "I ate three quarters", 3.0), Triple("es", "comí tres cuartos", 3.0), Triple("he", "אכלתי שלושה רבעים", 3.0),
            Triple("ru", "съел три четверти", 3.0), Triple("en", "one and a half slices", 1.0))) assertNull(message, change(toasts.getValue(language), message, total, number, ""))
    }

    @Test fun onlySomeIsTheTotalInEveryLanguage() {
        for ((language, message, unit) in listOf(Triple("en", "only one slice", "slice"), Triple("es", "solo una rebanada", "rebanada"), Triple("he", "רק פרוסה אחת", "פרוסה"), Triple("ru", "только один ломтик", "ломтик"))) {
            assertEquals(message, FoodCorrection(quantity = 1.0), change(toasts.getValue(language), message, total, 1.0, unit))
            // The unit can be saved in English and said in the person's language.
            assertEquals(message, FoodCorrection(quantity = 1.0), change(food("Toast", 2.0, "slice", 160.0), message, total, 1.0, unit))
            assertNull("$message, read as remove", change(toasts.getValue(language), message, remove, 1.0, unit))
        }
    }

    @Test fun anotherOneAddsToTheAmount() {
        for ((item, message, unit) in listOf(
            Triple(eggs, "I ate another egg", "Egg"), Triple(eggs, "one more egg", "egg"), Triple(food("Toast", 2.0, "slice", 160.0), "I ate another slice", "slice"),
            Triple(food("Huevo", 2.0, "unidad", 140.0), "comí otro huevo", "unidad"), Triple(food("Huevo", 2.0, "unidad", 140.0), "un huevo más", "huevo"),
            Triple(food("ביצה", 2.0, "יחידה", 140.0), "אכלתי עוד ביצה", "ביצה"), Triple(food("ביצה", 2.0, "יחידה", 140.0), "אכלתי ביצה נוספת", "ביצה"),
            Triple(food("Яйцо", 2.0, "штука", 140.0), "я съел ещё одно яйцо", "яйцо"), Triple(food("Яйцо", 2.0, "штука", 140.0), "на одно яйцо больше", "яйцо"),
        )) for (kind in listOf(total, LocalFix.Change.more)) assertEquals("$message, $kind", FoodCorrection(quantity = 3.0), change(item, message, kind, 1.0, unit))
        val toast = food("Toast", 2.0, "slice", 160.0)
        assertNull("One more of what?", change(toast, "I ate one more", total, 1.0, ""))
        assertEquals(FoodCorrection(quantity = 3.0), change(toast, "more like 3 slices", total, 3.0, "slice"))
        assertNull("Another food", change(toast, "I ate another egg", total, 1.0, "egg"))
        for (kind in listOf(total, LocalFix.Change.more)) assertNull(change(toast, "I did not eat another slice", kind, 1.0, "slice"))
        for (kind in listOf(total, LocalFix.Change.more)) assertNull("The number is not in the message", change(toast, "another few slices", kind, 3.0, "slice"))
        // The number is the whole amount when it is not the one that "another" adds.
        for (message in listOf("one more thing, I had 3 slices", "3 slices, I had another look", "no, it was 3, not another", "I had another one, so 3 slices", "я ещё утром съел 3 ломтика")) {
            assertEquals(message, FoodCorrection(quantity = 3.0), change(toast, message, total, 3.0, "slice"))
        }
        assertEquals(FoodCorrection(quantity = 4.0), change(toast, "I ate another 2 slices", total, 2.0, "slice"))
        assertEquals(FoodCorrection(quantity = 3.0), change(toast, "another slice with one egg", total, 1.0, "slice"))
        for (kind in listOf(total, share)) {
            for ((message, unit) in listOf("I had another half slice" to "slice", "comí otra media rebanada" to "rebanada", "ещё половину ломтика" to "ломтик", "עוד חצי פרוסה" to "פרוסה")) {
                assertEquals("$message, $kind", FoodCorrection(quantity = 2.5), change(toast, message, kind, 0.5, unit))
            }
            for (message in listOf("another one and a half slices", "another 1 1/2 slices", "another 1.5 slices")) assertEquals("$message, $kind", FoodCorrection(quantity = 3.5), change(toast, message, kind, 1.5, "slice"))
            assertNull("Half of what? $kind", change(toast, "another half", kind, 0.5, ""))
        }
        assertEquals(FoodCorrection(quantity = 0.5), change(toast, "one more thing, I had half a slice", total, 0.5, "slice"))
        assertEquals(FoodCorrection(quantity = 3.0), change(food("ביצה", 2.0, "יחידה", 140.0), "ביצה אחת נוספת", total, 1.0, "ביצה"))
    }

    @Test fun aRemovalIsOfAllOfItAndNeverAReplacement() {
        val toast = toasts.getValue("en")
        for ((language, message) in listOf("en" to "change the toast to rye bread", "en" to "can you change it to rye bread", "en" to "It was rye bread", "en" to "rye bread, not toast", "en" to "no, it was rye bread",
            "es" to "era pan de centeno", "es" to "pan de centeno, no tostada", "he" to "זה היה לחם שיפון", "he" to "לחם שיפון, לא טוסט", "ru" to "это был ржаной хлеб", "ru" to "ржаной хлеб, а не тост")) {
            for (unit in listOf("", toasts.getValue(language).unit)) assertNull("$message, $unit", change(toasts.getValue(language), message, remove, 0.0, unit))
        }
        assertEquals(FoodCorrection(removes = true), change(food("Medias lunas", 2.0, "unidades", 400.0), "borra las medias lunas", remove, 0.0, ""))
        assertNull("Two of four", change(toast, "I ate 2 slices", remove, 0.0, ""))
        assertNull("One of four", change(toast, "remove the slice", remove, 0.0, ""))
        for (message in listOf("delete the 4 slices", "delete this one", "I didn't eat it", "no toast", "that was a mistake, delete it", "borra la tostada", "תמחק את זה", "удали это")) {
            assertEquals(message, FoodCorrection(removes = true), change(toast, message, remove, 0.0, ""))
        }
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
