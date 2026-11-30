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
}
