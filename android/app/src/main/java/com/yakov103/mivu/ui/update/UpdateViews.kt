package com.yakov103.mivu.ui.update

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.Bootstrap
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.ui.settings.DiaryArchiveSection
import com.yakov103.mivu.ui.settings.Footnote
import com.yakov103.mivu.ui.settings.rateMivu
import com.yakov103.mivu.ui.settings.tryStart
import com.yakov103.mivu.ui.today.WhiteCard
import java.util.UUID
import kotlinx.coroutines.CoroutineScope

// Port of ios/Mivu/Diary/UpdateViews.swift. Google Play does not say which version it offers, so the card names none.

/** Below the intake card on Today while Google Play has offered a newer version for a week. */
@Composable
fun UpdateCard(onUpdate: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth().testTag("updateCard"), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(start = 20.dp, top = 8.dp, end = 8.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).padding(top = 8.dp).semantics(mergeDescendants = true) {}) {
                    Text(stringResource(R.string.update_card_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.update_card_message), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onDismiss, Modifier.testTag("updateCardDismiss")) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.update_hide), Modifier.size(20.dp))
                }
            }
            FilledTonalButton(onUpdate, Modifier.padding(top = 12.dp).heightIn(min = 48.dp)) { Text(stringResource(R.string.update_open_store)) }
        }
    }
}

/** Pip's one-time highlights after updating into a feature release. */
@Composable
fun WhatsNewCard(version: String, lines: List<Int>, onDone: () -> Unit, modifier: Modifier = Modifier) {
    WhiteCard(modifier.testTag("whatsNewCard")) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Image(painterResource(R.drawable.pip_preview), contentDescription = null, Modifier.size(56.dp))
                Text(stringResource(R.string.whats_new_title, version), Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            lines.forEach { line -> Highlight(line) }
            Button(onDone, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.whats_new_done)) }
        }
    }
}

@Composable
private fun Highlight(@StringRes line: Int) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Icon(painterResource(R.drawable.ic_auto_awesome), contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
    Text(stringResource(line), style = MaterialTheme.typography.bodyMedium)
}

/** Takes the app's place while the website's minimum is above this version. The diary stays reachable through export. */
@Composable
fun UpdateRequiredScreen(profileID: UUID?, repository: DiaryRepository, workScope: CoroutineScope) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp).testTag("updateRequired"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(painterResource(R.drawable.pip_preview), contentDescription = null, Modifier.size(112.dp))
            Text(stringResource(R.string.update_required_title), Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(stringResource(R.string.update_required_message), style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        Button({ rateMivu(context::tryStart) }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.update_open_store)) }
        if (profileID != null) {
            DiaryArchiveSection(profileID, repository, { (repository.bootstrapState.value as? Bootstrap.Ready)?.profileID }, onImported = {}, workScope,
                exportOnly = stringResource(R.string.update_required_export))
            Footnote(stringResource(R.string.update_required_export_note))
        }
    }
}
