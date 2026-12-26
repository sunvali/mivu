package com.yakov103.mivu.ui.today

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import com.yakov103.mivu.diary.TimeZoneView
import com.yakov103.mivu.progress.WeeklyLetter
import com.yakov103.mivu.ui.PinnedZoneTag
import com.yakov103.mivu.ui.progress.WeeklyLetterSheet
import com.yakov103.mivu.ui.settings.MivuLinks
import com.yakov103.mivu.ui.settings.PlanCopy
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.WorkoutSession
import com.yakov103.mivu.ui.progress.WorkoutOverlapWarning
import com.yakov103.mivu.ui.update.UpdateCard
import com.yakov103.mivu.ui.update.WhatsNewCard
import com.yakov103.mivu.update.AppUpdate
import com.yakov103.mivu.update.WhatsNew
import com.yakov103.mivu.ui.meal.ConfirmDelete
import com.yakov103.mivu.ui.meal.LocalPortions
import com.yakov103.mivu.ui.meal.PortionSwitch
import com.yakov103.mivu.ui.meal.PortionTiles
import kotlinx.coroutines.launch
import com.yakov103.mivu.diary.DiaryMeal
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.layout.LayoutBoundsHolder
import androidx.compose.ui.layout.layoutBounds
import androidx.compose.ui.layout.onVisibilityChanged
import com.yakov103.mivu.pip.MotionPolicy.Playback
import com.yakov103.mivu.pip.CompanionOutput
import com.yakov103.mivu.pip.CompanionRuntime
import com.yakov103.mivu.pip.CompanionSurface
import com.yakov103.mivu.pip.CompanionTouch
import com.yakov103.mivu.pip.PipAssets
import com.yakov103.mivu.pip.PipCompanion
import com.yakov103.mivu.pip.PipGestureLibrary
import com.yakov103.mivu.pip.PipRigScene
import com.yakov103.mivu.pip.rememberMotionPlayback
import com.yakov103.mivu.ui.theme.MivuTheme
import java.util.UUID
import kotlin.random.Random

private val Gutter = 16.dp
private val CardShape = RoundedCornerShape(24.dp)

/** Port of iOS TodayView in Material 3 Expressive direction B, with the morning check-in above the summary. */
@Composable
fun TodayScreen(
    viewModel: TodayViewModel,
    onOpenMeal: ((UUID) -> Unit)?,
    onSnapIt: () -> Unit,
    onLogWithPip: () -> Unit,
    onAddManually: (dayID: UUID?) -> Unit,
    onLogMeal: () -> Unit,
    onAddWeight: () -> Unit = {},
    onEditGoals: () -> Unit = {},
    /** Sends Pip's offer to Coach under one ID per offer, so a retry cannot send it twice; null when nothing can answer. */
    onPipOffer: (suspend (message: String, id: UUID) -> Boolean)? = null,
    update: AppUpdate? = null,
    whatsNew: WhatsNew? = null,
    onUpdate: () -> Unit = {},
    timeZone: TimeZoneView? = null,
    onUseDeviceZone: () -> Unit = {},
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it, withDismissAction = true) } }
    val loadFailed by viewModel.loadFailed.collectAsStateWithLifecycle()
    val state = viewModel.state.collectAsStateWithLifecycle().value
        ?: return Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { if (loadFailed) LoadFailure(viewModel::retry) }
    val unit by viewModel.weightUnit.collectAsStateWithLifecycle()
    val notes = whatsNew?.pending?.collectAsStateWithLifecycle()?.value
    val newVersion = update?.available?.collectAsStateWithLifecycle()?.value
    var updateHidden by remember(newVersion) { mutableStateOf(update?.showsCard() != true) }
    val list = rememberLazyListState()
    val viewport = remember { LayoutBoundsHolder() }
    val pip = rememberTodayPip(viewModel, viewport)
    // The receipt and a read failure are inserted above the summary: bring them into view.
    LaunchedEffect(state.savedReceipt != null, loadFailed) { if (state.savedReceipt != null || loadFailed) list.animateScrollToItem(0) }
    val scope = rememberCoroutineScope()
    val offerID by rememberSaveable(state.activeDayID) { mutableStateOf(UUID.randomUUID().toString()) }
    val offerFailed = stringResource(R.string.pip_offer_failed)
    var openLetter by rememberSaveable { mutableStateOf<WeeklyLetter?>(null) }
    openLetter?.let { WeeklyLetterSheet(it) { openLetter = null } }
    // As iOS safeAreaBar: the bar floats over the list, which pads its end by the bar's height and fades into it.
    var barHeight by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    val sideways = isSideways()
    val actions = @Composable { modifier: Modifier ->
        BottomActions(state.sampleMode, onSnapIt, onLogWithPip, { onAddManually(state.activeDayID) }, onLogMeal, modifier, beside = sideways)
    }
    Row(Modifier.fillMaxSize()) { Box(Modifier.weight(1f).fillMaxHeight()) {
        LazyColumn(
            Modifier.fillMaxSize().layoutBounds(viewport),
            state = list,
            contentPadding = PaddingValues(start = Gutter, end = Gutter, top = 4.dp, bottom = barHeight + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (loadFailed) item(key = "loadFailed") { LoadFailure(viewModel::retry) }
            if (state.sampleMode) item(key = "sample") { SampleBanner() }
            state.savedReceipt?.let { id ->
                item(key = "receipt") { SavedReceipt(state.lateReceipt, onOpenMeal?.let { { it(id) } }) { viewModel.moveToCalendarDay(id) } }
            }
            // Inserted after a rollover, removed on the first meal or Close: the list fades it and slides the rest.
            state.morning?.let { morning ->
                item(key = "morning") {
                    state.letter?.let { LaunchedEffect(it.end, state.activeDayID) { viewModel.letterShown(it) } }
                    MorningCheckInCard(morning, unit, viewModel::setWeightUnit, viewModel::saveMorningWeight, viewModel::skipMorningWeight,
                        viewModel::dismissMorning, Modifier.animateItem(), notice = state.notice,
                        onOffer = onPipOffer?.let { send -> { message ->
                            scope.launch { if (send(message, UUID.fromString(offerID))) viewModel.markPipOfferTapped() else snackbar.showSnackbar(offerFailed) }
                        } },
                        letter = state.letter, onLetter = { openLetter = it; viewModel.markLetterOpened(it) })
                }
            }
            // One prompt at a time, as iOS: the morning check-in, then What's New, then the update card.
            if (state.morning == null && notes != null) item(key = "whatsNew") {
                WhatsNewCard(whatsNew.version, notes, whatsNew::markSeen, Modifier.animateItem())
            }
            item(key = "summary") { SummaryCard(state, viewModel::startNewDay, pip, onEditGoals, viewModel::deleteWorkout, timeZone, onUseDeviceZone) }
            if (state.morning == null && notes == null && newVersion != null && !updateHidden) item(key = "update") {
                UpdateCard(onUpdate, { update.dismissCard(); updateHidden = true }, Modifier.animateItem())
            }
            item(key = "mealsHeader") {
                Text(stringResource(R.string.meals), Modifier.padding(top = 12.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            if (state.meals.isEmpty()) item(key = "empty") { FirstMealCard() }
            items(state.meals, key = { it.id }) { meal ->
                MealCard(meal, viewModel::photoBytes, onOpenMeal?.let { { it(meal.id) } }, viewModel::deleteMeal, Modifier.testTag("mealRow"))
            }
            item(key = "weight") { WeightRow(state.weight, onAddWeight) }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(start = Gutter, end = Gutter, bottom = barHeight))
        if (!sideways) actions(Modifier.align(Alignment.BottomCenter).onSizeChanged { barHeight = with(density) { it.height.toDp() } })
    }
        if (sideways) actions(Modifier.width(240.dp))
    }
}

/** iOS TodayView plan welcome alert, shown once; Got it, Manage usage or dismissal marks it seen. */
@Composable
internal fun PlanWelcome(onDone: () -> Unit) {
    val uri = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.today_plan_welcome_title)) },
        text = { Text(stringResource(R.string.today_plan_welcome_message)) },
        confirmButton = { TextButton(onDone, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.whats_new_done)) } },
        dismissButton = { TextButton({ uri.openUri(MivuLinks.USAGE); onDone() }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.manage_usage)) } },
    )
}

/** iOS TodayView not-eligible alert, shown once per signed-in account while nothing else can answer. */
@Composable
internal fun PlanNotEligible(onDone: () -> Unit) {
    val uri = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(PlanCopy.TITLE)) },
        text = { Text(stringResource(PlanCopy.BODY)) },
        confirmButton = { TextButton(onDone, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.whats_new_done)) } },
        dismissButton = { TextButton({ uri.openUri(MivuLinks.PLAN_HELP); onDone() }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.learn_more)) } },
    )
}

@Composable
private fun SummaryCard(state: TodayUiState, onStartNewDay: () -> Unit, pip: TodayPip, onEditGoals: () -> Unit, onRemoveWorkout: (WorkoutSession) -> Unit,
    timeZone: TimeZoneView?, onUseDeviceZone: () -> Unit) {
    val large = isLargeText()
    Surface(Modifier.fillMaxWidth().testTag("todaySummary"), shape = RoundedCornerShape(28.dp), color = MivuTheme.colors.summarySurface) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                DayActions(state.displayDate, onStartNewDay)
                if (timeZone?.isAway == true) PinnedZoneTag(timeZone, onUseDeviceZone)
            }
            if (large) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Pip(144.dp, pip) }
                Intake(state)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // The artwork looks right and is never mirrored, so Pip stays on the left, facing the figure.
                    val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
                    // 186 dp as iOS: taller pushes the first meal under the pinned actions.
                    if (!mirrored) Pip(186.dp, pip)
                    Intake(state, Modifier.weight(1f))
                    if (mirrored) Pip(186.dp, pip)
                }
            }
            val macros = listOf(Triple(stringResource(R.string.protein), state.protein, MivuTheme.colors.protein),
                Triple(stringResource(R.string.carbs), state.carbs, MivuTheme.colors.carbs), Triple(stringResource(R.string.fat), state.fat, MivuTheme.colors.fat))
            if (state.plan != null) PortionSwitch()
            if (state.portions != null && !LocalPortions.current.showGrams) PortionTiles(state.portions, state.plan?.budget)
            else if (large) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    macros.forEach { (title, value, color) -> MacroChip(title, value, color, Modifier.fillMaxWidth(), inline = true) }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    macros.forEach { (title, value, color) -> MacroChip(title, value, color, Modifier.weight(1f)) }
                }
            }
            if (state.unknownNote) {
                Text(stringResource(R.string.today_some_unknown),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            when {
                state.goal != null -> Goal(state.goal, state.displayDate, large, onRemoveWorkout)
                // As iOS `todayGoal`: without a kcal target, the way to set one.
                state.hasDay -> TextButton(onEditGoals, Modifier.heightIn(min = 48.dp).testTag("todayGoalSummary")) {
                    Icon(painterResource(R.drawable.ic_target), contentDescription = null, Modifier.size(18.dp))
                    Text(stringResource(if (state.hasGoal) R.string.today_edit_goals else R.string.today_set_goal), Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

/** iOS Today's "Morning weight" row: the day's weight, or "Log weight"; opens "Add weight manually". */
@Composable
private fun WeightRow(weight: String?, onClick: () -> Unit) {
    WhiteCard(Modifier.testTag("logWeight"), onClick = onClick) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(painterResource(R.drawable.ic_monitor_weight), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.morning_weight), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(weight ?: stringResource(R.string.today_log_weight), style = MaterialTheme.typography.bodyLarge.tabular(),
                color = if (weight == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun DayActions(date: String, onStartNewDay: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val spoken = stringResource(R.string.today_day_actions, date)
    Box {
        Surface(
            onClick = { open = true },
            // One spoken element: the date is read once, inside the action's name.
            modifier = Modifier.testTag("todayDayActions").clearAndSetSemantics {
                contentDescription = spoken
                role = Role.Button
                onClick { open = true; true }
            },
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Row(Modifier.heightIn(min = 40.dp).padding(start = 14.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(date, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        DropdownMenu(open, onDismissRequest = { open = false }, shape = RoundedCornerShape(16.dp)) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.today_start_new_day)) },
                onClick = { open = false; onStartNewDay() },
                leadingIcon = { Icon(painterResource(R.drawable.ic_wb_twilight), contentDescription = null) },
                modifier = Modifier.testTag("startNewDay"),
            )
        }
    }
}

/** Today's one Pip: the view model owns the pose; the runtime waits for the rig; [onVisible] reports the half-visible test. */
private class TodayPip(
    val output: CompanionOutput,
    val runtime: CompanionRuntime?,
    val onTouch: (CompanionTouch) -> Unit,
    val viewport: LayoutBoundsHolder,
    val onVisible: (Boolean) -> Unit,
)

/**
 * Today shows resting, a greeting (welcome back after a day away), idle beats and tap/pat; saved after a capture or the
 * morning weigh-in, the day's first meal, and reviewed after accepting a review in meal detail opened from Today. Pip holds
 * still while less than half of it is on screen, and greets again after the app returns from the background.
 */
@Composable
private fun rememberTodayPip(viewModel: TodayViewModel, viewport: LayoutBoundsHolder): TodayPip {
    val context = LocalContext.current
    val assets = produceState<Pair<PipRigScene, PipGestureLibrary>?>(null) {
        value = runCatching { PipAssets.load(context) }.getOrNull() // a missing rig keeps the still image
    }.value
    val scope = rememberCoroutineScope()
    val runtime = assets?.let { (scene, library) ->
        remember(scene) { CompanionRuntime(library, scene, scope, { System.nanoTime() / 1_000_000 }, Random.Default) }
    }
    var visible by remember { mutableStateOf(false) }
    val onVisible = remember { { shown: Boolean -> visible = shown } }
    val motion = rememberMotionPlayback()
    val playback = if (visible) motion else Playback.Hidden
    LaunchedEffect(playback) { viewModel.reportPlayback(playback) }
    DisposableEffect(viewModel) { onDispose { viewModel.reportPlayback(Playback.Hidden) } } // the model outlives the screen
    val output by viewModel.companion.collectAsStateWithLifecycle()
    return TodayPip(output, runtime, { if (!viewModel.touchPip(it)) runtime?.earTwitch() }, viewport, onVisible)
}

/** Pip on the expressive cookie backdrop. Decorative, as iOS CompanionView. */
@Composable
private fun Pip(size: Dp, pip: TodayPip) {
    DisposableEffect(Unit) { onDispose { pip.onVisible(false) } }
    Box(Modifier.size(size).testTag("todayPip").onVisibilityChanged(minFractionVisible = 0.5f, viewportBounds = pip.viewport, callback = pip.onVisible),
        contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().padding(size * 0.04f).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f), CookieShape))
        if (pip.runtime != null) PipCompanion(pip.output, CompanionSurface.Today, size * 0.86f, pip.runtime, pip.onTouch)
        else Image(painterResource(R.drawable.pip_preview), contentDescription = null, Modifier.size(size * 0.86f))
    }
}

@Composable
private fun Intake(state: TodayUiState, modifier: Modifier = Modifier) {
    Column(modifier) {
        // The new total rolls in; Compose skips it when the system's animator scale is 0 ("Remove animations").
        AnimatedContent(
            state.kcal ?: "—",
            transitionSpec = {
                (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut()) using
                    SizeTransform(clip = false)
            },
            contentAlignment = Alignment.CenterStart,
            label = "kcal",
        ) { kcal ->
            Text(
                kcal,
                Modifier.speaksUnknown(state.kcal == null),
                style = MaterialTheme.typography.displayMedium.tabular().copy(fontSize = 52.sp, lineHeight = 58.sp, letterSpacing = (-2).sp),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                autoSize = TextAutoSize.StepBased(minFontSize = 39.sp, maxFontSize = 52.sp),
            )
        }
        Text(stringResource(R.string.today_kcal_recorded), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (!state.hasDay) {
            Text(stringResource(R.string.today_no_meals), Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Goal(goal: GoalSummary, date: String, large: Boolean, onRemove: (WorkoutSession) -> Unit) {
    Column(Modifier.fillMaxWidth().testTag("todayGoalSummary"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val style = MaterialTheme.typography.bodyLarge.tabular()
        val target = @Composable { Text(goal.target, style = style, fontWeight = FontWeight.Medium) }
        val left = @Composable {
            Text(goal.remaining ?: stringResource(R.string.not_estimated_yet), style = style,
                color = if (goal.remaining == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
        }
        if (large) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { target(); left() }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                target(); Spacer(Modifier.weight(1f)); left()
            }
        }
        val progressLabel = stringResource(R.string.today_goal_progress)
        goal.progress?.let { fraction ->
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().semantics {
                    contentDescription = progressLabel
                    goal.progressValue?.let { stateDescription = it }
                },
                trackColor = MaterialTheme.colorScheme.surface,
                drawStopIndicator = {},
            )
        }
        goal.exerciseAdjusted?.let { adjusted ->
            Column(Modifier.semantics(mergeDescendants = true) {}.testTag("todayHealthCredit")) {
                listOfNotNull(adjusted, goal.healthKcal?.let { stringResource(R.string.health_credit_included, it) },
                    goal.withoutCalories.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.health_without_calories, it, it) }).forEach {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        goal.overlaps.forEach { (own, cover) -> key(own.id) { WorkoutOverlapWarning(own, date, cover, enabled = true) { onRemove(own) } } }
    }
}

@Composable
private fun FirstMealCard() {
    WhiteCard {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(painterResource(R.drawable.ic_today), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.today_first_meal_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.today_first_meal_message), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * A meal row on Today and in the Diary: tap opens it, and swipe left or long-press deletes it behind the same confirmation
 * meal detail uses (iOS MealRowDeletion). A manual delete stays permanent, with no Undo.
 */
@Composable
internal fun MealCard(meal: DiaryMeal, loadPhoto: suspend (UUID, UUID) -> ByteArray?, onOpen: (() -> Unit)?, onDelete: (DiaryMeal) -> Unit, modifier: Modifier = Modifier) {
    var confirming by remember { mutableStateOf(false) }
    val swipe = rememberSwipeToDismissBoxState()
    val scope = rememberCoroutineScope()
    SwipeToDismissBox(
        swipe,
        backgroundContent = {
            // Only while swiping: the card is the row, so nothing shows behind it at rest.
            if (swipe.dismissDirection == SwipeToDismissBoxValue.EndToStart) Row(
                Modifier.fillMaxSize().clip(CardShape).background(MaterialTheme.colorScheme.error).padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
            ) {
                Icon(painterResource(R.drawable.ic_delete), contentDescription = null, tint = MaterialTheme.colorScheme.onError)
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.onError, style = MaterialTheme.typography.labelLarge)
            }
        },
        enableDismissFromStartToEnd = false,
        onDismiss = { scope.launch { swipe.reset() }; confirming = true }, // the row stays until the person confirms
    ) {
        WhiteCard(modifier, onClick = onOpen, onLongClick = { confirming = true }) { MealRow(meal, loadPhoto, Modifier.padding(16.dp)) }
    }
    if (confirming) ConfirmDelete(stringResource(R.string.delete_meal_title), stringResource(R.string.delete_meal_message),
        stringResource(R.string.delete_meal), "confirmDeleteMealRow", { confirming = false; onDelete(meal) }, { confirming = false })
}

/** iOS diarySummaryCard on Android: a white card with a hairline edge instead of a shadow. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WhiteCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, onLongClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val m = modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), CardShape)
    val color = MaterialTheme.colorScheme.surface
    val deleteLabel = stringResource(R.string.delete_meal)
    when {
        onLongClick != null -> Surface(m.clip(CardShape).combinedClickable(onLongClickLabel = deleteLabel, onLongClick = onLongClick,
            role = Role.Button, onClick = onClick ?: {}), shape = CardShape, color = color, content = content)
        onClick != null -> Surface(onClick, m, shape = CardShape, color = color, content = content)
        else -> Surface(m, shape = CardShape, color = color, content = content)
    }
}

@Composable
internal fun SampleBanner() {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val expansion = stringResource(if (expanded) R.string.expanded else R.string.collapsed)
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(horizontal = 12.dp)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .semantics { stateDescription = expansion },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(painterResource(R.drawable.ic_eco), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.today_sample_mode), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = null,
                    Modifier.rotate(if (expanded) 180f else 0f), tint = MaterialTheme.colorScheme.primary)
            }
            AnimatedVisibility(expanded) {
                Text(stringResource(R.string.today_sample_mode_note),
                    Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * Opens the saved meal once meal detail exists; until then it is a plain status line, not a button. A late meal says which
 * waking day it joined and, while its calendar date is still today, offers to move it there.
 */
@Composable
internal fun SavedReceipt(late: LateReceipt?, onOpen: (() -> Unit)?, modifier: Modifier = Modifier, tag: String = "savedMealReceipt", onMove: () -> Unit = {}) = Column(modifier) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .then(if (onOpen != null) Modifier.clickable(role = Role.Button, onClick = onOpen) else Modifier)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null, tint = MivuTheme.colors.success)
        Text(late?.added ?: stringResource(R.string.saved_on_this_phone), style = MaterialTheme.typography.bodyMedium, color = MivuTheme.colors.success)
    }
    late?.moveTo?.let { label ->
        TextButton(onMove, Modifier.heightIn(min = 48.dp).testTag("moveLateMeal")) {
            Icon(painterResource(R.drawable.ic_arrow_forward), contentDescription = null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(label)
        }
    }
}

/** A failed read, worded as iOS's load failures; the diary itself is untouched. */
@Composable
private fun LoadFailure(onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("todayLoadFailed"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.today_load_failed), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        FilledTonalButton(onRetry, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.try_again)) }
    }
}

/**
 * iOS `captureActions`: Snap It and Chat with Pip side by side (stacked at large text), with Add manually as a quiet link
 * under them, or Snap It and Log meal in sample mode. The list fades into the bar so it reads as scrollable.
 */
@Composable
private fun BottomActions(sampleMode: Boolean, onSnapIt: () -> Unit, onLogWithPip: () -> Unit, onAddManually: () -> Unit, onLogMeal: () -> Unit,
    modifier: Modifier = Modifier, /** Sideways the bar is a column at the day's side. */ beside: Boolean = false) {
    val large = isLargeText()
    val background = MaterialTheme.colorScheme.background
    Column(if (beside) modifier.fillMaxHeight().verticalScroll(rememberScrollState()) else modifier, verticalArrangement = Arrangement.Center) {
        if (!beside) Box(Modifier.fillMaxWidth().height(24.dp).background(Brush.verticalGradient(listOf(Color.Transparent, background))))
        // The bar is drawn over the list, so it takes the touches that miss its buttons.
        Column(Modifier.fillMaxWidth().background(background).pointerInput(Unit) { detectTapGestures {} }.padding(start = Gutter, end = Gutter, bottom = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            val buttons = @Composable { fill: Modifier ->
                Button(onSnapIt, fill.testTag("snapIt").heightIn(min = 52.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) { ActionLabel(R.drawable.ic_photo_camera, stringResource(R.string.shortcut_snap_it)) }
                        // Large text stacks the buttons; the second line would leave too little of the day in view.
                        if (!large) Text(stringResource(R.string.today_instant_photo_log), style = MaterialTheme.typography.labelMedium, modifier = Modifier.alpha(0.85f), textAlign = TextAlign.Center)
                    }
                }
                FilledTonalButton(if (sampleMode) onLogMeal else onLogWithPip, fill.testTag("logMeal").heightIn(min = 52.dp)) {
                    if (sampleMode) ActionLabel(R.drawable.ic_add_circle, stringResource(R.string.log_meal))
                    else ActionLabel(R.drawable.ic_chat_bubble, stringResource(R.string.today_chat_with_pip))
                }
            }
            if (large || beside) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) { buttons(Modifier.fillMaxWidth()) }
            else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) { buttons(Modifier.weight(1f).fillMaxHeight()) }
            // Logging is text and photos first; typed numbers stay a quiet link.
            if (!sampleMode) TextButton(onAddManually, Modifier.heightIn(min = 48.dp).testTag("addManually")) {
                Text(stringResource(R.string.today_add_manually), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun RowScope.ActionLabel(icon: Int, text: String) {
    Icon(painterResource(icon), contentDescription = null, Modifier.size(20.dp))
    Spacer(Modifier.width(8.dp))
    Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
}
