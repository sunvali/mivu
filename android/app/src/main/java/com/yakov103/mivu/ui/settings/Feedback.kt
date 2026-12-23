package com.yakov103.mivu.ui.settings

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.CoachTurnState
import com.yakov103.mivu.locale
import com.yakov103.mivu.ui.coach.postJson
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONObject

// Port of iOS Feedback.swift and FeedbackForm.

/** The name is also the English tag in the email subject and the test tags. */
enum class FeedbackKind(@StringRes val title: Int, @StringRes val prompt: Int) {
    Bug(R.string.feedback_bug, R.string.feedback_bug_prompt),
    Idea(R.string.feedback_idea, R.string.feedback_idea_prompt),
    Question(R.string.feedback_question, R.string.feedback_question_prompt),
}

/** A closed set of codes, so a report never carries raw error text or diary content. */
enum class FeedbackContext(val code: String) {
    CoachNetwork("coach_network"), CoachSession("coach_session"), CoachOther("coach_other");

    companion object {
        fun of(state: CoachTurnState) = when (state) {
            CoachTurnState.waitingForNetwork -> CoachNetwork
            CoachTurnState.waitingForConnection -> CoachSession
            else -> CoachOther
        }
        fun fromCode(code: String?) = entries.firstOrNull { it.code == code }
    }
}

data class FeedbackDiagnostics(val appVersion: String, val build: String, val os: String, val device: String, val language: String) {
    fun lines(resources: Resources, context: FeedbackContext?) = listOf("Mivu $appVersion ($build)", os,
        resources.getString(R.string.feedback_device, device), resources.getString(R.string.feedback_language, language)) +
        listOfNotNull(context?.let { resources.getString(R.string.feedback_coach_error, it.code) })

    companion object {
        // The os value names the platform: the shared JSON has no platform field and the inbox is shared with iPhone reports.
        fun current(context: Context): FeedbackDiagnostics {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val model = Build.MODEL.let { if (it.startsWith(Build.MANUFACTURER, ignoreCase = true)) it else "${Build.MANUFACTURER} $it" }
            return FeedbackDiagnostics(info.versionName ?: "?", info.longVersionCode.toString(), "Android ${Build.VERSION.RELEASE}",
                model, context.resources.locale.language)
        }
    }
}

class FeedbackReport private constructor(
    val kind: FeedbackKind, val message: String, val email: String?, private val diagnostics: FeedbackDiagnostics,
    val context: FeedbackContext?,
) {
    val language get() = diagnostics.language

    /** Everything sent besides what the person typed; shown on screen and appended to the email. */
    fun includedLines(resources: Resources) = diagnostics.lines(resources, context)

    /** The same field names as iOS `FeedbackReport`; email and context are left out when empty. */
    fun json(): JSONObject = JSONObject().put("kind", kind.name.lowercase()).put("message", message).apply {
        email?.let { put("email", it) }
        put("appVersion", diagnostics.appVersion).put("build", diagnostics.build).put("os", diagnostics.os)
        put("device", diagnostics.device).put("language", diagnostics.language)
        context?.let { put("context", it.code) }
    }

    /** The fallback draft; the reply address stays out because a draft replies to its own sender. */
    fun mail(resources: Resources) = MailDraft(MivuLinks.REPORT_EMAIL,
        // English on purpose: the inbox sorts on these.
        "[${kind.name}] Mivu ${diagnostics.appVersion} (${diagnostics.build}), ${diagnostics.os}",
        "$message\n\n---\n${includedLines(resources).joinToString("\n")}")

    companion object {
        /** UTF-16 units, and the email rule below, match the server's checks (mivu-infra `reports/worker.js`). */
        const val MESSAGE_LIMIT = 4000
        private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")

        fun validEmail(email: String) = email.isEmpty() || (email.length <= 254 && EMAIL.matches(email))

        /** Trims message and email; an empty email becomes null. Null when the message or email is invalid. */
        fun of(kind: FeedbackKind, message: String, email: String, diagnostics: FeedbackDiagnostics, context: FeedbackContext?): FeedbackReport? {
            val text = message.trim()
            val address = email.trim()
            if (text.isEmpty() || text.length > MESSAGE_LIMIT || !validEmail(address)) return null
            return FeedbackReport(kind, text, address.ifEmpty { null }, diagnostics, context)
        }
    }
}

data class MailDraft(val to: String, val subject: String, val body: String) {
    fun intent(): Intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
        .putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, body)

    /** The same draft through any app that can send text, for phones without an email app. */
    fun shareIntent(resources: Resources): Intent =
        Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtras(intent()), resources.getString(R.string.feedback_title))
}

object Feedback {
    /** Succeeds only on 204: a 200 can be a Wi-Fi login page rather than our server. */
    fun send(report: FeedbackReport, url: String = MivuLinks.FEEDBACK_URL) = postJson(url, report.json()) { it == 204 }
}

/** What the person typed, kept while the app runs so leaving the screen does not lose it. */
object FeedbackDraft {
    var message = ""
    var email = ""
    fun clear() { message = ""; email = "" }
}

enum class FeedbackPhase { Editing, Sending, Failed, Sent, MailUnavailable }

class FeedbackForm(kind: FeedbackKind, val context: FeedbackContext?, val diagnostics: FeedbackDiagnostics,
                   private val send: suspend (FeedbackReport) -> Boolean) {
    var kind by mutableStateOf(kind)
    private var typed by mutableStateOf(FeedbackDraft.message)
    private var address by mutableStateOf(FeedbackDraft.email)
    var message: String
        get() = typed
        set(value) { typed = value; FeedbackDraft.message = value }
    var email: String
        get() = address
        set(value) { address = value; FeedbackDraft.email = value }
    var phase by mutableStateOf(FeedbackPhase.Editing)
        private set

    /** Null while the fields are invalid. */
    val report get() = FeedbackReport.of(kind, message, email, diagnostics, context)
    val canSend get() = report != null && phase != FeedbackPhase.Sending
    val count get() = message.trim().length
    val overLimit get() = count > FeedbackReport.MESSAGE_LIMIT
    val emailInvalid get() = !FeedbackReport.validEmail(email.trim())
    /** Shown before anything is typed too, so the list never hides something that will be sent. */
    fun includedLines(resources: Resources) = diagnostics.lines(resources, context)

    suspend fun submit() {
        val report = report ?: return
        if (phase == FeedbackPhase.Sending) return
        phase = FeedbackPhase.Sending
        // A request already on the wire still arrives after the screen closes, so its draft is cleared either way.
        val sent = withContext(NonCancellable) { send(report).also { if (it) FeedbackDraft.clear() } }
        phase = if (sent) { message = ""; email = ""; FeedbackPhase.Sent } else FeedbackPhase.Failed
    }

    /** Opening a draft is not sending, so this never reaches [FeedbackPhase.Sent]. */
    fun mailOpened(opened: Boolean) { phase = if (opened) FeedbackPhase.Editing else FeedbackPhase.MailUnavailable }
}
