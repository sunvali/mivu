package com.yakov103.mivu.connection

import com.yakov103.mivu.analysis.AvailableModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Synthetic catalogs only; real names arrive from the person's own account. */
class ModelChoiceTest {
    private fun model(name: String) = AvailableModel(name.lowercase().replace(" ", "-"), name)
    private val plus = listOf(model("GPT-6.1 Sol"), model("GPT-6.2 Sol"), model("GPT-6.2 Astra"))

    @Test fun parsesFamilyAndVersion() {
        assertEquals("sol" to listOf(6, 2), ModelFamily.parse("GPT‑6.2 Sol"))
        assertEquals("sol mini" to listOf(6, 2), ModelFamily.parse("GPT-6.2 Sol Mini"))
        assertNull(ModelFamily.parse("GPT-6.2"))
        assertNull(ModelFamily.parse("o4-mini"))
    }

    @Test fun matchesWhatPeopleSay() {
        assertEquals("gpt-6.2-astra", ModelFamily.match("gpt-6.2 astra", plus)?.slug)
        assertEquals("gpt-6.1-sol", ModelFamily.match("gpt-6.1-sol", plus)?.slug)
        assertEquals("gpt-6.2-sol", ModelFamily.match("Sol", plus)?.slug)
        assertEquals("gpt-6.1-sol", ModelFamily.match("GPT‑6.1 Sol", plus)?.slug)
        assertNull(ModelFamily.match("Astra", listOf(model("GPT-6.2 Go"))))
        assertNull(ModelFamily.match("the smarter one", plus))
    }

    private fun resolve(names: List<AvailableModel>, choice: ModelChoice?) = ModelFamily.resolve(names, choice)

    @Test fun aFamilyFollowsItsNewestVersionAndSaysSo() {
        assertEquals(ModelFamily.Resolution("gpt-6.2-sol", ModelChoice("gpt-6.2-sol", "sol"), "gpt-6.1-sol"), resolve(plus, ModelChoice("gpt-6.1-sol", "sol")))
        val astra = ModelChoice("gpt-6.2-astra", "astra")
        assertEquals(ModelFamily.Resolution("gpt-6.2-astra", astra), resolve(plus, astra))
        // A retired version moves within its family without a note.
        assertEquals(ModelFamily.Resolution("gpt-6.2-sol", ModelChoice("gpt-6.2-sol", "sol")), resolve(plus.drop(1), ModelChoice("gpt-6.1-sol", "sol")))
    }

    @Test fun aDeclinedUpgradeHoldsUntilANewerOne() {
        val held = ModelChoice("gpt-6.1-sol", "sol", declinedSlug = "gpt-6.2-sol")
        assertEquals(ModelFamily.Resolution("gpt-6.1-sol", held), resolve(plus, held))
        assertEquals(ModelFamily.Resolution("gpt-6.3-sol", ModelChoice("gpt-6.3-sol", "sol"), "gpt-6.1-sol"), resolve(plus + model("GPT-6.3 Sol"), held))
    }

    @Test fun aNameWithoutAFamilyPinsExactlyAndALostChoiceIsForgotten() {
        val mini = model("o4-mini")
        val pinned = ModelChoice("o4-mini")
        assertEquals(ModelFamily.Resolution("o4-mini", pinned), resolve(plus + mini, pinned))
        assertEquals(ModelFamily.Resolution("gpt-6.1-sol", null), resolve(plus, pinned))
        assertEquals(ModelFamily.Resolution("o4-mini", null), resolve(listOf(mini), ModelChoice("gpt-6.2-astra", "astra")))
        assertEquals("an empty catalog keeps the choice", ModelFamily.Resolution("", pinned), resolve(emptyList(), pinned))
    }
}
