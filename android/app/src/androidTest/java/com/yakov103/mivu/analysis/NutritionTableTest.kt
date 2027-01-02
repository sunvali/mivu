package com.yakov103.mivu.analysis

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Ports ios/MivuTests/NutritionTableTests.swift.
class NutritionTableTest {
    private val table = NutritionTable.bundled(ApplicationProvider.getApplicationContext())

    @Test fun searchPutsPlainFoodsBeforeDishesThatMentionThem() {
        assertEquals("Apple, raw", table.search("apple").first().description)
        assertTrue(table.search("diet cola").map { it.description }.contains("Soft drink, cola, diet"))
        assertEquals("Big Mac (McDonalds)", table.search("big mac").first().description)
        assertTrue(table.search("pepperoni pizza").all { it.description.lowercase().contains("pepperoni") })
        assertTrue(table.search("").isEmpty() && table.search("\"*)").isEmpty())
    }

    @Test fun pluralsMeetTheirSingularFoods() {
        assertTrue(table.search("mashed potatoes").any { it.description.startsWith("Potato, mashed") })
        assertTrue(table.search("potatoes").any { it.description.startsWith("Potato") })
        assertTrue(table.search("cookies").any { it.description.startsWith("Cookie") })
        assertTrue(table.search("brownies").any { it.description.contains("brownie", ignoreCase = true) })
        assertTrue(table.search("berries").any { it.description.startsWith("Berries") })
    }

    @Test fun portionsResolveUnitsAndSynonymsButNoDefaultServing() {
        val apple = table.search("apple").first()
        assertEquals(200.0, table.portionGrams(apple.code, "medium")!!, 0.0)
        assertNull("No default serving: the caller keeps the model estimate", table.portionGrams(table.search("rice").first().code, "piece"))
        val cola = table.search("diet cola").first { it.description == "Soft drink, cola, diet" }
        assertEquals(360.0, table.portionGrams(cola.code, "can")!!, 0.0)
        val pizza = table.search("pepperoni pizza", limit = 30).first { it.description == "Pizza with pepperoni, stuffed crust" }
        assertEquals("A slice resolves to the general 1 piece, NFS portion", 164.0, table.portionGrams(pizza.code, "slice")!!, 0.0)
        assertEquals(61.0, apple.kcal, 0.0)
    }

    @Test fun sliceSearchGivesAFoodWithAPortion() {
        val grams = table.search("pizza", limit = 30).firstNotNullOfOrNull { table.portionGrams(it.code, "slice") }
        assertTrue(grams != null && grams > 0)
    }

    private fun food(description: String) = table.search(description, limit = 50).first { it.description == description }

    @Test fun aSliceOfOrdinaryBreadIsANormalSlice() {
        for (phrase in listOf("toast", "white toast", "bread", "white bread", "rye bread", "whole wheat bread")) {
            val bread = table.search(phrase).first()
            val grams = table.portionGrams(bread.code, "slice")!!
            assertTrue("$phrase: ${bread.description}, $grams g", bread.kcal * grams / 100 in 70.0..100.0)
        }
    }

    @Test fun aPlainFoodBeatsALongerNameWithItsWord() {
        for ((phrase, heading) in listOf("rice" to "Rice,", "milk" to "Milk,", "steak" to "Steak,", "cola" to "Soft drink, cola", "apple pie" to "Pie, apple",
            "toast" to "Bread,", "scrambled eggs" to "Egg omelet or scrambled egg")) {
            val first = table.search(phrase).first().description
            assertTrue("$phrase: $first", first.startsWith(heading))
        }
        // The entry for exactly this food is the only candidate.
        assertEquals(listOf("French toast, NFS"), table.search("french toast").map { it.description })
        assertEquals(listOf("Milk, NFS"), table.search("milk").map { it.description })
    }

    @Test fun aPortionIsOneOrdinaryUnit() {
        for ((description, unit, grams) in listOf(
            Triple("Bread, white", "slice", 28.0), Triple("Bread, white", "large slice", 43.0), Triple("Croissant", "croissant", 57.0),
            Triple("Bread, pita", "pita", 57.0), Triple("Bacon, NS as to type of meat, cooked", "slice", 8.0), Triple("Cheese, NFS", "slice", 21.0),
            Triple("Beer", "bottle", 360.0),
            // The model can answer in the message's language.
            Triple("Bread, white", "rebanadas", 28.0), Triple("Bread, white", "פרוסות", 28.0), Triple("Bread, white", "ломтика", 28.0),
        )) assertEquals("$description, $unit", grams, table.portionGrams(food(description).code, unit)!!, 0.0)
        assertNull("Half a slice is not one", table.portionGrams(food("Shrimp toast").code, "slice"))
        assertNull("A whole carrot is not one slice of it", table.portionGrams(food("Carrots, raw").code, "piece"))
    }

    // The table has no "piece" of a food people count, so "two bananas" kept an estimate for one.
    @Test fun onePieceOfACountedFoodIsTheWholeOne() {
        for ((description, name, grams) in listOf(
            Triple("Banana, raw", "bananas", 126.0), Triple("Egg, whole, raw", "egg", 50.0), Triple("Apple, raw", "apple", 200.0), Triple("Orange, raw", "orange", 154.0),
            Triple("Carrots, raw", "carrot", 60.0), Triple("Cookie, NFS", "cookies", 30.0), Triple("Croissant", "croissant", 57.0),
            Triple("Bagel", "bagels", 105.0), Triple("Bread, pita", "pitas", 57.0),
        )) assertEquals(description, grams, table.wholeGrams(food(description), name)!!, 0.0)
        assertTrue("Not the whole pie", (table.wholeGrams(food("Pie, apple"), "apple pie") ?: 0.0) < 300)
        assertNull("Not the whole fish", table.wholeGrams(food("Fish, cod, fried"), "fried fish"))
        assertNull("Another food", table.wholeGrams(food("Taco or tostada salad, meatless"), "tostada"))
    }
}
