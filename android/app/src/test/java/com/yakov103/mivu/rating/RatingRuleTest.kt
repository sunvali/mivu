package com.yakov103.mivu.rating

import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of iOS RatingPromptTests: the rule is pure, so Play is never involved. */
class RatingRuleTest {
    private val start = Instant.ofEpochSecond(1_800_000_000)
    private fun days(n: Long) = Duration.ofDays(n)

    @Test fun firstAskNeedsThreeLoggedDays() {
        assertFalse(RatingRule.shouldAsk(2, "1.4.1", null, start))
        assertTrue(RatingRule.shouldAsk(3, "1.4.1", null, start))
    }

    @Test fun asksOncePerVersion() {
        val asked = RatingAsk("1.4.1", start, 3)
        assertFalse(RatingRule.shouldAsk(40, "1.4.1", asked, start + days(90)))
    }

    @Test fun nextVersionNeedsThirtyDaysOrSevenMoreLoggedDays() {
        val asked = RatingAsk("1.4.1", start, 3)
        assertFalse(RatingRule.shouldAsk(9, "1.5.0", asked, start + days(29)))
        assertTrue(RatingRule.shouldAsk(10, "1.5.0", asked, start + days(29)))
        assertTrue(RatingRule.shouldAsk(4, "1.5.0", asked, start + days(30)))
    }

    @Test fun neverBelowThreeLoggedDaysEvenAfterAWhile() {
        assertFalse(RatingRule.shouldAsk(2, "1.5.0", RatingAsk("1.4.1", start, 0), start + days(400)))
    }
}
