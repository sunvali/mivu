package com.yakov103.mivu.diary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class DayReviewRulesTest {
    private val day = DayReview.Day("2026-11-10", 1, 300.0)

    @Test fun datesReadAsRuns() {
        val dates = listOf("2026-12-01", "2026-12-02", "2026-12-03", "2026-12-07", "2026-12-31", "2027-01-01")
        assertEquals(listOf("2026-12-01" to "2026-12-03", "2026-12-07" to "2026-12-07", "2026-12-31" to "2027-01-01"), DayReview.runs(dates))
        assertEquals(listOf("2026-12-01 to 2026-12-03", "2026-12-07", "2026-12-31 to 2027-01-01"), DayReview.modelDates(dates))
    }

    @Test fun aRestoredReviewMustHoldTogether() {
        fun review(vararg days: DayReview.Day, outcome: DayReview.Outcome? = null) = DayReview("2026-11-01", "2026-11-14", days.toList(), outcome)
        assertTrue(review(day).isValid)
        assertFalse(review().isValid)
        assertFalse(review(day, day).isValid)
        assertFalse(review(DayReview.Day("someday", 0)).isValid)
        assertFalse(review(day, outcome = DayReview.Outcome(skipped = listOf("2026-11-11"))).isValid)
    }

    @Test fun theUndoKeyNamesItsTurn() {
        val id = UUID.randomUUID()
        assertEquals(id, DayReview.turnID(DayReview.operationKey(id)))
        assertEquals(id, DayReview.turnID("${DayReview.operationKey(id)}/recent/recent/unfinished"))
        assertNull(DayReview.turnID("${id.toString().uppercase()}/log_food"))
    }

    /** The bytes Foundation's encoder writes for a skipped card, with nil values left out. */
    @Test fun readsAnIosCard() {
        val json = """{"days":[{"kcal":300,"localDate":"2026-11-10","mealCount":1},{"localDate":"2026-11-11","mealCount":0}],"from":"2026-11-01",
            "outcome":{"added":["1B4E28BA-2FA1-41D2-883F-0016D3CCA427"],"averageAfter":2000,"averageBefore":1500.5,"before":{},"kept":[],
            "skipped":["2026-11-10","2026-11-11"]},"to":"2026-11-14"}"""
        val read = SwiftJson.decodeFromString(DayReview.serializer(), json)
        assertEquals(DayReview("2026-11-01", "2026-11-14", listOf(day, DayReview.Day("2026-11-11", 0)), DayReview.Outcome(
            listOf("2026-11-10", "2026-11-11"), added = listOf("1B4E28BA-2FA1-41D2-883F-0016D3CCA427"), averageBefore = 1500.5, averageAfter = 2000.0)), read)
        val written = SwiftJson.encodeToString(DayReview.serializer(), read)
        assertEquals(read, SwiftJson.decodeFromString(DayReview.serializer(), written))
        assertFalse(written, "null" in written)
    }
}
