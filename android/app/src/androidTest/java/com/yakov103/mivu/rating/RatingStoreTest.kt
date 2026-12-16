package com.yakov103.mivu.rating

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RatingStoreTest {
    private val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("rating-store-test", Context.MODE_PRIVATE)
    private val at = Instant.ofEpochSecond(1_800_000_000)

    @After fun clear() = prefs.edit().clear().commit().let {}

    @Test fun remembersTheLastAskAcrossLaunchesAndAppliesTheRule() {
        assertNull(RatingStore(prefs).last())
        RatingStore(prefs).record(RatingAsk("1.4.1", at, 3))
        val store = RatingStore(prefs)
        assertEquals(RatingAsk("1.4.1", at, 3), store.last())
        assertFalse(RatingRule.shouldAsk(40, "1.4.1", store.last(), at.plusSeconds(90 * 86_400)))
        assertTrue(RatingRule.shouldAsk(10, "1.5.0", store.last(), at.plusSeconds(86_400)))
    }
}
