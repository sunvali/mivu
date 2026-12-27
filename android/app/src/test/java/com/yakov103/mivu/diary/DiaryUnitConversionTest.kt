package com.yakov103.mivu.diary

import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class DiaryUnitConversionTest {
    private fun food(quantity: Double, unit: String, kcal: Double = 125.0) = FoodItem(
        UUID.randomUUID(), "Synthetic butter", quantity, unit, NutritionValues(kcal = kcal),
        NutritionProvenance.estimate, "Synthetic", false, emptyMap(),
    )

    @Test fun spoonsConvertBetweenThemselvesAndMillilitres() {
        val cases = listOf(
            Triple("tablespoon" to 1.0, "teaspoons" to 3.0, 125.0),
            Triple("tablespoon" to 1.0, "teaspoon" to 1.0, 125.0 / 3.0),
            Triple("tsp" to 2.0, "ml" to 10.0, 125.0),
            Triple("tbsp" to 1.0, "ml" to 15.0, 125.0),
            Triple("ml" to 30.0, "tablespoons" to 2.0, 125.0),
        )
        for ((from, to, expected) in cases) {
            val previous = food(from.second, from.first)
            val edited = diaryCorrectedItem(previous.copy(quantity = to.second, unit = to.first), previous, emptySet())
            assertEquals("$from -> $to", expected, edited.nutrition.kcal!!, 1e-9)
        }
    }
}
