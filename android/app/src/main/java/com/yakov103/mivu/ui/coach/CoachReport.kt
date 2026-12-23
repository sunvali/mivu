package com.yakov103.mivu.ui.coach

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalResources
import android.content.res.Resources
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.R
import com.yakov103.mivu.ui.settings.MivuLinks
import com.yakov103.mivu.ui.typedTextStyle
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The saved and sent reason stays English; the value is what the dialog shows for it. */
internal val REPORT_REASONS = mapOf("Harmful or unsafe" to R.string.coach_report_harmful, "Wrong or misleading" to R.string.coach_report_wrong, // not shown: what the report sends
    "Offensive or inappropriate" to R.string.coach_report_offensive, "Something else" to R.string.coach_report_other) // not shown: what the report sends

/**
 * Coach reply reports kept on this phone, one JSON line each: turn ID, reason, note, time. Not diary data, so not in the
 * archive; filesDir moves with a device transfer and stays out of cloud backup (data_extraction_rules).
 */
object CoachReports {
    internal const val MAX_LINES = 200
    internal const val MAX_BYTES = 256 * 1024L

    fun file(context: Context) = File(context.filesDir, "coach-reports.jsonl")

    /** Appends and syncs one report; throws when it could not be written. */
    fun save(context: Context, turnID: UUID, reason: String, note: String, at: Instant = Instant.now()) =
        append(file(context), JSONObject().put("turnID", turnID.toString()).put("reason", reason).put("note", note).put("at", at.toString()))

    /** Saved reports, oldest first, skipping a line torn by a crash mid-write. */
    fun read(file: File): List<JSONObject> =
        if (file.exists()) file.readLines().mapNotNull { runCatching { JSONObject(it) }.getOrNull() } else emptyList()

    /** Appends one line; past [MAX_LINES] or [MAX_BYTES] the file is rewritten to its newest lines through a temp file. */
    internal fun append(file: File, line: JSONObject) {
        val torn = file.length() > 0 && RandomAccessFile(file, "r").use { it.seek(it.length() - 1); it.read() != '\n'.code }
        FileOutputStream(file, true).use { it.write("${if (torn) "\n" else ""}$line\n".toByteArray()); it.fd.sync() }
        val lines = file.readLines().filter { it.isNotBlank() }
        if (lines.size <= MAX_LINES && file.length() <= MAX_BYTES) return
        var kept = read(file).takeLast(MAX_LINES).map { it.toString() }
        while (kept.size > 1 && kept.sumOf { it.toByteArray().size + 1L } > MAX_BYTES) kept = kept.drop(1)
        val temp = File(file.parentFile, "${file.name}.tmp")
        FileOutputStream(temp).use { out -> out.write(kept.joinToString("") { "$it\n" }.toByteArray()); out.fd.sync() }
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    /** What leaves the phone: the reply's text, the reason, the person's note and the app version; nothing from the diary. */
    fun body(reply: String, reason: String, note: String, app: String): JSONObject =
        // The worker's limits (mivu-infra reports/worker.js); over them it refuses, and the report would leave the app as an email.
        JSONObject().put("reply", reply.take(8_000)).put("reason", reason).put("note", note.trim().take(2_000)).put("app", app.take(40))

    /** Posts [body] to Mivu's report inbox; false when it was not accepted, so the dialog can fall back to email. */
    fun send(body: JSONObject, url: String = MivuLinks.REPORT_URL): Boolean = postJson(url, body) { it in 200..299 }
}

/** POSTs [body] as JSON; true when the status is [accepted], false on any other status or network failure. */
internal fun postJson(url: String, body: JSONObject, accepted: (Int) -> Boolean): Boolean = try {
    val conn = URL(url).openConnection() as HttpURLConnection
    try {
        conn.requestMethod = "POST"
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        accepted(conn.responseCode)
    } finally {
        conn.disconnect()
    }
} catch (_: IOException) {
    false
}

@VisibleForTesting internal var sendReportForTest: ((JSONObject) -> Boolean)? = null

/** An email draft to Mivu with the reason, the person's note and only the reply's text; the person sends it. */
fun reportIntent(reply: String, reason: String, note: String): Intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
    .putExtra(Intent.EXTRA_EMAIL, arrayOf(MivuLinks.REPORT_EMAIL))
    .putExtra(Intent.EXTRA_SUBJECT, "Mivu Coach reply report") // not shown: the email Mivu reads
    .putExtra(Intent.EXTRA_TEXT, "Reason: $reason\n" + (if (note.isBlank()) "" else "Note: ${note.trim()}\n") + "\nCoach reply:\n$reply") // not shown: the email Mivu reads

/** The same report through any app that can send text, for phones without an email app. */
fun reportShareIntent(resources: Resources, reply: String, reason: String, note: String): Intent =
    Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtras(reportIntent(reply, reason, note)),
        resources.getString(R.string.coach_report_send_title))

@VisibleForTesting internal var startEmailForTest: ((Intent) -> Unit)? = null

/**
 * Report reply: pick a reason, optionally add a note, then Report saves the report on this phone and sends it to Mivu
 * without leaving the app (Play's AI-generated content policy). If it can't be sent, an email draft opens instead;
 * without an email app the saved report stays and the dialog offers the address to copy or a share sheet.
 */
@Composable
fun ReportReplyDialog(turnID: UUID, reply: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val addressLabel = stringResource(R.string.mivu_address)
    var reason by rememberSaveable { mutableStateOf<String?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    var noEmailApp by rememberSaveable { mutableStateOf(false) }
    var sent by rememberSaveable { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) } // not saveable: a recreated dialog has no send in flight
    val report = report@{
        val chosen = reason ?: return@report
        saving = true
        scope.launch {
            val saved = try {
                withContext(Dispatchers.IO) { CoachReports.save(context, turnID, chosen, note.trim()) }
                true
            } catch (_: Exception) {
                false
            }
            failed = !saved
            if (!saved) { saving = false; return@launch }
            val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
            val body = CoachReports.body(reply, chosen, note, "Android $version")
            sent = withContext(Dispatchers.IO) { sendReportForTest?.invoke(body) ?: CoachReports.send(body) }
            saving = false
            if (sent) return@launch
            val intent = reportIntent(reply, chosen, note)
            try {
                startEmailForTest?.invoke(intent) ?: context.startActivity(intent)
                onDismiss()
            } catch (_: android.content.ActivityNotFoundException) {
                noEmailApp = true
            }
        }
        Unit
    }
    if (sent) AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.coach_report_sent)) },
        text = { Text(stringResource(R.string.coach_report_thanks)) },
        confirmButton = { TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.done)) } },
    ) else if (noEmailApp) AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.coach_report_saved)) },
        text = { Text(stringResource(R.string.coach_report_no_email, MivuLinks.REPORT_EMAIL)) },
        confirmButton = { TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.done)) } },
        dismissButton = {
            TextButton({ scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(addressLabel, MivuLinks.REPORT_EMAIL))) } },
                Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.copy_address)) }
            TextButton({ context.startActivity(reportShareIntent(resources, reply, reason.orEmpty(), note)); onDismiss() },
                Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.share)) }
        },
    ) else AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ic_flag), contentDescription = null) },
        title = { Text(stringResource(R.string.coach_report_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.coach_report_detail))
                Column(Modifier.selectableGroup()) {
                    REPORT_REASONS.forEach { (option, label) ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(option == reason, role = Role.RadioButton) { reason = option },
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RadioButton(option == reason, onClick = null)
                            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth().testTag("reportNote"), textStyle = typedTextStyle(), label = { Text(stringResource(R.string.coach_report_note)) })
                if (failed) Text(stringResource(R.string.coach_report_failed), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(report, Modifier.heightIn(min = 48.dp), enabled = reason != null && !saving) { Text(stringResource(if (saving) R.string.coach_report_sending else R.string.coach_report_button)) } },
        dismissButton = { TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
    )
}
