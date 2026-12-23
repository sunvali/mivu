package com.yakov103.mivu.ui.progress

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.progress.WeeklyLetter
import com.yakov103.mivu.progress.text
import com.yakov103.mivu.ui.settings.MivuLinks
import com.yakov103.mivu.ui.settings.reportsDirectory
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.MorningKeys
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Port of ios/Mivu/Progress/WeeklyLetterViews.swift.

/** "Pip wrote you a letter": the content of a card on Progress and of a row in the morning check-in, which read it as one button. */
@Composable
internal fun WeeklyLetterRow(letter: WeeklyLetter, modifier: Modifier = Modifier) {
    Row(modifier.heightIn(min = 48.dp).testTag("pipLetter"), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // At the largest text sizes the words need the whole row.
        if (LocalDensity.current.fontScale < 1.5f) PipBesideText()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.pip_letter_wrote), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(letter.dates(LocalResources.current), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Pip beside his own words. */
@Composable
internal fun PipBesideText() {
    Image(painterResource(R.drawable.pip_preview), contentDescription = null, Modifier.size(44.dp))
}

/** The letter, with Share. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WeeklyLetterSheet(letter: WeeklyLetter, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picture = rememberGraphicsLayer()
    var sharing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val unit = remember { DiaryRepository.preferences(context).getString(MorningKeys.UNIT, null) ?: "kg" }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background) {
        WeeklyLetterPicture(letter, picture)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // A letter, not a banner: on a tablet it keeps a page's width.
            val page = Modifier.widthIn(max = 520.dp)
            WeeklyLetterPaper(letter.dates(LocalResources.current), letter.lines, unit, page)
            Button({
                sharing = true
                failed = false
                scope.launch {
                    try { share(context, picture) } catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true } finally { sharing = false }
                }
            }, page.fillMaxWidth().heightIn(min = 48.dp).testTag("sharePipLetter"), enabled = !sharing) {
                Icon(painterResource(R.drawable.ic_share), contentDescription = null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.pip_letter_share))
            }
            Text(stringResource(if (failed) R.string.pip_letter_share_failed else R.string.pip_letter_share_note),
                page.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

/** The letter itself: in the sheet with every line, and as the shared picture ([branded]) with the lines that may leave the phone. */
@Composable
private fun WeeklyLetterPaper(dates: String, lines: List<WeeklyLetter.Line>, unit: String, modifier: Modifier = Modifier, branded: Boolean = false) {
    val context = LocalContext.current
    val resources = LocalResources.current
    // An approved sticker still. Pip's artwork never flips.
    val pip = remember { context.assets.open("stickers/love-it.png").use(BitmapFactory::decodeStream).asImageBitmap() }
    ProgressCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(pip, contentDescription = null, Modifier.size(132.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.pip_letter_heading), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(dates, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("pipLetterText"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                lines.forEach { Text(it.text(resources, unit), style = MaterialTheme.typography.bodyLarge) }
                Text(stringResource(R.string.pip_letter_signature), Modifier.align(Alignment.End), style = MaterialTheme.typography.titleMedium,
                    fontStyle = FontStyle.Italic, fontWeight = FontWeight.SemiBold)
            }
            if (branded) {
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Mivu", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                    Text("mivuapp.com", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) // not shown: a web address
                }
            }
        }
    }
}

/**
 * Records the picture into [into] without showing it. Drawn the same on every phone: one width, one text size, light colours;
 * only the language and its direction follow the app.
 */
@Composable
private fun WeeklyLetterPicture(letter: WeeklyLetter, into: GraphicsLayer) {
    CompositionLocalProvider(LocalDensity provides Density(3f, 1f)) {
        MivuTheme(dark = false) {
            Box(Modifier.clearAndSetSemantics {}
                .layout { measurable, _ ->
                    val placeable = measurable.measure(Constraints.fixedWidth(408.dp.roundToPx()))
                    layout(0, 0) { placeable.place(0, 0) }
                }
                .drawWithContent { into.record { this@drawWithContent.drawContent() } }
                .background(MaterialTheme.colorScheme.background).padding(24.dp)) {
                WeeklyLetterPaper(letter.dates(LocalResources.current), letter.sharedLines, unit = "kg", branded = true)
            }
        }
    }
}

private suspend fun share(context: Context, picture: GraphicsLayer) {
    val bitmap = picture.toImageBitmap().asAndroidBitmap()
    val file = File(reportsDirectory(context), "Pip-letter.png")
    withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.reports", file)
    val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_TEXT, context.getString(R.string.pip_letter_share_message) + " " + MivuLinks.SHARE_LETTER_URL)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uri) // lets the share sheet itself show the picture
    context.startActivity(Intent.createChooser(send, null))
}
