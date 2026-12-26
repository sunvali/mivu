package com.yakov103.mivu.ui.coach

import com.yakov103.mivu.ui.today.isSideways
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.LayoutDirection
import com.yakov103.mivu.locale
import com.yakov103.mivu.ui.typedTextStyle
import kotlinx.coroutines.delay
import java.time.ZoneId
import java.text.NumberFormat
import com.yakov103.mivu.diary.CoachReply
import com.yakov103.mivu.connection.ModelNotice
import androidx.compose.animation.AnimatedVisibility
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.onClick
import com.yakov103.mivu.progress.PipNotice
import com.yakov103.mivu.progress.offer
import com.yakov103.mivu.progress.text
import com.yakov103.mivu.ui.today.tabular
import java.time.LocalTime
import com.yakov103.mivu.connection.AccountState
import com.yakov103.mivu.connection.CoachProvider
import com.yakov103.mivu.connection.ConnectionState
import com.yakov103.mivu.ui.settings.ChatGPTConnectButton
import com.yakov103.mivu.ui.settings.ChatGPTPlanHint
import com.yakov103.mivu.ui.settings.ConnectStyle
import com.yakov103.mivu.ui.settings.PlanCopy
import com.yakov103.mivu.ui.settings.PlanLearnMore
import com.yakov103.mivu.ui.settings.MivuLinks
import android.Manifest
import android.animation.ValueAnimator
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.CoachTurnState
import com.yakov103.mivu.pip.CompanionOutput
import com.yakov103.mivu.pip.CompanionRuntime
import com.yakov103.mivu.pip.CompanionSurface
import com.yakov103.mivu.pip.PipAssets
import com.yakov103.mivu.pip.PipCompanion
import com.yakov103.mivu.pip.PipGestureLibrary
import com.yakov103.mivu.pip.PipRigScene
import com.yakov103.mivu.ui.composer.MealComposerViewModel.Companion.MAX_PHOTOS
import com.yakov103.mivu.ui.composer.MealComposerViewModel.Companion.MAX_TEXT
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.decode
import com.yakov103.mivu.ui.today.isLargeText
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Port of the iOS Coach composer (ios/Mivu/Coach/CoachView.swift: companionStrip :311, composer :343, composerInput :411,
// starters :450, draftPhotos :529, replyBar :556) in the mockup's "Composer with drafts" layout.

/**
 * The docked composer: a model notice, Pip peeking over the tray with his bubble and the day chip, the tray with quick
 * prompts, the field (its quote, draft photos and camera) and one round action, and the footnote.
 */
@Composable
fun CoachComposer(
    model: CoachViewModel,
    focusRequester: FocusRequester,
    /** Opens the camera, or retakes the draft photo at the given path. */
    onOpenCamera: (String?) -> Unit,
    /** Without a camera the field offers the Photo Picker and photos have no Retake. */
    hasCamera: Boolean,
    modifier: Modifier = Modifier,
    voice: CoachVoiceInput = rememberCoachVoice(),
    connection: ConnectionState = ConnectionState(),
    onAgree: () -> Unit = {},
    onConnect: () -> Unit = {},
    /** The morning weigh-in bubble above Pip; hidden while the person types or speaks. */
    bubble: (@Composable () -> Unit)? = null,
    /** The day chip opens Today. */
    onSeeToday: () -> Unit = {},
    /** "Report this problem" under a failure Mivu could not recover from; opens the feedback form. */
    onReportProblem: (CoachTurnState) -> Unit = {},
    /** What Pip noticed today: his bubble says it and its offer leads the chips. [onOfferTapped] runs once the offer is sent. */
    notice: PipNotice? = null,
    onOfferTapped: () -> Unit = {},
    onUndoModel: () -> Unit = {},
    onDismissModelNotice: () -> Unit = {},
    preferences: CoachPreferences = rememberCoachPreferences(),
    tip: ReplyTip = rememberReplyTip(),
) {
    val draft by model.draft.collectAsStateWithLifecycle()
    val sending by model.sending.collectAsStateWithLifecycle()
    val importing by model.importing.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    val coachDay by model.coachDay.collectAsStateWithLifecycle()
    val pip by model.pip.collectAsStateWithLifecycle()
    val activity by model.activity.collectAsStateWithLifecycle()
    val companion by model.companion.collectAsStateWithLifecycle()
    val phase by voice.phase.collectAsStateWithLifecycle()
    val levels by voice.levels.collectAsStateWithLifecycle()
    val note by voice.note.collectAsStateWithLifecycle()
    var focused by remember { mutableStateOf(false) }
    val connected by model.connected.collectAsStateWithLifecycle()
    val timeline by model.timeline.collectAsStateWithLifecycle()
    val promptDiary by model.promptDiary.collectAsStateWithLifecycle()
    val large = isLargeText()
    val resources = LocalResources.current
    // Large text hides his greeting, so his observation stays on Today; without a connection the bubble asks for one.
    val noticed = notice?.takeIf { !large && connected }
    val offer = noticed?.offer(resources)
    val offerID = rememberSaveable(offer?.message) { UUID.randomUUID().toString() }
    val scope = rememberCoroutineScope()
    val sideways = isSideways()
    val shortWindow = LocalConfiguration.current.screenHeightDp < 480
    // Waiting photos on a short screen or at large text leave no room for Pip above the note field.
    val crowded = draft.photos.isNotEmpty() && (large || shortWindow)

    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val listen = { voice.start(model.draft.value.text, model::updateText) }
    // start() re-checks the grant, so a refusal shows the Settings note.
    val microphone = rememberLauncherForActivityResult(RequestPermission()) { listen() }
    // The picker needs at least two slots; the model keeps the cap and names any photo past it.
    val picker = rememberLauncherForActivityResult(PickMultipleVisualMedia(maxOf(2, MAX_PHOTOS - draft.photos.size))) { model.importPhotos(it) }
    // Leaving, backgrounding or covering Coach (the camera, a picker) pauses it: the microphone is released, the text stays.
    LifecycleResumeEffect(voice, model) { onPauseOrDispose { voice.stop() } }
    val view = LocalView.current
    val listening = stringResource(R.string.coach_listening)
    val stoppedListening = stringResource(R.string.coach_stopped_listening)
    var announced by remember { mutableStateOf(false) }
    LaunchedEffect(phase) {
        if (phase == CoachVoiceInput.Phase.Listening) view.announceForAccessibility(listening)
        else if (phase == CoachVoiceInput.Phase.Idle && announced) view.announceForAccessibility(stoppedListening)
        announced = phase == CoachVoiceInput.Phase.Listening
    }
    // The quick prompts step aside while the person composes, records, attaches, replies, sends, or answers Pip's question.
    val prompts = promptDiary?.takeIf {
        preferences.suggestionsEnabled && !draft.canSend && draft.text.isEmpty() && draft.reply == null &&
            phase == CoachVoiceInput.Phase.Idle && !sending && !timeline.hasOpenQuestion
    }?.let { diary ->
        QuickPrompts.choose(resources, QuickPromptInput(currentHour(diary.zone), diary, timeline.quickPromptLatest(diary.dayID), morningCardShowing = bubble != null,
            limit = (if (shortWindow || LocalDensity.current.fontScale >= 2f) 2 else 4) - (if (offer != null) 1 else 0), hidden = preferences.hidden,
            canSuggest = connection.provider != CoachProvider.onDevice))
    }
    // Sideways they give their place to typing, to large text and to the Connect button.
    val showsPrompts = prompts != null && (prompts.isNotEmpty() || offer != null) && !(sideways && (focused || large || !connected))
    val collapsed = preferences.suggestionsCollapsed
    val pipLine = { tipping: Boolean ->
        PipLine.current(resources, LocalTime.now().hour, coachDay?.mealsLogged == true, focused, connected, pip.processing, pip.withPhotos, pip.recovery,
            message ?: coachFailureDetail(pip.failureReason)?.takeIf { pip.turnState == CoachTurnState.needsRetry }?.let(resources::getString),
            pip.turnState, connection.provider == CoachProvider.onDevice, connection.nanoMissing,
            chips = showsPrompts && !collapsed, tip = tipping, notice = noticed?.text(resources))
            // At large sizes the greeting would crowd the conversation; status and errors still show.
            ?.takeUnless { large && (it is PipLine.Say || it is PipLine.Mood) }
            // The connection offer returns once the photos are sent; what went wrong always shows.
            ?.takeUnless { crowded && it !is PipLine.Problem }
    }
    // Taught once there are messages to reply to, never behind a status line. TalkBack replies from the message's actions instead.
    val teachesReply = timeline.exchanges.size >= 3 &&
        !context.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled
    val canTip = teachesReply && pipLine(true) == PipLine.replyTip
    LaunchedEffect(canTip) { if (canTip) tip.offer() }
    val line = pipLine(tip.showing && teachesReply)
    // A visit counts once the tip was on screen long enough to read, not when Coach was only passed through.
    var tipSeen by remember { mutableStateOf(false) }
    LaunchedEffect(line == PipLine.replyTip) {
        if (line != PipLine.replyTip || tipSeen) return@LaunchedEffect
        delay(1_500)
        tipSeen = true
        tip.seen()
    }
    // Not from `sending`, which a quick save turns on and off between two frames.
    LaunchedEffect(model) { model.saves.collect { tip.end(); onDismissModelNotice() } }
    val addPhotos = { if (hasCamera) onOpenCamera(null) else picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
    val use: (QuickPrompt) -> Unit = { prompt ->
        when (val action = prompt.action) {
            is QuickPrompt.Action.Fill -> { model.updateText(resources.getString(action.text)); focusRequester.requestFocus() }
            // The question waits in the box beside the photo; closing the camera without one leaves it to send as it is.
            is QuickPrompt.Action.Camera -> { model.updateText(resources.getString(action.text)); addPhotos() }
            is QuickPrompt.Action.Relog -> {
                model.relog(resources.getString(action.text, action.foods), CoachReply(CoachReply.Target.Meal(action.meal.id),
                    resources.getString(R.string.prompt_relog_quote, resources.getString(prompt.title), NumberFormat.getIntegerInstance(resources.locale).format(prompt.kcal))))
                focusRequester.requestFocus()
            }
            QuickPrompt.Action.Send -> { focus.clearFocus(); model.updateText(resources.getString(prompt.title)); model.send() }
        }
    }
    val inset = Modifier.padding(horizontal = 16.dp)
    val background = MaterialTheme.colorScheme.background
    // As iOS: the chat fades out under a 56 dp band, then the screen's background; no pointer input, so drags reach the list.
    Column(modifier.fillMaxWidth().testTag("coachComposer").drawBehind {
        drawRect(Brush.verticalGradient(0f to background.copy(alpha = 0f), (56.dp.toPx() / size.height).coerceAtMost(1f) to background))
    }.padding(top = 4.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        connection.modelNotice?.let { ModelNoticeBar(it, inset, onUndoModel, onDismissModelNotice) }
        val shownBubble = bubble?.takeIf { !focused && phase == CoachVoiceInput.Phase.Idle }
        // Sideways only words and buttons fit above the field, in one scrolling column.
        val wordsOnly = crowded || sideways && (large || shownBubble != null || line == PipLine.Connect)
        val pipWidth = if (large || sideways) 76.dp else 112.dp
        if (!sideways) shownBubble?.let { Box(inset) { it() } }
        // Pip stands on the left of the tray's flat top edge, never on the round button; his bubble and chip may run over
        // the button's column so short lines do not wrap (iOS #70).
        // Weighted, so the field is measured first: Pip's strip gives way to it, never the other way round.
        Column(inset.weight(1f, fill = false)) {
            Row(Modifier.weight(1f, fill = false), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // The artwork looks right and is never mirrored, so Pip stays on the left, facing his bubble.
                val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
                if (!wordsOnly && !mirrored) CoachPip(model, companion, pipWidth)
                Column(Modifier.weight(1f).then(if (wordsOnly) Modifier.verticalScroll(rememberScrollState()) else Modifier)) {
                    if (sideways) shownBubble?.invoke()
                    // Weighted, so the chip keeps its lines and a long problem scrolls above it.
                    Crossfade(line, if (wordsOnly) Modifier else Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), label = "pipLine") { shown ->
                        if (shown != null) PipBubble(shown, connection, onAgree, onConnect,
                            retry = pip.turnID?.let { id -> { model.retry(id) } }, working = activity != null,
                            report = pip.turnState?.let { state -> { onReportProblem(state) } }, connectFirst = sideways && large)
                    }
                    coachDay?.takeUnless { wordsOnly }?.let { DayChip(it.chip, onSeeToday) }
                }
                if (!wordsOnly && mirrored) CoachPip(model, companion, pipWidth)
            }
            // One tray holds the quick prompts and the field, so the shortcuts read as part of the input.
            val tray = RoundedCornerShape(30.dp)
            Column(Modifier.testTag("coachTray").background(MaterialTheme.colorScheme.surfaceContainerLow, tray)
                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), tray).padding(8.dp)) {
                AnimatedVisibility(showsPrompts && !collapsed) {
                    // His offer goes with his sentence, so it leads the row and cannot be hidden on its own.
                    val offerChip: (@Composable () -> Unit)? = offer?.let { { PipOfferChip(it.title) {
                        scope.launch { if (model.tell(it.message, UUID.fromString(offerID))) onOfferTapped() }
                    } } }
                    QuickPromptRow(offerChip, prompts.orEmpty(), { preferences.collapseSuggestions(true) }, use, { preferences.hide(it.id) }, model::mealPhoto)
                }
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Collapsed, the arrow sits beside the field so the tray shrinks to the field alone.
                    if (showsPrompts && collapsed) SuggestionsToggle(collapsed = true) { preferences.collapseSuggestions(false) }
                    // Typing stops listening, so later speech never overwrites typed words.
                    Box(Modifier.weight(1f)) {
                        Field(model, draft, sending, focusRequester, phase == CoachVoiceInput.Phase.Listening, levels,
                            onFocus = { focused = it; if (it) voice.stop() }, hasCamera = hasCamera, importing = importing,
                            onRetake = onOpenCamera.takeIf { hasCamera },
                            onAddPhotos = addPhotos)
                    }
                    // One round action: Stop while voice runs, the mic while the draft is empty, Send once there is something to send.
                    val stop = stringResource(R.string.coach_stop_listening)
                    val send = stringResource(R.string.send)
                    if (phase != CoachVoiceInput.Phase.Idle) FilledIconButton(voice::stop, Modifier.size(48.dp).semantics { contentDescription = stop },
                        colors = IconButtonDefaults.filledIconButtonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError)) {
                        if (phase == CoachVoiceInput.Phase.Preparing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onError)
                        else Icon(painterResource(R.drawable.ic_stop), contentDescription = null)
                    } else if (draft.canSend || sending) FilledIconButton({ focus.clearFocus(); model.send() },
                        Modifier.size(48.dp).semantics { contentDescription = send }, enabled = !sending && !importing) {
                        if (sending) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        else Icon(painterResource(R.drawable.ic_arrow_upward), contentDescription = null)
                    } else FilledTonalIconButton({
                        focus.clearFocus()
                        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen()
                        else microphone.launch(Manifest.permission.RECORD_AUDIO)
                    }, Modifier.size(48.dp), enabled = voice.available) {
                        Icon(painterResource(R.drawable.ic_mic), contentDescription = stringResource(R.string.coach_speak))
                    }
                }
            }
        }
        note?.let {
            Text(stringResource(it), inset.testTag("coachVoiceNote").semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (connected && connection.provider == CoachProvider.onDevice && connection.account == AccountState.planNotEligible) Row(
            inset.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(PlanCopy.ON_DEVICE), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            PlanLearnMore()
        }
        else if (connected && connection.provider == CoachProvider.onDevice) Text(
            stringResource(R.string.coach_on_device_note),
            inset.padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else if (connected) Footnote(inset)
    }
}

/** The hour on the diary's clock, re-read while the screen shows it. */
@Composable
private fun currentHour(zone: ZoneId): Int = produceState(LocalTime.now(zone).hour, zone) {
    while (true) { value = LocalTime.now(zone).hour; delay(30_000) }
}.value

/** iOS `modelNoticeBar`: what Coach runs on now, with Undo when there is something to go back to. */
@Composable
private fun ModelNoticeBar(notice: ModelNotice, modifier: Modifier, onUndo: () -> Unit, onDismiss: () -> Unit) {
    // A model's name never breaks across lines.
    val (to, from) = listOf(notice.to, notice.from).map { it.replace(' ', '\u00A0') }
    val text = if (notice.kind == ModelNotice.Kind.Reanswering) stringResource(R.string.model_notice_reanswering, to)
        else stringResource(R.string.model_notice_changed, to, from)
    val view = LocalView.current
    // TalkBack skips a live region that arrives with its text already in place.
    LaunchedEffect(text) { view.announceForAccessibility(text) }
    Surface(modifier.testTag("modelNotice"), shape = RoundedCornerShape(24.dp), color = MivuTheme.colors.summarySurface) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
            if (notice.undoSlug != null) TextButton(onUndo, Modifier.heightIn(min = 48.dp).testTag("modelNoticeUndo")) { Text(stringResource(R.string.undo)) }
            IconButton(onDismiss) {
                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.dismiss), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Pip in the Coach crop; the still preview space is kept while the rig loads, so the field does not jump. */
@Composable
private fun CoachPip(model: CoachViewModel, output: CompanionOutput, width: Dp) {
    val context = LocalContext.current
    val assets = produceState<Pair<PipRigScene, PipGestureLibrary>?>(null) {
        value = runCatching { PipAssets.load(context) }.getOrNull()
    }.value
    val scope = rememberCoroutineScope()
    val runtime = assets?.let { (scene, library) ->
        remember(scene) { CompanionRuntime(library, scene, scope, { System.nanoTime() / 1_000_000 }, Random.Default) }
    }
    if (runtime != null) PipCompanion(output, CompanionSurface.Coach, width, runtime, { if (!model.touchPip(it)) runtime.earTwitch() })
    else Spacer(Modifier.size(width, (width.value * 288.8f / 277.8f).roundToInt().dp)) // the rig's "coach" crop
}

/** Pip's speech (iOS pipBubble): the corner nearest Pip stays tight so the bubble reads as his. */
@Composable
private fun PipBubble(line: PipLine, connection: ConnectionState, onAgree: () -> Unit, onConnect: () -> Unit, retry: (() -> Unit)?,
    working: Boolean, report: (() -> Unit)?, connectFirst: Boolean) {
    val shape = AbsoluteRoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp)
    val action = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    Surface(Modifier.testTag("coachPipLine").semantics { liveRegion = LiveRegionMode.Polite }, shape = shape,
        color = MaterialTheme.colorScheme.surface, border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                when (line) {
                    is PipLine.Say -> Text(line.text)
                    is PipLine.Mood -> Text(stringResource(line.text))
                    is PipLine.Working -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Animations off: a still ring, as iOS's static circle.dotted.
                        if (ValueAnimator.areAnimatorsEnabled()) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        else CircularProgressIndicator({ 0.75f }, Modifier.size(16.dp).clearAndSetSemantics {}, strokeWidth = 2.dp)
                        Text(line.text)
                    }
                    is PipLine.Problem -> {
                        Text(line.text, Modifier.testTag("coachError"))
                        line.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (line.canRetry && retry != null) TextButton(retry, Modifier.heightIn(min = 48.dp), enabled = !working,
                            shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(horizontal = 4.dp)) { Text(stringResource(R.string.try_again), style = action) }
                        // Only Problem lines that offer a retry are needsRetry; waiting for the network or a sign-in is not a bug to report.
                        if (line.canRetry && report != null) TextButton(report, Modifier.heightIn(min = 48.dp).testTag("coachReportProblem"),
                            shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(horizontal = 4.dp)) { Text(stringResource(R.string.coach_report_problem), style = action) }
                    }
                    PipLine.Connect -> if (connection.account == AccountState.planNotEligible) {
                        Text(stringResource(PlanCopy.SHORT))
                        PlanLearnMore()
                    } else {
                        val button = @Composable { ChatGPTConnectButton(connection, onAgree, onConnect, title = R.string.coach_connect, style = ConnectStyle.Link) }
                        if (connectFirst) button() // the words below it scroll
                        if (connection.account != AccountState.planPermissionMissing) Text(stringResource(R.string.coach_connect_prompt))
                        ChatGPTPlanHint(connection)
                        if (!connectFirst) button()
                    }
                }
            }
        }
    }
}

/** "Today · 1,240 / 2,000 kcal": the logging day and its intake; opens Today. The tap area reaches 48 dp around the capsule. */
@Composable
private fun DayChip(chip: CoachDayChip, onSeeToday: () -> Unit) {
    val opensToday = stringResource(R.string.coach_opens_today)
    Surface(onSeeToday, Modifier.testTag("coachDate").semantics { contentDescription = chip.spoken; onClick(opensToday) { onSeeToday(); true } }
        .heightIn(min = 48.dp), shape = CircleShape, color = Color.Transparent) {
        Box(contentAlignment = Alignment.CenterStart) {
            Text(chip.text, Modifier.background(MivuTheme.colors.summarySurface, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium.tabular(), color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun Field(
    model: CoachViewModel,
    draft: CoachDraft,
    sending: Boolean,
    focusRequester: FocusRequester,
    listening: Boolean,
    levels: List<Float>,
    onFocus: (Boolean) -> Unit,
    hasCamera: Boolean,
    importing: Boolean,
    onRetake: ((String) -> Unit)?,
    onAddPhotos: () -> Unit,
) {
    // Local field state keeps the cursor; outside changes (a chip, a handoff, a send) put the caret at the end.
    var value by remember { mutableStateOf(TextFieldValue(draft.text, TextRange(draft.text.length))) }
    LaunchedEffect(draft.text) { if (value.text != draft.text) value = TextFieldValue(draft.text, TextRange(draft.text.length)) }
    var focused by remember { mutableStateOf(false) }
    var caret by remember { mutableStateOf(0) }
    LaunchedEffect(focused, caret, listening) { model.reportComposer(focused, listening, caret) }
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier.fillMaxWidth().testTag("coachField").clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), shape),
    ) {
        draft.reply?.let { CoachReplyBar(it, model::cancelReply) }
        if (draft.photos.isNotEmpty() || importing) DraftPhotos(draft.photos, enabled = !sending, onRemove = model::removePhoto, onRetake,
            preparing = if (importing) 1 else 0, inset = 12.dp)
        Row(verticalAlignment = Alignment.Bottom) {
            BasicTextField(
                value,
                // Clamped as the model clamps, so the field never shows text that would not be sent.
                onValueChange = { next ->
                    value = if (next.text.length <= MAX_TEXT) next else TextFieldValue(next.text.take(MAX_TEXT), TextRange(MAX_TEXT))
                    model.updateText(value.text)
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).padding(start = 16.dp, top = 12.dp, bottom = 12.dp)
                    .focusRequester(focusRequester).onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }.testTag("coachInput"),
                enabled = !sending,
                textStyle = typedTextStyle().merge(MaterialTheme.typography.bodyLarge).copy(color = MaterialTheme.colorScheme.onSurface),
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
                // Grows to four lines (three at large sizes), then scrolls inside the field.
                maxLines = if (isLargeText()) 3 else 4,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                // Pip's eyes follow where the last line ends across the field, 0...60, as iOS caretSignal.
                onTextLayout = { layout ->
                    val width = layout.size.width
                    val last = layout.lineCount - 1
                    // A Hebrew paragraph starts at the right, so its caret moves leftward.
                    val end = if (layout.getParagraphDirection(value.text.length) == ResolvedTextDirection.Rtl) layout.getLineLeft(last) else layout.getLineRight(last)
                    caret = if (width == 0 || value.text.isEmpty()) 0
                    else (end / width * 60).roundToInt().coerceIn(0, 60)
                },
                decorationBox = { inner ->
                    Box {
                        if (value.text.isEmpty() && !listening) Text(
                            stringResource(if (draft.photos.isEmpty()) R.string.coach_placeholder else R.string.coach_placeholder_photos), style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        inner()
                    }
                },
            )
            if (listening) Wave(levels, Modifier.padding(start = 4.dp, bottom = 16.dp))
            IconButton(onAddPhotos, Modifier.size(48.dp), enabled = !sending && draft.photos.size < MAX_PHOTOS) {
                Icon(painterResource(if (hasCamera) R.drawable.ic_photo_camera else R.drawable.ic_photo_library),
                    contentDescription = stringResource(if (hasCamera) R.string.coach_add_photos else R.string.camera_choose_photos), Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun rememberCoachVoice(): CoachVoiceInput {
    val context = LocalContext.current.applicationContext
    return remember(context) { CoachVoiceInput(context) }
}

/** iOS waveImage: three rounded bars that follow the microphone level; still at mid height with animations off. */
@Composable
private fun Wave(levels: List<Float>, modifier: Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val still = !ValueAnimator.areAnimatorsEnabled()
    Canvas(modifier.size(16.dp)) {
        val bar = 3.dp.toPx()
        levels.forEachIndexed { index, level ->
            val height = 4.dp.toPx() + (if (still) 0.5f else level) * (size.height - 4.dp.toPx())
            drawRoundRect(color, Offset(index * 6.dp.toPx(), (size.height - height) / 2), Size(bar, height), CornerRadius(bar / 2))
        }
    }
}

/** Wider than iOS's 60: the 48 dp remove target must leave the middle of the photo to Retake, never delete it. */
private val THUMB = 88.dp

/**
 * Photos waiting to be sent, as tiles with a remove badge (iOS draftPhotos), so they read as part of the message. Tapping a
 * tile retakes it; without [onRetake] (no camera, the share sheet) it is only a picture.
 */
@Composable
internal fun DraftPhotos(photos: List<String>, enabled: Boolean, onRemove: (String) -> Unit, onRetake: ((String) -> Unit)?,
    preparing: Int = 0, inset: Dp = 0.dp) {
    val shape = RoundedCornerShape(12.dp)
    val tile = Modifier.padding(top = 8.dp, end = 8.dp).size(THUMB).clip(shape).background(MivuTheme.colors.summarySurface)
        .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, shape) // keeps a pale or cut-out photo reading as a tile
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = inset, top = 4.dp, end = inset)) {
        photos.forEachIndexed { index, path ->
            Box {
                val px = with(LocalDensity.current) { THUMB.roundToPx() }
                val bitmap by produceState<ImageBitmap?>(null, path) {
                    value = withContext(Dispatchers.IO) { runCatching { decode(File(path).readBytes(), px) }.getOrNull() }
                }
                val label = stringResource(if (onRetake == null) R.string.coach_photo_attached else R.string.coach_photo_retake, index + 1)
                Box(tile.then(if (onRetake == null) Modifier else Modifier.clickable(enabled, role = Role.Button) { onRetake(path) })
                    .semantics { contentDescription = label }) {
                    bitmap?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
                // The badge looks small on the tile's corner; its target is the full 48 dp.
                val remove = stringResource(R.string.coach_photo_remove, index + 1)
                Box(Modifier.align(Alignment.TopEnd).size(48.dp).clickable(enabled, role = Role.Button) { onRemove(path) }
                    .semantics { contentDescription = remove }, contentAlignment = Alignment.TopEnd) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = null, Modifier.size(22.dp)
                        .background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(4.dp), tint = Color.White)
                }
            }
        }
        // Photos still being prepared off the main thread.
        val waiting = stringResource(R.string.coach_preparing_photos)
        repeat(preparing) {
            Box(tile.semantics { contentDescription = waiting }, contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            }
        }
    }
}

/** iOS footnote, connected only: the plan in use with Manage usage. Without a model, Pip's bubble offers the connection. */
@Composable
private fun Footnote(modifier: Modifier) {
    val uri = LocalUriHandler.current
    FlowRow(modifier, itemVerticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.coach_using_plan), Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton({ uri.openUri(MivuLinks.USAGE) }, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
            Text(stringResource(R.string.manage_usage), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        }
    }
}
