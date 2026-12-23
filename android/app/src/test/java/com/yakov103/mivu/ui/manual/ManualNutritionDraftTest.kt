package com.yakov103.mivu.ui.manual

import com.yakov103.mivu.diary.DiaryError
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.NutritionProvenance
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.SwiftJson
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ManualNutritionDraftTest {
    private val id = UUID.randomUUID()

    @Test fun commaDecimal() {
        val item = ManualNutritionDraft(name = " Oat porridge ", quantity = "1,5", kcal = "240,5").item(id)
        assertEquals(1.5, item.quantity, 0.0)
        assertEquals(240.5, item.nutrition.kcal!!, 0.0)
        assertEquals("Oat porridge", item.name)
        assertEquals(id, item.id)
    }

    @Test fun zeroAmountRejected() {
        val draft = ManualNutritionDraft(name = "Oats", quantity = "0", kcal = "240")
        assertThrows(DiaryError.InvalidData::class.java) { draft.item(id) }
        assertNull(draft.amount)
    }

    @Test fun noNutrientRejected() {
        assertThrows(DiaryError.InvalidData::class.java) { ManualNutritionDraft(name = "Oats").item(id) }
    }

    @Test fun blankMeansUnknownZeroMeansZero() {
        val item = ManualNutritionDraft(name = "Water", kcal = "0").item(id)
        assertEquals(0.0, item.nutrition.kcal!!, 0.0)
        assertNull(item.nutrition.protein)
        assertNull(item.nutrition.carbs)
        assertNull(item.nutrition.fat)
        // A space is not blank (iOS `isEmpty`): it is an invalid number, not unknown.
        assertThrows(DiaryError.InvalidData::class.java) { ManualNutritionDraft(name = "Water", kcal = "0", fat = " ").item(id) }
        assertThrows(DiaryError.InvalidData::class.java) { ManualNutritionDraft(name = "Water", kcal = "10000001").item(id) }
        assertThrows(DiaryError.InvalidData::class.java) { ManualNutritionDraft(name = "Water", kcal = "1d").item(id) }
    }

    @Test fun sourcesOnlyForFilled() {
        val item = ManualNutritionDraft(name = "Toast", kcal = "120", fat = "3").item(id)
        assertEquals(mapOf("kcal" to NutritionProvenance.user, "fat" to NutritionProvenance.user), item.nutrientSources)
        assertEquals(NutritionProvenance.user, item.provenance)
        assertEquals("Entered manually", item.reference)
        assertEquals("g", item.unit)
        assertEquals(100.0, item.quantity, 0.0)
    }

    // iOS ManualNutritionDraftTests: amountScalesKnownNutrientsWithoutDrift, typedNutrientIsForTheCurrentAmount,
    // unitSwitchKeepsTotalsAndRebases, recentFoodKeepsItsSourcesUntilEdited.
    @Test fun amountScalesKnownNutrientsWithoutDrift() {
        var draft = ManualNutritionDraft(name = "Rice", kcal = "130", carbs = "28.2", fat = "0")
        for (amount in listOf("35", "7", "", "0", "255", "150")) draft = draft.withAmount(amount)
        assertEquals("195", draft.kcal)
        assertEquals("42.3", draft.carbs)
        assertEquals("", draft.protein) // unknown stays unknown
        assertEquals("0", draft.fat) // a known zero stays zero
        assertEquals("130", draft.withAmount("100").kcal)
        assertEquals("28.2", draft.withAmount("100").carbs)
    }

    @Test fun typedNutrientIsForTheCurrentAmount() {
        val draft = ManualNutritionDraft(name = "Rice", kcal = "130").withAmount("200").copy(kcal = "300")
        assertEquals("150", draft.withAmount("100").kcal)
        // Typed while the amount is mid-edit: it still holds for the last whole amount.
        assertEquals("50", draft.withAmount("").copy(kcal = "100").withAmount("100").kcal)
    }

    @Test fun unitSwitchKeepsTotalsAndRebases() {
        val draft = ManualNutritionDraft(name = "Bread", kcal = "250").withAmount("200").withUnit("piece")
        assertEquals("piece", draft.unit)
        assertEquals("1", draft.quantity)
        assertEquals("500", draft.kcal)
        assertEquals("1000", draft.withAmount("2").kcal)
    }

    @Test fun recentFoodKeepsItsSourcesUntilEdited() {
        val food = FoodItem(UUID.randomUUID(), "Skyr", 150.0, "g", NutritionValues(90.0, 6.0, 16.5, null), NutritionProvenance.confirmedLabel, "Label", false,
            mapOf("kcal" to NutritionProvenance.confirmedLabel, "protein" to NutritionProvenance.estimate))
        val used = ManualNutritionDraft().using(food)
        assertEquals(listOf("Skyr", "150", "g", "90", "6", "16.5", ""), used.run { listOf(name, quantity, unit, kcal, carbs, protein, fat) })
        val scaled = used.withAmount("300").item(id)
        assertEquals(180.0, scaled.nutrition.kcal!!, 0.0)
        assertEquals(NutritionProvenance.confirmedLabel, scaled.provenance)
        assertEquals("Label", scaled.reference)
        assertEquals(NutritionProvenance.estimate, scaled.nutrientSources["protein"])
        val edited = used.copy(kcal = "95").withAmount("300").item(id)
        assertEquals(NutritionProvenance.user, edited.nutrientSources["kcal"])
        assertEquals(NutritionProvenance.confirmedLabel, edited.nutrientSources["carbs"])
        val rewritten = used.copy(kcal = "95", carbs = "7", protein = "17").item(id)
        assertEquals(NutritionProvenance.user, rewritten.provenance)
        assertEquals("Entered manually", rewritten.reference)
    }

    @Test fun draftSurvivesProcessDeathWithItsBasis() {
        val draft = ManualNutritionDraft(name = "Rice", kcal = "1e400", carbs = "28.2").withAmount("0.5")
        val restored = SwiftJson.decodeFromString(ManualNutritionDraft.serializer(), SwiftJson.encodeToString(ManualNutritionDraft.serializer(), draft))
        assertEquals(draft, restored)
        assertEquals("28.2", restored.withAmount("100").carbs)
    }
}
