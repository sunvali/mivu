package com.yakov103.mivu.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.yakov103.mivu.R

/**
 * An M3 full-screen dialog for a capture draft: Close and Save in the top bar, a scrolling column, and "Discard changes?"
 * on Close or back while [dirty]. Nothing can leave while [saving]. Failures show in [snackbar] when given.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureDialog(
    title: String,
    closeTag: String,
    saveTag: String,
    canSave: Boolean,
    saving: Boolean,
    dirty: Boolean,
    discardMessage: String?,
    onClose: () -> Unit,
    onSave: () -> Unit,
    snackbar: SnackbarHostState? = null,
    discardTitle: String = stringResource(R.string.composer_discard_title),
    /** A text Save, as the Progress editors; capture screens keep the filled button. */
    textSave: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var showDiscard by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val close = { focus.clearFocus(); if (dirty) showDiscard = true else onClose() }
    BackHandler { if (!saving) close() }
    DialogSystemBarIcons()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { WholeWords(title, Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(close, Modifier.testTag(closeTag), enabled = !saving) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.cancel))
                    }
                },
                actions = {
                    val savingLabel = stringResource(R.string.composer_saving)
                    val label = @Composable {
                        // The label keeps its space under the spinner, so the button does not change size.
                        Box(contentAlignment = Alignment.Center) {
                            Text(stringResource(R.string.save), if (saving) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier)
                            if (saving) CircularProgressIndicator(Modifier.size(18.dp).semantics { contentDescription = savingLabel }, strokeWidth = 2.dp)
                        }
                    }
                    val save = { focus.clearFocus(); onSave() }
                    if (textSave) TextButton(save, Modifier.padding(end = 4.dp).heightIn(min = 48.dp).testTag(saveTag), enabled = canSave && !saving) { label() }
                    else Button(save, Modifier.padding(end = 8.dp).testTag(saveTag), enabled = canSave && !saving) { label() }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        snackbarHost = { snackbar?.let { SnackbarHost(it) } },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }

    if (showDiscard) {
        AlertDialog(
            onDismissRequest = { showDiscard = false },
            title = { Text(discardTitle) },
            text = discardMessage?.let { { Text(it) } },
            confirmButton = {
                TextButton({ showDiscard = false; onClose() }) { Text(stringResource(R.string.composer_discard), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ showDiscard = false }) { Text(stringResource(R.string.keep_editing)) } },
        )
    }
}

/** A full-screen dialog's own window draws behind the system bars: give them the app's light or dark icons. */
@Composable
fun DialogSystemBarIcons() {
    val view = LocalView.current
    val lightBars = MaterialTheme.colorScheme.background.luminance() > 0.5f
    SideEffect {
        (view.parent as? DialogWindowProvider)?.window?.let {
            WindowCompat.getInsetsController(it, view).run { isAppearanceLightStatusBars = lightBars; isAppearanceLightNavigationBars = lightBars }
        }
    }
}

/** A title that shrinks until its longest word fits on a line, so large text never breaks inside one. */
@Composable
private fun WholeWords(text: String, modifier: Modifier) = BoxWithConstraints {
    val style = LocalTextStyle.current
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val widest = text.split(' ').maxOf { measurer.measure(it, style).size.width }
    val scale = minOf(1f, constraints.maxWidth.toFloat() / maxOf(widest, 1))
    // In pixels: Android scales large text less the larger it is, so a share of the sp is not that share of the width.
    fun TextUnit.shrunk() = with(density) { (toPx() * scale * 0.98f).toSp() }
    Text(text, modifier, style = if (scale < 1f) style.copy(fontSize = style.fontSize.shrunk(), lineHeight = style.lineHeight.shrunk()) else style)
}
