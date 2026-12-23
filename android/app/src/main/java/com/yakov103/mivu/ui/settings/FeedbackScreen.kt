package com.yakov103.mivu.ui.settings

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.R
import com.yakov103.mivu.ui.typedTextStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Opens [intent], false when no app handles it. */
internal fun Context.tryStart(intent: Intent) = try { startActivity(intent); true } catch (_: ActivityNotFoundException) { false }

/**
 * iOS `FeedbackView`: a bug, idea or question with the app and device details it sends. A failed send keeps the text and
 * offers a prefilled email; without an email app the address can be copied or shared.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FeedbackScreen(
    kind: FeedbackKind,
    context: FeedbackContext?,
    onBack: () -> Unit,
    send: suspend (FeedbackReport) -> Boolean = { report -> withContext(Dispatchers.IO) { Feedback.send(report) } },
    openMail: ((Intent) -> Boolean)? = null,
) {
    val app = LocalContext.current
    val resources = LocalResources.current
    val form = remember { FeedbackForm(kind, context, FeedbackDiagnostics.current(app), send) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val mail = { report: FeedbackReport? -> report?.let { form.mailOpened((openMail ?: app::tryStart)(it.mail(resources).intent())) } }
    LaunchedEffect(form.phase) {
        if (form.phase == FeedbackPhase.Sent) { delay(1_500); onBack() }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.feedback_title), Modifier.semantics { heading() }) },
                navigationIcon = { BackButton(onBack) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            Surface(Modifier.imePadding(), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val status = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    when (form.phase) {
                        FeedbackPhase.Sent -> Text(stringResource(R.string.feedback_sent), status.testTag("feedbackSent").heightIn(min = 48.dp), color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                        else -> {
                            if (form.phase == FeedbackPhase.Failed) Text(stringResource(R.string.feedback_failed), status.testTag("feedbackError"), color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                            if (form.phase == FeedbackPhase.MailUnavailable) {
                                Text(stringResource(R.string.feedback_no_mail), status, style = MaterialTheme.typography.bodyMedium)
                                Text(stringResource(R.string.feedback_email_us, MivuLinks.REPORT_EMAIL), Modifier.testTag("feedbackAddress"), style = MaterialTheme.typography.bodyMedium)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton({
                                        val label = resources.getString(R.string.mivu_address)
                                        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(label, MivuLinks.REPORT_EMAIL))) }
                                    },
                                        Modifier.heightIn(min = 48.dp).testTag("feedbackCopyAddress")) { Text(stringResource(R.string.copy_address)) }
                                    TextButton({ form.report?.let { app.tryStart(it.mail(resources).shareIntent(resources)) } }, Modifier.heightIn(min = 48.dp).testTag("feedbackShare")) { Text(stringResource(R.string.share)) }
                                }
                            }
                            Button({ scope.launch { form.submit() } }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("feedbackSend"), enabled = form.canSend) {
                                if (form.phase == FeedbackPhase.Sending) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary)
                                Text(stringResource(if (form.phase == FeedbackPhase.Failed) R.string.try_again else R.string.send), Modifier.padding(start = 8.dp))
                            }
                            if (form.phase == FeedbackPhase.Failed) TextButton({ mail(form.report) }, Modifier.heightIn(min = 48.dp).testTag("feedbackEmailFallback")) {
                                Text(stringResource(R.string.feedback_by_email))
                            }
                        }
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Chips wrap, so the three choices stay whole at the largest text size.
            FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FeedbackKind.entries.forEach { option ->
                    FilterChip(option == form.kind, { form.kind = option }, { Text(stringResource(option.title)) },
                        Modifier.heightIn(min = 48.dp).semantics { role = Role.RadioButton }.testTag("feedbackKind${option.name}"))
                }
            }
            OutlinedTextField(form.message, { form.message = it }, Modifier.fillMaxWidth().testTag("feedbackMessage"), textStyle = typedTextStyle(), minLines = 5, maxLines = 10,
                label = { Text(stringResource(R.string.feedback_message)) }, placeholder = { Text(stringResource(form.kind.prompt)) }, isError = form.overLimit,
                supportingText = if (form.count > FeedbackReport.MESSAGE_LIMIT - 400) {
                    { Text(pluralStringResource(R.plurals.feedback_count, FeedbackReport.MESSAGE_LIMIT, form.count, FeedbackReport.MESSAGE_LIMIT),
                        Modifier.testTag("feedbackCount")) }
                } else null)
            OutlinedTextField(form.email, { form.email = it }, Modifier.fillMaxWidth().testTag("feedbackEmail"), singleLine = true,
                label = { Text(stringResource(R.string.feedback_email)) }, isError = form.emailInvalid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                supportingText = { Text(stringResource(if (form.emailInvalid) R.string.feedback_email_invalid else R.string.feedback_email_hint)) })
            GroupHeader(stringResource(R.string.feedback_included))
            // The reassurance comes first, so it stays in view when large text pushes the details down.
            Footnote(stringResource(R.string.feedback_no_diary))
            Text(form.includedLines(resources).joinToString(" · "), Modifier.testTag("feedbackIncluded"), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
