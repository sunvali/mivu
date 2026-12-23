package com.yakov103.mivu.ui.settings

import com.sun.net.httpserver.HttpServer
import com.yakov103.mivu.TestResources
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of iOS FeedbackTests and FeedbackFormTests. Synthetic text only. */
class FeedbackTest {
    private val d = FeedbackDiagnostics("1.7.0", "42", "Android 15", "Google Pixel 9", "es")
    private fun report(kind: FeedbackKind = FeedbackKind.Bug, message: String = "It broke", email: String = "a@b.co",
                       context: FeedbackContext? = FeedbackContext.CoachNetwork) = FeedbackReport.of(kind, message, email, d, context)
    private val full get() = report()!!

    @Test fun trimsAndBuilds() {
        val r = report(message = "  It broke \n", email = " a@b.co ")!!
        assertEquals("It broke", r.message); assertEquals("a@b.co", r.email); assertEquals("es", r.language)
    }

    @Test fun emptyEmailIsNull() = assertNull(report(FeedbackKind.Idea, "x", "  ", null)!!.email)

    @Test fun rejectsEmptyAndTooLongMessages() {
        for (m in listOf("", "   ", "a".repeat(4001))) assertNull(report(message = m))
        assertNotNull(report(message = "a".repeat(4000)))
        // The server counts UTF-16 units, so 2,001 emoji are over the limit.
        assertNull(report(message = "😀".repeat(2001)))
    }

    @Test fun rejectsBadEmail() {
        for (e in listOf("nope", "a@b", "a b@c.co", "a@b.co\nBcc: x@y.z", "a@b.co>, <x@y.z", "é@b.co", "a".repeat(250) + "@b.co"))
            assertNull(e, report(email = e))
    }

    @Test fun jsonHasExactlyTheAgreedFields() {
        val json = full.json()
        assertEquals(setOf("kind", "message", "email", "appVersion", "build", "os", "device", "language", "context"), json.keys().asSequence().toSet())
        assertEquals("bug", json.getString("kind")); assertEquals("coach_network", json.getString("context"))
        assertEquals("Google Pixel 9", json.getString("device"))
        val plain = report(FeedbackKind.Idea, "x", "", null)!!.json()
        assertEquals(setOf("kind", "message", "appVersion", "build", "os", "device", "language"), plain.keys().asSequence().toSet())
    }

    @Test fun includedLinesListEverythingSent() {
        val lines = full.includedLines(TestResources.english).joinToString("\n")
        for (v in listOf("1.7.0", "42", "Android 15", "Google Pixel 9", "es", "coach_network")) assertTrue(v, lines.contains(v))
        assertFalse(report(context = null)!!.includedLines(TestResources.english).joinToString().contains("coach_"))
    }

    @Test fun emailBodyCarriesTheSameReportWithoutTheReplyAddress() {
        val mail = full.mail(TestResources.english)
        assertEquals("support@mivuapp.com", mail.to)
        assertTrue(mail.subject, mail.subject.startsWith("[Bug] Mivu 1.7.0 (42)"))
        assertTrue(mail.body.contains("It broke"))
        for (line in full.includedLines(TestResources.english)) assertTrue(line, mail.body.contains(line))
        assertFalse(mail.body.contains("a@b.co"))
    }

    @Test fun contextFromTurnState() {
        assertEquals(FeedbackContext.CoachNetwork, FeedbackContext.of(com.yakov103.mivu.diary.CoachTurnState.waitingForNetwork))
        assertEquals(FeedbackContext.CoachSession, FeedbackContext.of(com.yakov103.mivu.diary.CoachTurnState.waitingForConnection))
        assertEquals(FeedbackContext.CoachOther, FeedbackContext.of(com.yakov103.mivu.diary.CoachTurnState.needsRetry))
        assertEquals(FeedbackContext.CoachNetwork, FeedbackContext.fromCode("coach_network")); assertNull(FeedbackContext.fromCode("x"))
    }

    @Test fun sendPostsJsonAndAccepts204Only() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var status = 204
        var seen = JSONObject()
        server.createContext("/feedback") { ex ->
            seen = JSONObject(ex.requestBody.readBytes().decodeToString()); ex.sendResponseHeaders(status, -1); ex.close()
        }
        server.start()
        val url = "http://127.0.0.1:${server.address.port}/feedback"
        try {
            assertTrue(Feedback.send(full, url))
            assertEquals("It broke", seen.getString("message")); assertEquals("a@b.co", seen.getString("email"))
            for (s in listOf(200, 400, 413, 500)) { status = s; assertFalse("$s", Feedback.send(full, url)) }
        } finally { server.stop(0) }
        assertFalse(Feedback.send(full, url)) // nothing listening
    }

    @Test fun endpointIsTheReportsWorker() = assertEquals("https://reports.mivuapp.com/feedback", MivuLinks.FEEDBACK_URL)

    // The form: a failed send keeps the text; a good one clears it; opening a mail draft never counts as sent.
    private fun form(send: suspend (FeedbackReport) -> Boolean) = FeedbackForm(FeedbackKind.Bug, null, d, send).also {
        it.message = "Synthetic problem"; it.email = "a@b.co"
    }

    @Test fun submitSendsThenClears() = runBlocking {
        var sends = 0
        val f = form { sends++; true }
        assertTrue(f.canSend); f.submit()
        assertEquals(1, sends); assertEquals(FeedbackPhase.Sent, f.phase); assertEquals("", f.message); assertEquals("", f.email)
    }

    @Test fun failedSendKeepsTheTextAndAllowsRetry() = runBlocking {
        var ok = false
        val f = form { ok }
        f.submit()
        assertEquals(FeedbackPhase.Failed, f.phase); assertEquals("Synthetic problem", f.message); assertTrue(f.canSend)
        ok = true; f.submit()
        assertEquals(FeedbackPhase.Sent, f.phase)
    }

    @Test fun invalidFieldsCannotSend() {
        val f = form { true }
        f.message = " "; assertFalse(f.canSend)
        f.message = "x"; f.email = "nope"; assertFalse(f.canSend); assertTrue(f.emailInvalid)
        f.email = ""; assertTrue(f.canSend); assertFalse(f.emailInvalid)
    }

    @Test fun mailOutcomeNeverReachesSent() {
        val f = form { true }
        f.mailOpened(true); assertEquals(FeedbackPhase.Editing, f.phase); assertEquals("Synthetic problem", f.message)
        f.mailOpened(false); assertEquals(FeedbackPhase.MailUnavailable, f.phase)
    }

    @Test fun draftSurvivesLeavingTheScreen() {
        FeedbackForm(FeedbackKind.Idea, null, d) { true }.also { it.message = "kept" }
        assertEquals("kept", FeedbackForm(FeedbackKind.Bug, null, d) { true }.message)
        FeedbackDraft.clear()
    }
}
