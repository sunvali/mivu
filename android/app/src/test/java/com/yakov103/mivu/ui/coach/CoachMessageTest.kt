package com.yakov103.mivu.ui.coach

import com.yakov103.mivu.TestResources
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.DiaryError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoachMessageTest {
    @Test fun anExpiredUndoIsNotReportedAsAChange() {
        assertEquals("Undo is no longer available.", coachMessage(TestResources.english, DiaryError.UndoExpired))
        assertEquals("Something changed while I was working. Check it, then try again.", coachMessage(TestResources.english, DiaryError.StaleRevision))
    }

    @Test fun aServiceThatAnsweredIsBusyNeverOffline() {
        listOf("ResponsesClient.Failure.Http(503)", "ResponsesClient.Failure.Http(408)", "SessionError.ProviderFailure(500)",
            "ResponsesClient.Failure.UsageUnavailable", "ResponsesClient.Failure.IncompleteResponse")
            .forEach { assertEquals(it, R.string.coach_failure_busy, coachFailureDetail(it)) }
        assertEquals(R.string.coach_failure_quota, coachFailureDetail("ResponsesClient.Failure.QuotaReached"))
        assertEquals(R.string.coach_failure_other, coachFailureDetail("ResponsesClient.Failure.Http(400)"))
        assertNull(coachFailureDetail(null))
        assertNull("on-device failures have their own text", coachFailureDetail("OnDevice.unavailable"))
    }
}
