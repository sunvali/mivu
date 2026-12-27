package com.yakov103.mivu.ui

import com.yakov103.mivu.ui.today.isSideways
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRail
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import android.app.Activity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import com.yakov103.mivu.ui.meal.LocalPortions
import com.yakov103.mivu.ui.meal.PORTIONS_SHOW_GRAMS
import com.yakov103.mivu.ui.meal.PortionDisplay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.dialog
import androidx.navigation.toRoute
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.createSavedStateHandle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.yakov103.mivu.ui.composer.MealComposerScreen
import com.yakov103.mivu.ui.composer.MealComposerViewModel
import com.yakov103.mivu.ui.manual.ManualNutritionScreen
import com.yakov103.mivu.ui.meal.MealDetailScreen
import com.yakov103.mivu.ui.meal.MealDetailViewModel
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.yakov103.mivu.ui.coach.AskPip
import com.yakov103.mivu.ui.composer.preparePhoto
import com.yakov103.mivu.ui.settings.TimeZonePicker
import com.yakov103.mivu.ui.settings.TimeZoneSettings
import com.yakov103.mivu.ui.today.LocalDeviceZone
import com.yakov103.mivu.ui.manual.ManualNutritionViewModel
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yakov103.mivu.R
import com.yakov103.mivu.SampleMode
import com.yakov103.mivu.ui.today.PlanNotEligible
import com.yakov103.mivu.rating.RatingEffect
import com.yakov103.mivu.ui.today.PlanWelcome
import com.yakov103.mivu.ui.today.TodayScreen
import com.yakov103.mivu.ui.coach.CoachCameraScreen
import com.yakov103.mivu.ui.coach.CoachModelMenu
import com.yakov103.mivu.ui.coach.CoachScreen
import com.yakov103.mivu.ui.coach.CoachSeekTarget
import com.yakov103.mivu.ui.coach.CoachViewModel
import com.yakov103.mivu.ui.coach.CoachHistoryScreen
import com.yakov103.mivu.ui.coach.CoachHistoryWindow
import androidx.compose.runtime.produceState
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CoroutineScope
import com.yakov103.mivu.coach.CoachActivity
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.onStart
import com.yakov103.mivu.ui.diary.DiaryScreen
import com.yakov103.mivu.ui.progress.GoalEditorScreen
import com.yakov103.mivu.ui.progress.GoalEditorViewModel
import com.yakov103.mivu.ui.progress.WeightEditorScreen
import com.yakov103.mivu.ui.progress.WeightEditorViewModel
import com.yakov103.mivu.ui.progress.WorkoutDetailScreen
import com.yakov103.mivu.ui.progress.WorkoutDetailViewModel
import com.yakov103.mivu.ui.progress.WorkoutEditorScreen
import com.yakov103.mivu.ui.progress.WorkoutEditorViewModel
import com.yakov103.mivu.ui.diary.DiaryViewModel
import com.yakov103.mivu.progress.ProgressRange
import com.yakov103.mivu.ui.progress.ProgressDetailKind
import com.yakov103.mivu.ui.progress.ProgressDetailScreen
import com.yakov103.mivu.ui.progress.ProgressDetailViewModel
import com.yakov103.mivu.ui.progress.ProgressScreen
import com.yakov103.mivu.ui.progress.ProgressViewModel
import com.yakov103.mivu.ui.today.TodayViewModel
import com.yakov103.mivu.diary.Bootstrap
import com.yakov103.mivu.health.HealthWorkoutSync
import com.yakov103.mivu.diary.CoachDestination
import com.yakov103.mivu.diary.DiaryProfile
import com.yakov103.mivu.diary.DiaryRepository
import java.util.UUID
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import com.yakov103.mivu.connection.CoachProvider
import com.yakov103.mivu.backup.FolderBackup
import com.yakov103.mivu.connection.ChatGPTConnection
import com.yakov103.mivu.ui.update.UpdateRequiredScreen
import com.yakov103.mivu.update.AppUpdate
import com.yakov103.mivu.update.WhatsNew
import com.yakov103.mivu.connection.ConnectionState
import com.yakov103.mivu.ui.settings.BackupExportScreen
import com.yakov103.mivu.ui.settings.ChooseDiaryScreen
import com.yakov103.mivu.ui.settings.ConnectionScreen
import com.yakov103.mivu.ui.settings.DeleteProfileDialog
import com.yakov103.mivu.ui.settings.FeedbackContext
import com.yakov103.mivu.ui.settings.FeedbackKind
import com.yakov103.mivu.ui.settings.FeedbackScreen
import com.yakov103.mivu.ui.settings.DiaryPreferencesScreen
import com.yakov103.mivu.ui.settings.DiaryPreferencesViewModel
import com.yakov103.mivu.ui.settings.HealthSettings
import com.yakov103.mivu.ui.settings.ProfilesScreen
import com.yakov103.mivu.ui.settings.SettingsScreen
import com.yakov103.mivu.ui.settings.openCustomTab
import com.yakov103.mivu.ui.settings.rateMivu
import com.yakov103.mivu.ui.settings.tryStart
import com.yakov103.mivu.connection.SessionError
import com.yakov103.mivu.ui.onboarding.OnboardingScreen
import com.yakov103.mivu.ui.onboarding.OnboardingViewModel
import com.yakov103.mivu.quick.QuickAction
import androidx.annotation.StringRes
import androidx.compose.ui.platform.LocalResources

/** The app's Coach worker as the Coach tab uses it: run saved turns, whether ChatGPT is connected, and the running turn. */
class CoachHooks(
    /** Runs saved turns; true marks a connection or network change. */
    val drain: (retryWaiting: Boolean) -> Unit = {},
    val connected: StateFlow<Boolean> = MutableStateFlow(false),
    val activity: StateFlow<Pair<UUID, CoachActivity>?> = MutableStateFlow(null),
    /** The person tapped Try again on this turn, so a failure after it waits for them. */
    val tryAgain: (UUID) -> Unit = {},
    /** A message was sent: the moment to offer notifications for replies that finish while Mivu is away. */
    val onSent: () -> Unit = {},
)

/** The savedStateHandle key a capture screen sets on the Today entry when it saves a meal. */
const val SAVED_MEAL_ID = "savedMealID"

/** Today's entry when it opened the current screen; Today stays at the bottom of the back stack under every tab. */
internal fun NavController.todayOrigin(): NavBackStackEntry? = previousBackStackEntry?.takeIf { it.destination.hasRoute<Route.Today>() }

@Serializable
sealed interface Route {
    @Serializable data object Today : Route
    @Serializable data object Diary : Route
    @Serializable data object Progress : Route
    @Serializable data object Coach : Route
    /** [describe]: opened from Today, so the form starts with "Easier: just describe it" when a model can analyze. */
    @Serializable data class ManualEntry(val dayID: String?, val mealID: String?, val describe: Boolean = false) : Route
    @Serializable data object Composer : Route
    @Serializable data class MealDetail(val mealID: String) : Route
    /** [retaking] is the draft photo path a shot replaces. */
    @Serializable data class CoachCamera(val retaking: String? = null) : Route
    @Serializable data object CoachHistory : Route
    @Serializable data object Settings : Route
    @Serializable data object Connection : Route
    @Serializable data object BackupExport : Route
    @Serializable data object Profiles : Route
    @Serializable data object TimeZone : Route
    /** Send feedback: [kind] is a [FeedbackKind] name; [context] a [FeedbackContext] code from a failed Coach turn. */
    @Serializable data class Feedback(val kind: String = FeedbackKind.Bug.name, val context: String? = null) : Route
    /** "Add weight manually" (today, or [dayID]) or, with [weightID], "Edit weight". */
    @Serializable data class WeightEditor(val dayID: String? = null, val weightID: String? = null) : Route
    @Serializable data class WorkoutEditor(val localDate: String, val dayID: String? = null, val sessionID: String? = null) : Route
    @Serializable data class WorkoutDetail(val sessionID: String) : Route
    @Serializable data object Goals : Route
    @Serializable data object DiaryPreferences : Route
    /** A Progress card's full screen: [kind] is a [ProgressDetailKind] and [range] the [ProgressRange] it opened on. */
    @Serializable data class ProgressDetail(val kind: String, val range: String = ProgressRange.Week.name) : Route
    /** Setup with Pip: once over a diary this launch created, and from Settings' "Redo setup with Pip". */
    @Serializable data object Onboarding : Route
}

private enum class Tab(val route: Route, @StringRes val label: Int, @DrawableRes val icon: Int, @DrawableRes val selectedIcon: Int) {
    Today(Route.Today, R.string.today_title, R.drawable.ic_today, R.drawable.ic_today),
    Diary(Route.Diary, R.string.diary, R.drawable.ic_diary, R.drawable.ic_diary_filled),
    Progress(Route.Progress, R.string.progress, R.drawable.ic_progress, R.drawable.ic_progress),
    Coach(Route.Coach, R.string.shortcut_coach, R.drawable.ic_coach, R.drawable.ic_coach_filled),
}

/**
 * The app root, as iOS `DiaryRootView`: diary setup until a diary is open, then the four tabs. [onMealCaptured] runs
 * after a capture is saved, with its profile, to start analysis outside the screen. [coach] connects the Coach tab to the
 * app's Coach worker. [connection] backs Settings' Coach AI screen; without it (tests) the screen shows a disconnected state.
 * [setupNewDiary] opens setup with Pip over a diary this app created until it is finished or put off (the activity passes
 * true; tests opt in).
 * [quickRequest] is a shortcut, tile or widget request: it waits until a diary is open and setup is finished (iOS `openQuickLog`).
 */
@Composable
fun MivuApp(
    repository: DiaryRepository,
    onMealCaptured: (UUID) -> Unit = {},
    coach: CoachHooks = CoachHooks(),
    connection: ChatGPTConnection? = null,
    backup: FolderBackup? = null,
    update: AppUpdate? = null,
    whatsNew: WhatsNew? = null,
    /** Outlives screens and configuration changes; a disconnect runs here. */
    appScope: CoroutineScope = rememberCoroutineScope(),
    setupNewDiary: Boolean = false,
    quickRequest: MutableStateFlow<QuickAction?> = remember { MutableStateFlow(null) },
    /** The meal a [QuickAction.Meal] request opens. */
    openedMeal: () -> UUID? = { null },
    /** Shows the system rating sheet; the activity passes Play's, tests leave it off so they never reach Play. */
    requestReview: (Activity) -> Unit = {},
    /** Workouts from Health Connect; null hides its Settings, as for a sample diary. */
    health: HealthWorkoutSync? = null,
) {
    val state by repository.bootstrapState.collectAsState()
    val scope = rememberCoroutineScope()
    // A finished result survives activity recreation in the repository, so only the first composition starts one.
    LaunchedEffect(repository) { if (repository.bootstrapState.value == null) repository.bootstrap() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        // iOS covers the app instead; here its place in the tree is taken, so open dialogs close too. A sent draft is not lost.
        if (update?.blocked?.collectAsState()?.value == true) {
            UpdateRequiredScreen((state as? Bootstrap.Ready)?.profileID, repository, appScope)
        } else when (state) {
            // Keyed by the diary: a switch closes every screen, form and dialog of the one before it.
            is Bootstrap.Ready -> key((state as Bootstrap.Ready).profileID) {
                Shell(repository, (state as Bootstrap.Ready).profileID, onMealCaptured, coach, connection, backup, update, whatsNew, appScope, setupNewDiary,
                    quickRequest, openedMeal, requestReview, health)
            }
            Bootstrap.Failed -> SetupMessage(stringResource(R.string.app_open_failed)) {
                Button(onClick = { scope.launch { repository.bootstrap() } }) { Text(stringResource(R.string.try_again)) }
            }
            is Bootstrap.Choose -> ChooseDiaryScreen((state as Bootstrap.Choose).profiles, repository, appScope)
            null -> SetupMessage(stringResource(R.string.app_setting_up)) { CircularProgressIndicator() }
        }
    }
}

@Composable
private fun TabIcon(tab: Tab, selected: Boolean) = Icon(painterResource(if (selected) tab.selectedIcon else tab.icon), contentDescription = null)

/**
 * The label grows with the system's (nonlinear) font scale up to 18 dp: at 200% a full-size "Progress" no longer fits a
 * quarter of a phone and breaks mid-word.
 */
@Composable
private fun TabLabel(tab: Tab) {
    val style = MaterialTheme.typography.labelMedium
    val size = with(LocalDensity.current) { minOf(style.fontSize.toDp(), 18.dp).toSp() }
    Text(stringResource(tab.label), maxLines = 1, style = style.copy(fontSize = size, lineHeight = size * 1.34f))
}

@Composable
private fun SetupMessage(text: String, action: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        action()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun Shell(repository: DiaryRepository, profileID: UUID, onMealCaptured: (UUID) -> Unit, hooks: CoachHooks, connection: ChatGPTConnection?,
    backup: FolderBackup?, update: AppUpdate?, whatsNew: WhatsNew?, appScope: CoroutineScope, setupNewDiary: Boolean,
    quickRequest: MutableStateFlow<QuickAction?>,
    openedMeal: () -> UUID?, requestReview: (Activity) -> Unit, health: HealthWorkoutSync?) {
    val navController = rememberNavController()
    // Single top: after a system kill the restored back stack may already show setup.
    LaunchedEffect(profileID) { if (setupNewDiary && repository.takeSetup()) navController.navigate(Route.Onboarding) { launchSingleTop = true } }
    // Coach keeps its window across tab switches: its view model belongs to the activity, not the Coach entry.
    val activityOwner = checkNotNull(LocalViewModelStoreOwner.current)
    val context = LocalContext.current.applicationContext
    val copy = remember { repository.copyKey(profileID) }
    val coach = viewModel(viewModelStoreOwner = activityOwner, key = "coach-$copy") {
        val photos = DiaryRepository.draftPhotos(context, profileID)
        CoachViewModel(repository, profileID, hooks.drain, hooks.connected, hooks.activity, createSavedStateHandle(),
            prepare = { preparePhoto(context.contentResolver, it, photos) }, tryAgain = hooks.tryAgain)
    }
    // Today, Coach's weigh-in bubble and meal detail share one Today model, so Pip has one Today presentation.
    val today = viewModel(viewModelStoreOwner = activityOwner, key = "today-$copy") {
        TodayViewModel(repository, profileID, SampleMode.enabled)
    }
    // As iOS, every trip to the background records last-active and resets Pip on Today and Coach, whichever tab shows.
    // A rotation is not the background.
    val host = LocalActivity.current as ComponentActivity
    LifecycleEventEffect(Lifecycle.Event.ON_STOP, host) {
        if (!host.isChangingConfigurations) { today.enterBackground(); coach.enterBackground() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START, host) { today.enterForeground(); coach.enterForeground() }
    LaunchedEffect(coach, hooks) { coach.saves.collect { hooks.onSent() } }
    RatingEffect(repository, profileID, navController, host, today, coach, requestReview)
    // Read as state inside each destination: the graph keeps its first lambdas, so a plain value would go stale there.
    val zoneView by repository.timeZones.view.collectAsStateWithLifecycle()
    val timeZone by remember { derivedStateOf { zoneView?.takeIf { it.profileID == profileID } } }
    var focusCoach by rememberSaveable { mutableStateOf(false) }
    // Ask Pip: the quote goes first (it never replaces a started message), then the unsent draft, then Coach with the field focused.
    val resources = LocalResources.current
    val askPip = { ask: AskPip ->
        val (reply, draft) = ask.handoff(resources)
        coach.startReply(reply, draft)
        focusCoach = true
    }
    val portions = portionDisplay(today)
    val connectionState by connectionState(connection)
    // The owner calls back off the main thread. The tab starts from this activity, so returning to Mivu closes it;
    // after a rotation that activity is gone, and the tab opens from the app instead (it then stays behind Mivu).
    val connect: () -> Unit = { connection?.connect { url ->
        context.mainExecutor.execute { (host.takeUnless { it.isDestroyed } ?: context).openCustomTab(url) }
    } }
    // The ChatGPT connection is shared by every diary, so it goes with the last one.
    val deleteProfile: suspend (UUID) -> Unit = { id ->
        withContext(NonCancellable) {
            val signedIn = connection?.state?.value?.let { it.registrationID != null || it.savedRegistration } == true
            backup?.removeProfile(id) // first, as iOS: a copy that cannot be removed safely keeps the profile
            val last = repository.deleteProfile(id)
            health?.disconnect(id) // restoring the diary later must not read Health Connect again unasked
            if (last && signedIn) connection.disconnect()
        }
    }
    val entry by navController.currentBackStackEntryAsState()
    val root = Tab.entries.firstOrNull { tab -> entry?.destination?.hasRoute(tab.route::class) == true }
    val current = root ?: Tab.Today
    val selectTab = { route: Route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    // iOS `todayAskPip`: saves the message, then opens Coach; only when a model can answer it.
    val tellCoach: (suspend (String, UUID) -> Boolean)? =
        if (connectionState.canInfer) { text, id -> coach.tell(text, id).also { if (it) selectTab(Route.Coach) } } else null
    // "Send my dietitian's plan": Coach opens with the unsent message, over whatever setup or Settings was open.
    val planDraft = stringResource(R.string.tracking_plan_draft)
    val sendPlan = {
        coach.startReply(null, planDraft)
        focusCoach = true
        navController.popBackStack<Route.Settings>(inclusive = true)
        selectTab(Route.Coach)
    }
    // iOS QuickLogRequest: Snap It opens the Coach camera over Coach, so back returns to Coach; nothing is captured here.
    val quick by quickRequest.collectAsState()
    val settingUp = entry?.destination?.hasRoute(Route.Onboarding::class) == true
    LaunchedEffect(quick, settingUp) {
        val action = quick ?: return@LaunchedEffect
        if (navController.currentBackStackEntry?.destination?.hasRoute(Route.Onboarding::class) == true) return@LaunchedEffect
        quickRequest.value = null
        when (action) {
            QuickAction.SnapIt -> { selectTab(Route.Coach); navController.navigate(Route.CoachCamera()) { launchSingleTop = true } }
            QuickAction.OpenCoach -> { focusCoach = true; selectTab(Route.Coach) }
            QuickAction.Today -> selectTab(Route.Today)
            QuickAction.CoachReply -> selectTab(Route.Coach)
            QuickAction.Meal -> { selectTab(Route.Today); openedMeal()?.let {
                // One meal at a time: Back from a second notification does not walk through the first.
                if (navController.currentDestination?.hasRoute<Route.MealDetail>() == true) navController.popBackStack()
                navController.navigate(Route.MealDetail(it.toString()))
            } }
        }
    }
    val sideways = isSideways()
    // Sideways the camera cutout is at one end.
    val insets = ScaffoldDefaults.contentWindowInsets.union(WindowInsets.displayCutout)
    val railInsets = insets.only(WindowInsetsSides.Start)
    // Sideways the tabs stand beside the screen, so its height is left to the day and the chat.
    Row { if (root != null && sideways) NavigationRail(windowInsets = insets.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical)) {
        Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 4.dp), verticalArrangement = Arrangement.SpaceEvenly) {
            Tab.entries.forEach { tab ->
                NavigationRailItem(tab == current, { selectTab(tab.route) }, icon = { TabIcon(tab, tab == current) }, label = { TabLabel(tab) })
            }
        }
    }
    Scaffold(
        if (root != null && sideways) Modifier.weight(1f).consumeWindowInsets(railInsets) else Modifier.weight(1f),
        // Pushed screens such as meal detail draw edge to edge and handle their own insets.
        contentWindowInsets = if (root != null) insets else WindowInsets(0),
        topBar = {
            // Diary has its own actions; pushed screens such as meal detail bring their own bar.
            // Typing sideways leaves no room for a title.
            if (root != null && root != Tab.Diary && !(sideways && WindowInsets.isImeVisible)) TopAppBar(
                windowInsets = insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(current.label), Modifier.semantics { heading() },
                            style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        if (root == Tab.Coach) CoachModelMenu(connectionState, Modifier.weight(1f, fill = false)) { pick ->
                            // A reply under way is answered again with the new model.
                            val reanswering = coach.activity.value != null && pick != connectionState.selectedModel
                            connection?.selectModel(pick)
                            if (reanswering) connection?.noteReanswering()
                        }
                    }
                },
                actions = {
                    if (root == Tab.Coach) CoachHistoryButton(coach) { navController.navigate(Route.CoachHistory) }
                    IconButton(onClick = { navController.navigate(Route.Settings) }, Modifier.testTag("profileSettings")) {
                        Icon(painterResource(R.drawable.ic_profile), contentDescription = stringResource(R.string.app_profile_and_settings))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            // The keyboard covers the bar's place: the composer rides on the keyboard instead.
            if (root != null && !WindowInsets.isImeVisible) Column(if (sideways) Modifier.navigationBarsPadding() else Modifier) {
                // Above the tabs, so it covers neither Today's actions nor the Coach composer.
                AnimatedContent(timeZone?.notice, label = "timeZoneNotice") { notice ->
                    if (notice != null) TimeZoneToast(notice, onKeep = { appScope.launch { repository.timeZones.keepPrevious(profileID) } },
                        onShown = { appScope.launch { repository.timeZones.markNoticeShown(profileID) } },
                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                if (!sideways) ShortNavigationBar {
                    Tab.entries.forEach { tab ->
                        ShortNavigationBarItem(tab == current, { selectTab(tab.route) }, icon = { TabIcon(tab, tab == current) }, label = { TabLabel(tab) })
                    }
                }
            }
        },
    ) { padding ->
        CompositionLocalProvider(LocalPortions provides portions, LocalDeviceZone provides (timeZone?.deviceZone ?: ZoneId.systemDefault().id)) { NavHost(navController, startDestination = Route.Today, Modifier.padding(padding).consumeWindowInsets(padding)) {
            composable<Route.Today> { entry ->
                // Capture screens hand back the saved meal through this entry, for the "Saved on this phone" receipt.
                val saved by entry.savedStateHandle.getStateFlow<String?>(SAVED_MEAL_ID, null).collectAsStateWithLifecycle()
                LaunchedEffect(saved) {
                    saved?.let { today.showReceipt(UUID.fromString(it)); entry.savedStateHandle[SAVED_MEAL_ID] = null }
                }
                TodayScreen(
                    today,
                    onOpenMeal = { navController.navigate(Route.MealDetail(it.toString())) },
                    onSnapIt = { quickRequest.value = QuickAction.SnapIt },
                    onLogWithPip = { focusCoach = true; selectTab(Route.Coach) },
                    // As iOS Today: the current day (a new one when it has turned over), not a recorded-day target.
                    onAddManually = { navController.navigate(Route.ManualEntry(null, null, describe = true)) },
                    onLogMeal = { navController.navigate(Route.Composer) },
                    onAddWeight = { navController.navigate(Route.WeightEditor()) },
                    onEditGoals = { navController.navigate(Route.Goals) },
                    onPipOffer = tellCoach.takeIf { connectionState.provider != CoachProvider.onDevice },
                    update = update, whatsNew = whatsNew, onUpdate = { rateMivu(host::tryStart) },
                    timeZone = timeZone,
                    onUseDeviceZone = { appScope.launch { repository.timeZones.follow(profileID) } },
                )
            }
            composable<Route.Diary> { entry ->
                val diary = viewModel(key = "diary-$profileID") { DiaryViewModel(repository, profileID, SampleMode.enabled) }
                val saved by entry.savedStateHandle.getStateFlow<String?>(SAVED_MEAL_ID, null).collectAsStateWithLifecycle()
                LaunchedEffect(saved) {
                    saved?.let { diary.showReceipt(UUID.fromString(it)); entry.savedStateHandle[SAVED_MEAL_ID] = null }
                }
                DiaryScreen(
                    diary,
                    onOpenMeal = { navController.navigate(Route.MealDetail(it.toString())) },
                    onAskPip = { ask ->
                        askPip(ask)
                        (ask as? AskPip.Day)?.dayID?.let { coach.seek(CoachSeekTarget.Day(it)) }
                        selectTab(Route.Coach)
                    },
                    onLogWithPip = { askPip(it); selectTab(Route.Coach) },
                    onEnterNutrition = { navController.navigate(Route.ManualEntry(it.toString(), null)) },
                    onProfile = { navController.navigate(Route.Settings) },
                    onAddWeight = { navController.navigate(Route.WeightEditor(dayID = it.toString())) },
                    onAddWorkout = { date, day -> navController.navigate(Route.WorkoutEditor(date, day.toString())) },
                    onOpenWorkout = { navController.navigate(Route.WorkoutDetail(it.toString())) },
                )
            }
            composable<Route.MealDetail> { entry ->
                val mealID = UUID.fromString(entry.toRoute<Route.MealDetail>().mealID)
                val model = viewModel { MealDetailViewModel(repository, profileID, mealID, SampleMode.enabled, createSavedStateHandle()) }
                // Reviewed plays on Today only when Today opened this meal.
                val fromToday = remember(entry) { navController.todayOrigin() != null }
                MealDetailScreen(
                    model,
                    onBack = { navController.popBackStack() },
                    // As iOS dismisses meal detail first: the tab it came from is not left on it.
                    onAskPip = { ask ->
                        askPip(ask)
                        // iOS askPip: Coach opens at the turn that logged the meal, else at the meal's day.
                        model.state.value?.meal?.let { coach.seekSource(it.id, it.dayID) }
                        navController.popBackStack(); selectTab(Route.Coach)
                    },
                    onAddFoodManually = { navController.navigate(Route.ManualEntry(null, mealID.toString())) },
                    account = connectionState.account,
                    // Live analysis runs through Coach, as on iOS: the meal's own saved turn runs again.
                    onRetryAnalysis = { if (SampleMode.enabled) onMealCaptured(profileID) else coach.retryMeal(mealID) },
                    onReviewed = { if (fromToday) today.receiveReviewed(it) },
                )
            }
            composable<Route.WorkoutDetail> { entry ->
                val id = UUID.fromString(entry.toRoute<Route.WorkoutDetail>().sessionID)
                WorkoutDetailScreen(
                    viewModel { WorkoutDetailViewModel(repository, profileID, id) },
                    onBack = { navController.popBackStack() },
                    onEdit = { date, session -> navController.navigate(Route.WorkoutEditor(date, sessionID = session.toString())) },
                    onAskPip = { askPip(it); navController.popBackStack(); selectTab(Route.Coach) },
                )
            }
            composable<Route.Progress> {
                val model = viewModel(key = "progress-$profileID") { ProgressViewModel(repository, profileID) }
                ProgressScreen(
                    model,
                    onOpenDetail = { navController.navigate(Route.ProgressDetail(it.name, model.range.value.name)) },
                    onOpenGoals = { navController.navigate(Route.Goals) },
                    onOpenDiary = { selectTab(Route.Diary) },
                )
            }
            composable<Route.ProgressDetail> { entry ->
                val route = entry.toRoute<Route.ProgressDetail>()
                val model = viewModel {
                    ProgressDetailViewModel(repository, profileID, ProgressDetailKind.valueOf(route.kind), ProgressRange.valueOf(route.range))
                }
                ProgressDetailScreen(
                    model,
                    onBack = { navController.popBackStack() },
                    onEditWeight = { navController.navigate(Route.WeightEditor(weightID = it.toString())) },
                    onAddWeight = { navController.navigate(Route.WeightEditor()) },
                    onAddWorkout = { navController.navigate(Route.WorkoutEditor(it)) },
                    onOpenWorkout = { navController.navigate(Route.WorkoutDetail(it.toString())) },
                    onAskPip = { askPip(it); navController.popBackStack(); selectTab(Route.Coach) },
                )
            }
            composable<Route.Coach> {
                CoachScreen(
                    coach,
                    onOpenMeal = { navController.navigate(Route.MealDetail(it.toString())) },
                    onSeeToday = { selectTab(Route.Today) },
                    focusRequested = focusCoach,
                    onFocusConsumed = { focusCoach = false },
                    onOpenCamera = { navController.navigate(Route.CoachCamera(it)) },
                    connection = connectionState,
                    onAgree = { connection?.recordConsent() },
                    onConnect = connect,
                    onOpenDestination = {
                        navController.navigate(when (it) {
                            CoachDestination.connection -> Route.Connection
                            CoachDestination.profiles -> Route.Profiles
                            CoachDestination.backup -> Route.BackupExport
                            CoachDestination.settings, CoachDestination.nutritionSource -> Route.Settings
                        })
                    },
                    checkIn = today, // the weigh-in bubble is Today's check-in
                    onOpenWorkout = { navController.navigate(Route.WorkoutDetail(it.toString())) },
                    onReportProblem = { navController.navigate(Route.Feedback(FeedbackKind.Bug.name, FeedbackContext.of(it).code)) },
                    onUndoModel = { connection?.undoModelChange() },
                    onDismissModelNotice = { connection?.dismissModelNotice() },
                )
            }
            composable<Route.CoachHistory> {
                val zone by produceState(ZoneId.systemDefault()) {
                    value = withContext(Dispatchers.IO) {
                        runCatching { ZoneId.of(repository.database(profileID).head().profile.timeZoneID) }.getOrDefault(value)
                    }
                }
                CoachHistoryScreen(coach, zone, onOpen = { coach.seek(it); navController.popBackStack() },
                    onClose = { navController.popBackStack() })
            }
            composable<Route.Settings> {
                val profile by produceState<DiaryProfile?>(null) {
                    repository.changes.onStart { emit(Unit) }.collect {
                        value = withContext(Dispatchers.IO) { runCatching { repository.database(profileID).head().profile }.getOrNull() } ?: value
                    }
                }
                var deleting by remember { mutableStateOf<DiaryProfile?>(null) }
                DeleteProfileDialog(deleting, deleteProfile, appScope, onDone = { deleting = null })
                SettingsScreen(connectionState, onOpenConnection = { navController.navigate(Route.Connection) },
                    onOpenGoals = { navController.navigate(Route.Goals) },
                    onOpenPreferences = { navController.navigate(Route.DiaryPreferences) },
                    onRedoSetup = { navController.navigate(Route.Onboarding) },
                    onOpenBackup = { navController.navigate(Route.BackupExport) },
                    onOpenFeedback = { navController.navigate(Route.Feedback()) },
                    profileName = profile?.name, onOpenProfiles = { navController.navigate(Route.Profiles) }, onDeleteProfile = { deleting = profile },
                    onUpdate = if (update?.available?.collectAsStateWithLifecycle()?.value == null) null else { { rateMivu(host::tryStart) } },
                    health = { health?.let { HealthSettings(it, profileID, appScope) } },
                    onBack = { navController.popBackStack() })
            }
            composable<Route.Profiles> {
                ProfilesScreen(profileID, repository, deleteProfile, onBack = { navController.popBackStack() }, workScope = appScope)
            }
            composable<Route.Feedback> { entry ->
                val route = entry.toRoute<Route.Feedback>()
                FeedbackScreen(FeedbackKind.entries.firstOrNull { it.name == route.kind } ?: FeedbackKind.Bug,
                    FeedbackContext.fromCode(route.context), onBack = { navController.popBackStack() })
            }
            composable<Route.BackupExport> {
                // As iOS snapshotForExport: export is the one path that reads a whole snapshot.
                BackupExportScreen(profileID, repository, snapshot = { repository.database(profileID).snapshot() },
                    currentProfile = { (repository.bootstrapState.value as? Bootstrap.Ready)?.profileID },
                    onBack = { navController.popBackStack() },
                    // The app scope: switching diaries replaces this screen, which must not cancel the switch.
                    onImported = { id -> appScope.launch { repository.choose(id) } }, workScope = appScope, backup = backup)
            }
            composable<Route.Connection> {
                ConnectionScreen(
                    connectionState,
                    onAgree = { connection?.recordConsent() },
                    onConnect = connect,
                    onCancel = { connection?.cancelConnection() },
                    onSelectModel = { connection?.selectModel(it) },
                    // Leaving the screen must not stop (or drop) a disconnect halfway through deleting the session.
                    onDisconnect = { appScope.launch { withContext(NonCancellable) { connection?.disconnect() } } },
                    onBack = { navController.popBackStack() },
                    onChoose = { connection?.choose(it) },
                    onDownloadNano = { connection?.startNanoDownload() },
                    onCheckAgain = { appScope.launch { connection?.checkEligibility(force = true) } },
                )
            }
            // Full screen over Coach: Coach is no longer resumed, so Pip hides; the draft lives in the activity's model.
            dialog<Route.CoachCamera>(
                dialogProperties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
            ) { entry ->
                CoachCameraScreen(coach, entry.toRoute<Route.CoachCamera>().retaking,
                    onClose = { navController.popBackStack<Route.CoachCamera>(inclusive = true) })
            }
            // The screen owns back (and Escape), so an edited draft always asks before it is discarded.
            dialog<Route.ManualEntry>(
                dialogProperties = DialogProperties(dismissOnBackPress = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
            ) { entry ->
                val route = entry.toRoute<Route.ManualEntry>()
                val model = viewModel {
                    ManualNutritionViewModel(repository, profileID, route.dayID?.let(UUID::fromString), route.mealID?.let(UUID::fromString),
                        createSavedStateHandle())
                }
                val leave = { navController.popBackStack<Route.ManualEntry>(inclusive = true) }
                // iOS `todayAskPip`: only from Today, and only when a model can analyze what is described.
                val describe = route.describe && connectionState.canInfer
                ManualNutritionScreen(model, onClose = { leave() }, onSaved = { id ->
                    navController.previousBackStackEntry?.savedStateHandle?.set(SAVED_MEAL_ID, id.toString())
                    leave()
                },
                    askPip = tellCoach.takeIf { describe },
                    // The camera opens once the form has gone, so the two never stack.
                    onSnapIt = if (describe) { { leave(); quickRequest.value = QuickAction.SnapIt } } else null)
            }
            // The Progress editors, full screen as manual entry: the screen owns back so an edit asks before it is discarded.
            val editor = DialogProperties(dismissOnBackPress = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
            dialog<Route.WeightEditor>(dialogProperties = editor) { entry ->
                val route = entry.toRoute<Route.WeightEditor>()
                val model = viewModel {
                    WeightEditorViewModel(repository, profileID, route.dayID?.let(UUID::fromString), route.weightID?.let(UUID::fromString))
                }
                WeightEditorScreen(model, onClose = { navController.popBackStack<Route.WeightEditor>(inclusive = true) })
            }
            dialog<Route.WorkoutEditor>(dialogProperties = editor) { entry ->
                val route = entry.toRoute<Route.WorkoutEditor>()
                val model = viewModel {
                    WorkoutEditorViewModel(repository, profileID, route.localDate, route.dayID?.let(UUID::fromString), route.sessionID?.let(UUID::fromString))
                }
                WorkoutEditorScreen(model, onClose = { navController.popBackStack<Route.WorkoutEditor>(inclusive = true) })
            }
            dialog<Route.Goals>(dialogProperties = editor) {
                GoalEditorScreen(viewModel { GoalEditorViewModel(repository, profileID) },
                    onClose = { navController.popBackStack<Route.Goals>(inclusive = true) },
                    onSendPlan = { navController.popBackStack<Route.Goals>(inclusive = true); sendPlan() })
            }
            dialog<Route.DiaryPreferences>(dialogProperties = editor) {
                DiaryPreferencesScreen(viewModel { DiaryPreferencesViewModel(repository, profileID) },
                    onClose = { navController.popBackStack<Route.DiaryPreferences>(inclusive = true) }) {
                    timeZone?.let {
                        TimeZoneSettings(it, onAutomatic = { on -> appScope.launch { with(repository.timeZones) { if (on) follow(profileID) else pin(profileID) } } },
                            onOpenPicker = { navController.navigate(Route.TimeZone) { launchSingleTop = true } })
                    }
                }
            }
            // A dialog too, so Diary preferences and its draft stay open under it.
            dialog<Route.TimeZone>(dialogProperties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
                val close = { navController.popBackStack<Route.TimeZone>(inclusive = true); Unit }
                TimeZonePicker(timeZone?.profileZone, onChoose = { zone ->
                    appScope.launch { repository.timeZones.pin(profileID, zone) }
                    close()
                }, onBack = close)
            }
            // Full screen; the screen owns back after its first step, where back is "Later".
            dialog<Route.Onboarding>(dialogProperties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
                val model = viewModel {
                    OnboardingViewModel(repository, profileID, connection?.state ?: MutableStateFlow(ConnectionState()),
                        { connection?.inference() ?: { _, _ -> throw SessionError.NoActiveSession } }, createSavedStateHandle())
                }
                // Tuning targets needs ChatGPT as the provider, as iOS's "Tune with ChatGPT" sets it before signing in.
                OnboardingScreen(model, onAgree = { connection?.recordConsent() },
                    onConnect = { connection?.choose(CoachProvider.chatGPT); if (connection?.state?.value?.planAuthorized != true) connect() },
                    onFinish = { repository.finishSetup(profileID); navController.popBackStack<Route.Onboarding>(inclusive = true) },
                    onSendPlan = sendPlan,
                    onChooseNano = { connection?.choose(CoachProvider.onDevice) }, onDownloadNano = { connection?.startNanoDownload() })
            }
            // Sample mode only: Today offers "Log meal" there. Analysis runs outside the screen, after it closes.
            dialog<Route.Composer>(
                dialogProperties = DialogProperties(dismissOnBackPress = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
            ) { entry ->
                val context = LocalContext.current.applicationContext
                val model = viewModel { MealComposerViewModel(repository, profileID, context, createSavedStateHandle()) }
                // "Enter nutrition manually" hands its saved meal back through this entry.
                val manualSaved by entry.savedStateHandle.getStateFlow<String?>(SAVED_MEAL_ID, null).collectAsStateWithLifecycle()
                val leave = { navController.popBackStack<Route.Composer>(inclusive = true) }
                MealComposerScreen(model, manualSaved?.let(UUID::fromString), onClose = { leave() }, onSaved = { id ->
                    navController.previousBackStackEntry?.savedStateHandle?.set(SAVED_MEAL_ID, id.toString())
                    leave()
                    onMealCaptured(profileID)
                }, onEnterManually = { navController.navigate(Route.ManualEntry(null, null)) })
            }
        } }
    } }
    // As iOS, over any tab once no route (capture, manual entry, meal detail) covers it, so it waits instead of being dropped.
    if (connectionState.showsPlanWelcome && root != null) PlanWelcome { connection?.acknowledgePlanWelcome() }
    if (connectionState.showsNotEligibleNotice && root != null) PlanNotEligible { connection?.acknowledgeNotEligibleNotice() }
}

/** Today's portions plan and the Portions | Grams switch, for every tab; a past day in the Diary tab sets its own plan. */
@Composable
private fun portionDisplay(today: TodayViewModel): PortionDisplay {
    val context = LocalContext.current
    val preferences = remember { DiaryRepository.preferences(context) }
    var showGrams by remember { mutableStateOf(preferences.getBoolean(PORTIONS_SHOW_GRAMS, false)) }
    val (plan, dayID) = remember(today) { today.state.map { it?.plan to it?.activeDayID }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(null to null).value
    return PortionDisplay(plan, dayID, showGrams) { showGrams = it; preferences.edit { putBoolean(PORTIONS_SHOW_GRAMS, it) } }
}

/**
 * iOS Chat history toolbar button. Its accessibility actions page the timeline as iOS `accessibilityPageAction` does:
 * load (or retry) earlier and later messages around the reader's visible rows.
 */
@Composable
private fun CoachHistoryButton(coach: CoachViewModel, onOpen: () -> Unit) {
    val state by coach.timeline.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    fun action(direction: CoachHistoryWindow.Direction): CustomAccessibilityAction? {
        val earlier = direction == CoachHistoryWindow.Direction.earlier
        val label = when (if (earlier) state.earlier else state.later) {
            CoachHistoryWindow.EdgeState.Available -> if (earlier) R.string.app_load_earlier else R.string.app_load_later
            is CoachHistoryWindow.EdgeState.Failed -> if (earlier) R.string.retry_earlier_messages else R.string.retry_later_messages
            else -> return null
        }
        return CustomAccessibilityAction(resources.getString(label)) {
            if (earlier) coach.loadEarlier(coach.visible) else coach.loadLater(coach.visible)
            true
        }
    }
    val actions = listOfNotNull(action(CoachHistoryWindow.Direction.earlier), action(CoachHistoryWindow.Direction.later))
    IconButton(onOpen, Modifier.semantics { customActions = actions }) {
        Icon(painterResource(R.drawable.ic_history), contentDescription = stringResource(R.string.chat_history))
    }
}

@Composable
private fun connectionState(connection: ChatGPTConnection?) =
    connection?.state?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(ConnectionState()) }
