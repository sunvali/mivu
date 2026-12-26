package com.yakov103.mivu.ui.onboarding

import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.yakov103.mivu.R
import com.yakov103.mivu.analysis.ResponsesClient
import com.yakov103.mivu.coach.CoachInferenceInput
import com.yakov103.mivu.coach.CoachInferenceResult
import com.yakov103.mivu.connection.AccountState
import com.yakov103.mivu.connection.ConnectionNotice
import com.yakov103.mivu.connection.ConnectionState
import com.yakov103.mivu.connection.CoachProvider
import com.yakov103.mivu.connection.NanoStatus
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.FoodGroup
import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.PortionValues
import com.yakov103.mivu.diary.TrackingPlan
import com.yakov103.mivu.locale
import com.yakov103.mivu.ui.meal.color
import com.yakov103.mivu.ui.meal.portionsTitle
import com.yakov103.mivu.ui.meal.title
import com.yakov103.mivu.ui.progress.GoalEditorValues
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.ProfileAbout
import com.yakov103.mivu.diary.ProfileAbout.Activity
import com.yakov103.mivu.diary.ProfileAbout.Pace
import com.yakov103.mivu.diary.ProfileAbout.Sex
import com.yakov103.mivu.diary.goal
import com.yakov103.mivu.diary.recordWeight
import com.yakov103.mivu.diary.setGoals
import com.yakov103.mivu.diary.updateProfile
import com.yakov103.mivu.diary.wakingDateLabel
import com.yakov103.mivu.onboarding.OnboardingAnswers
import com.yakov103.mivu.onboarding.OnboardingTargets
import com.yakov103.mivu.onboarding.kgPerWeek
import com.yakov103.mivu.pip.CompanionOutput
import com.yakov103.mivu.pip.CompanionPose
import com.yakov103.mivu.pip.CompanionRuntime
import com.yakov103.mivu.pip.CompanionSurface
import com.yakov103.mivu.pip.MotionPolicy.Playback
import com.yakov103.mivu.pip.PipAssets
import com.yakov103.mivu.pip.PipCompanion
import com.yakov103.mivu.pip.PipGestureLibrary
import com.yakov103.mivu.pip.PipRigScene
import com.yakov103.mivu.pip.rememberMotionPlayback
import com.yakov103.mivu.ui.DialogSystemBarIcons
import com.yakov103.mivu.ui.MeasureRuler
import com.yakov103.mivu.ui.progress.editorFailure
import com.yakov103.mivu.ui.progress.fieldText
import com.yakov103.mivu.ui.progress.progressNumber
import com.yakov103.mivu.ui.settings.ChatGPTConnectButton
import com.yakov103.mivu.ui.settings.ChatGPTPlanHint
import com.yakov103.mivu.ui.settings.ConnectStyle
import com.yakov103.mivu.ui.settings.PlanCopy
import com.yakov103.mivu.ui.meal.FoodWatchNote
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.KG_PER_LB
import com.yakov103.mivu.ui.today.WhiteCard
import com.yakov103.mivu.ui.today.isLargeText
import com.yakov103.mivu.ui.typedTextStyle
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.Year
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.properties.ReadWriteProperty
import kotlin.random.Random
import kotlin.reflect.KProperty
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

// Port of ios/Mivu/Onboarding/OnboardingView.swift: Pip asks one question per screen, shows the formula targets at once, and
// ChatGPT can tune them on the last screen. Saving writes the profile, weight and goal. Opens once on a diary this launch
// created, and from Settings.


/** One decimal, as iOS stores weights and shows pounds. */
private fun tenth(value: Double) = (value * 10).roundToLong() / 10.0

private fun shownHeight(cm: Double, metric: Boolean) = (if (metric) cm else cm / 2.54).roundToInt().toString()
private fun shownWeight(kg: Double, metric: Boolean) = String.format(Locale.ROOT, "%.1f", tenth(if (metric) kg else kg / KG_PER_LB))
private fun feetAndInches(inches: Double) = inches.roundToInt().let { "${it / 12}′ ${it % 12}″" }
private fun plain(resources: Resources, value: Double, maxDecimals: Int) = NumberFormat.getNumberInstance(resources.locale).apply {
    maximumFractionDigits = maxDecimals
    isGroupingUsed = false
}.format(value)
private fun monthAndYear(resources: Resources, at: Instant) =
    DateTimeFormatter.ofPattern(resources.getString(R.string.date_month_year), resources.locale).format(at.atZone(ZoneId.systemDefault()))

/** A one-shot Pip reaction; a fresh id replays the same pose. */
data class PipReaction(val pose: CompanionPose, val id: UUID = UUID.randomUUID())

// 18, not iOS's 13: Google's ML Kit GenAI terms (Gemini Nano) bar apps likely to be used by anyone under 18.
private const val MIN_AGE = 18
private const val DEFAULT_HEIGHT = "170"
private const val DEFAULT_WEIGHT = "70.0"

/**
 * Setup's answers and step, kept in [savedState] so they survive process death; numbers stay as typed, in the chosen
 * unit, and are read as metric. [inference] binds one request to the connection current now (`ChatGPTConnection.inference`).
 */
class OnboardingViewModel(
    private val repository: DiaryRepository,
    private val profileID: UUID,
    val connection: StateFlow<ConnectionState>,
    private val inference: () -> suspend (List<CoachInferenceInput>, JsonObject?) -> CoachInferenceResult,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    @Suppress("EnumEntryName") // iOS case names
    enum class Step { hello, height, weight, birthYear, sex, goal, pace, diet, results }

    private fun <T> saved(key: String, initial: T) = object : ReadWriteProperty<Any?, T> {
        val state = mutableStateOf(if (savedState.contains(key)) savedState.get<T>(key) as T else initial)
        override fun getValue(thisRef: Any?, property: KProperty<*>) = state.value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) { state.value = value; savedState[key] = value }
    }

    val thisYear = Year.now().value

    var step by saved("step", Step.hello); private set
    // Height and weights are text in the shown unit (centimetres or inches, kilograms or pounds); values are read as metric.
    var heightText by saved("height", DEFAULT_HEIGHT)
    var weightText by saved("weight", DEFAULT_WEIGHT)
    var targetText by saved("target", "")
    private val defaultBirthYear = (thisYear - 30).toString()
    var birthYearText by saved("birthYear", defaultBirthYear)
    var sex by saved("sex", Sex.unspecified); private set
    private var sexChosen by saved("sexChosen", false)
    var activity by saved<Activity?>("activity", null); private set
    var pace by saved("pace", Pace.steady); private set
    private var tags by saved("dietTags", ArrayList<String>())
    var notes by saved("notes", ""); private set
    var metricHeight by saved("metricHeight", true); private set
    var metricWeight by saved("metricWeight", true); private set
    var kcalText by saved("kcal", ""); private set
    var proteinText by saved("protein", "")
    var carbsText by saved("carbs", "")
    var fatText by saved("fat", "")
    /** The checked ChatGPT reply's explanation; null while the targets are the estimate. */
    var explanation by saved<String?>("explanation", null); private set
    /** Track in portions: the switch on the targets step, its three numbers, and whether the person typed one. */
    var portionsOn by saved("portions", false); private set
    private var budget by saved("budget", ArrayList(FoodGroup.entries.map { "" }))
    private var budgetEdited by saved("budgetEdited", false)
    private var prefilled by saved("prefilled", false)

    var asking by mutableStateOf(false); private set
    var askFailed by mutableStateOf(false); private set
    var saving by mutableStateOf(false); private set
    var saveError by mutableStateOf<String?>(null)
    var saved by mutableStateOf(false); private set
    var sendingPlan by mutableStateOf(false); private set
    var reaction by mutableStateOf<PipReaction?>(PipReaction(CompanionPose.Greeting)); private set
    private var ask: Job? = null

    val dietTags: List<String> get() = tags
    val holdsPregnancy get() = OnboardingAnswers.PREGNANCY_TAG in tags
    fun sexIsChosen(choice: Sex) = sexChosen && sex == choice
    /** Activity shows as "On my feet some" until another is picked, as the estimate assumes. */
    val shownActivity get() = activity ?: Activity.some

    val heightCm: Double? get() = progressNumber(heightText)?.let { if (metricHeight) it else it * 2.54 }
    private fun kg(text: String) = progressNumber(text)?.let { if (metricWeight) it else it * KG_PER_LB }
    val weightKg get() = kg(weightText)
    val targetKg get() = kg(targetText)
    val birthYear get() = birthYearText.trim().toIntOrNull()

    val heightValid get() = heightCm?.let { it in 50.0..272.0 } == true
    val weightValid get() = weightKg?.let { it in 20.0..400.0 } == true
    val targetValid get() = targetKg?.let { it in 20.0..400.0 } == true
    val birthYearValid get() = birthYear?.let { it in 1900..thisYear - MIN_AGE } == true
    val tooYoung get() = birthYear?.let { it in thisYear - MIN_AGE + 1..thisYear } == true

    val answers: OnboardingAnswers? get() {
        val height = heightCm ?: return null
        val weight = weightKg ?: return null
        val year = birthYear ?: return null
        return OnboardingAnswers(ProfileAbout(height, year, sex, pace, dietTags, notes, activity), weight, targetKg ?: weight)
    }

    fun portionText(group: FoodGroup) = budget[group.ordinal]
    fun editPortion(group: FoodGroup, text: String) { budget = ArrayList(budget).also { it[group.ordinal] = text }; budgetEdited = true }
    fun editKcal(text: String) { kcalText = text; suggestBudget() }
    fun trackPortions(on: Boolean) { portionsOn = on; suggestBudget() }

    /** Fills the portion numbers from the targets until the person types one of their own. */
    private fun suggestBudget() {
        if (!portionsOn || budgetEdited) return
        val suggested = TrackingPlan.suggestedBudget(targets, TrackingPlan.DEFAULT_SIZES)
        budget = ArrayList(FoodGroup.entries.map { fieldText(suggested[it]) })
    }

    val targets get() = NutritionValues(progressNumber(kcalText), progressNumber(carbsText), progressNumber(proteinText), progressNumber(fatText))

    val canContinue: Boolean get() = when (step) {
        Step.height -> heightValid
        Step.weight -> weightValid
        Step.birthYear -> birthYearValid
        Step.goal -> targetValid && answers?.targetIsHealthy == true
        // The age rule again: a saved profile can prefill a birth year after its step was passed.
        Step.results -> birthYearValid && !asking && !saving && targets.let { t -> listOf(t.kcal, t.protein, t.carbs, t.fat).all { (it ?: -1.0) >= 0 } } &&
            (!portionsOn || budget.all(GoalEditorValues::validBudget))
        else -> true
    }

    init {
        if (!prefilled) prefill()
        // As iOS: connecting from the targets screen asks ChatGPT as soon as the account is ready.
        viewModelScope.launch {
            connection.map { it.tunesTargets }.distinctUntilChanged().collect { if (it && step == Step.results && explanation == null && !asking) askChatGPT() }
        }
    }

    /** What is saved, so Settings' "Redo setup with Pip" starts from it; answers already given are never replaced. */
    private fun prefill() = viewModelScope.launch {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val db = repository.database(profileID)
                val (profile, weight) = db.read { tx -> tx.head.profile to tx.head.activeDayID?.let(tx::dayWeight) }
                val today = LocalDate.now(ZoneId.of(profile.timeZoneID, ZoneId.SHORT_IDS)).toString()
                Triple(profile, weight, db.goal(today))
            }.getOrNull()
        } ?: return@launch
        val (profile, weight, goal) = loaded
        val target = goal?.goalWeightKg
        // Only what has not been answered yet, so a slow load never replaces an answer.
        if (heightText == DEFAULT_HEIGHT && birthYearText == defaultBirthYear && !sexChosen && activity == null && tags.isEmpty() && notes.isEmpty()) {
            // Chips chosen in Settings or through Pip before any setup carry into the answers.
            profile.about?.let { about ->
                heightText = shownHeight(about.heightCm, metricHeight); birthYearText = about.birthYear.toString()
                sex = about.sex; sexChosen = true; activity = about.activity; pace = about.pace; notes = about.healthNotes
            }
            tags = ArrayList(profile.dietTags)
        }
        if (weight != null && weightText == DEFAULT_WEIGHT) {
            metricWeight = weight.unit != "lb"
            weightText = shownWeight(if (weight.unit == "lb") weight.value * KG_PER_LB else weight.value, metricWeight)
        }
        if (target != null && targetText.isEmpty()) targetText = shownWeight(target, metricWeight)
        // Redoing setup starts from the plan the person already has: a budget kept while switched off is not re-suggested.
        goal?.plan?.takeIf { !portionsOn && !budgetEdited }?.let { plan ->
            portionsOn = plan.isPortions
            budget = ArrayList(FoodGroup.entries.map { fieldText(plan.budget[it]) }); budgetEdited = plan.budget != PortionValues()
        }
        prefilled = true
    }

    fun react(pose: CompanionPose) { reaction = PipReaction(pose) }

    fun toggleDiet(tag: String) { tags = ArrayList(if (tag in tags) tags - tag else tags + tag) }

    fun updateNotes(text: String) { notes = text.take(2_000) }

    fun choosePace(choice: Pace) { pace = choice }

    fun chooseActivity(choice: Activity) { activity = choice }

    /** Picks a sex and moves on, as iOS's cards; "Skip" is the unspecified one. */
    fun chooseSex(choice: Sex) { sex = choice; sexChosen = true; advance() }

    /** Converts what is typed, so the stored metric value stays put. */
    fun useMetricHeight(metric: Boolean) {
        if (metric == metricHeight) return
        heightCm?.let { heightText = shownHeight(it, metric) }
        metricHeight = metric
    }

    fun useMetricWeight(metric: Boolean) {
        if (metric == metricWeight) return
        val weight = weightKg
        val target = targetKg
        metricWeight = metric
        weight?.let { weightText = shownWeight(it, metric) }
        target?.let { targetText = shownWeight(it, metric) }
    }

    fun advance() = go(Step.entries.getOrElse(step.ordinal + 1) { Step.results })

    fun back() = go(Step.entries.getOrElse(step.ordinal - 1) { Step.hello })

    fun go(next: Step) {
        val forward = next.ordinal > step.ordinal
        if (next == Step.goal && targetText.isEmpty()) targetText = weightText
        // Leaving the targets drops any ChatGPT answer still on its way; it was asked for the old answers.
        ask?.cancel(); ask = null; asking = false
        step = next
        when (next) {
            Step.height -> react(CompanionPose.Attentive)
            Step.results -> if (forward) showEstimate()
            else -> react(if (forward) CompanionPose.Saved else CompanionPose.Resting) // back leaves thinking or recovery
        }
    }

    private fun show(values: NutritionValues) {
        kcalText = fieldText(values.kcal); proteinText = fieldText(values.protein)
        carbsText = fieldText(values.carbs); fatText = fieldText(values.fat)
        suggestBudget()
    }

    private fun showEstimate() {
        val answers = answers ?: return
        show(answers.estimate(thisYear)); explanation = null; askFailed = false
        if (connection.value.tunesTargets) askChatGPT() else react(CompanionPose.Saved)
    }

    /** One request with the answers; a reply that passes the checks replaces the estimate, anything else keeps it. */
    fun askChatGPT() {
        val answers = answers ?: return
        if (ask?.isActive == true) return
        asking = true; askFailed = false
        react(CompanionPose.Thinking)
        ask = viewModelScope.launch {
            try {
                val respond = inference()
                val result = respond(OnboardingTargets.input(answers, answers.estimate(thisYear), thisYear), null)
                val parsed = OnboardingTargets.parse(result.text, answers.floor) ?: throw ResponsesClient.Failure.Malformed("setup targets") // not shown: an internal error
                show(parsed.targets); explanation = parsed.explanation
                react(CompanionPose.Saved)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                askFailed = true
                react(CompanionPose.Recovery)
            } finally {
                if (isActive) asking = false // a cancelled request leaves `asking` to its replacement
            }
        }
    }

    /** iOS `save()`: the stored profile's answers, the weight when it changed, and today's exact goal. [sendPlan] then asks Pip for the dietitian's plan. */
    fun save(sendPlan: Boolean = false) {
        val answers = answers ?: return
        if (!canContinue) return
        val targets = targets
        val portions = if (portionsOn) PortionValues.of { progressNumber(portionText(it)) } else null
        sendingPlan = sendPlan
        saving = true; saveError = null
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val db = repository.database(profileID)
                    // The stored profile, not a cached one: Coach may have edited it, or a failed save already wrote `about`.
                    val latest = db.head().profile
                    // The answers now hold the chips, as on iOS.
                    db.updateProfile(latest.copy(about = answers.about, looseDietTags = null), latest)
                    val savedKg = db.read { tx -> tx.head.activeDayID?.let(tx::dayWeight) }?.let { if (it.unit == "lb") it.value * KG_PER_LB else it.value }
                    if (savedKg?.let { abs(it - answers.weightKg) >= 0.05 } != false) db.recordWeight(tenth(answers.weightKg))
                    // The day Today shows, so targets saved between midnight and the cutoff appear at once.
                    val today = db.read { tx -> tx.head.activeDayID?.let(tx::day)?.localDate } ?: wakingDateLabel(Instant.now(), latest.timeZoneID)
                    val existing = db.goal(today, exact = true)
                    db.setGoals(GoalRecord(existing?.id ?: UUID.randomUUID(), today, latest.timeZoneID, existing?.revision ?: 0, targets,
                        tenth(answers.targetKg), existing?.exerciseCreditEnabled ?: false,
                        // The plan sits beside the gram targets. The switch decides its kind; the budget and sizes stay for the next time.
                        (existing?.plan ?: db.goal(today)?.plan).let { plan ->
                            if (portions != null) TrackingPlan(TrackingPlan.PORTIONS, portions, plan?.sizes ?: TrackingPlan.DEFAULT_SIZES)
                            else if (plan?.isPortions == true) plan.copy(kind = TrackingPlan.CALORIES) else plan
                        }), existing?.revision)
                }
                saved = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                saveError = editorFailure(repository.context.resources, e, R.string.setup_answers_kept)
            } finally {
                saving = false
            }
        }
    }
}

/** Full screen setup hosted by Pip. [onFinish] closes it: "Later", or after the targets are saved. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    model: OnboardingViewModel, onAgree: () -> Unit, onConnect: () -> Unit, onFinish: () -> Unit, onSendPlan: () -> Unit = {},
    onChooseNano: () -> Unit = {}, onDownloadNano: () -> Unit = {},
) {
    val connection by model.connection.collectAsStateWithLifecycle()
    val step = model.step
    LaunchedEffect(model.saved) { if (model.saved) { onFinish(); if (model.sendingPlan) onSendPlan() } }
    BackHandler { if (step == OnboardingViewModel.Step.hello) onFinish() else model.back() } // Back on the first step is "Later"
    val pip = rememberSetupPip(model)
    DialogSystemBarIcons()
    val imeVisible = WindowInsets.isImeVisible
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp)) {
                if (step == OnboardingViewModel.Step.hello) {
                    TextButton(onFinish, Modifier.align(Alignment.CenterEnd).heightIn(min = 48.dp).testTag("onboardingLater")) { Text(stringResource(R.string.setup_later)) }
                } else {
                    IconButton({ model.back() }, Modifier.align(Alignment.CenterStart).testTag("onboardingBack")) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                    }
                }
                if (step == OnboardingViewModel.Step.sex) {
                    TextButton({ model.chooseSex(Sex.unspecified) }, Modifier.align(Alignment.CenterEnd).heightIn(min = 48.dp).testTag("onboardingSkip")) { Text(stringResource(R.string.setup_skip)) }
                }
                if (step == OnboardingViewModel.Step.diet) {
                    TextButton({ model.advance() }, Modifier.align(Alignment.CenterEnd).heightIn(min = 48.dp).testTag("onboardingSkip")) { Text(stringResource(R.string.setup_skip)) }
                }
            }
            // As the mockup: hello has no progress yet, so the bar starts on the first question.
            if (step != OnboardingViewModel.Step.hello) {
                val label = stringResource(R.string.setup_progress)
                val position = stringResource(R.string.setup_step, step.ordinal + 1, OnboardingViewModel.Step.entries.size)
                LinearProgressIndicator(
                    progress = { step.ordinal / (OnboardingViewModel.Step.entries.size - 1f) },
                    modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 16.dp).semantics {
                        contentDescription = label
                        stateDescription = position
                    },
                )
            }
            val scroll = rememberScrollState()
            val background = MaterialTheme.colorScheme.background
            Column(
                // Content that runs under the button fades out, so it reads as scrollable.
                Modifier.weight(1f).widthIn(max = 560.dp).fillMaxWidth().drawWithContent {
                    drawContent()
                    val top = size.height - 32.dp.toPx()
                    if (scroll.canScrollForward) drawRect(Brush.verticalGradient(listOf(Color.Transparent, background), top), Offset(0f, top))
                }.verticalScroll(scroll)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Page(model, connection, pip, if (imeVisible) 64.dp else 96.dp, onAgree, onConnect, onChooseNano, onDownloadNano)
            }
            Actions(model)
        }
    }
}

@Composable
private fun Actions(model: OnboardingViewModel) {
    val step = model.step
    // Sex advances on a card tap, so it has no Continue.
    if (step == OnboardingViewModel.Step.sex) return
    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        model.saveError?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium) }
        Button(
            onClick = { if (step == OnboardingViewModel.Step.results) model.save() else model.advance() },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("onboardingNext"),
            enabled = model.canContinue,
        ) {
            if (model.saving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            else Text(stringResource(when (step) {
                OnboardingViewModel.Step.hello -> R.string.setup_get_started
                OnboardingViewModel.Step.results -> R.string.setup_save_targets
                else -> R.string.setup_continue
            }), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Page(
    model: OnboardingViewModel, connection: ConnectionState, pip: SetupPip, pipSize: Dp,
    onAgree: () -> Unit, onConnect: () -> Unit, onChooseNano: () -> Unit, onDownloadNano: () -> Unit,
) {
    val focus = LocalFocusManager.current
    val resources = LocalResources.current
    when (model.step) {
        OnboardingViewModel.Step.hello -> {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { pip.Show(170.dp) }
            Header(stringResource(R.string.setup_hello_title), stringResource(R.string.setup_hello_note))
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Promise(R.drawable.ic_monitor_weight, stringResource(R.string.setup_promise_body), stringResource(R.string.setup_promise_body_note))
                Promise(R.drawable.ic_eco, stringResource(R.string.preferences_how_you_eat), stringResource(R.string.setup_promise_eat_note))
                Promise(R.drawable.ic_auto_awesome, stringResource(R.string.setup_promise_targets), stringResource(R.string.setup_promise_targets_note))
            }
        }
        OnboardingViewModel.Step.height -> {
            Header(stringResource(R.string.setup_height_title), null) { pip.Show(pipSize) }
            if (model.metricHeight) {
                MeasureRuler(stringResource(R.string.setup_height), model.heightText, { model.heightText = it }, 90.0..250.0, 1.0, stringResource(R.string.setup_cm), 170.0, "onboardingHeight")
            } else {
                MeasureRuler(stringResource(R.string.setup_height), model.heightText, { model.heightText = it }, 36.0..96.0, 1.0, "", 67.0, "onboardingHeight",
                    formatted = ::feetAndInches, majorEvery = 12)
            }
            UnitPicker(stringResource(R.string.setup_height_unit), model.metricHeight, stringResource(R.string.setup_cm), stringResource(R.string.setup_feet_inches), "onboardingHeightUnit", model::useMetricHeight)
            if (!model.heightValid) InvalidNote()
        }
        OnboardingViewModel.Step.weight -> {
            Header(stringResource(R.string.setup_weight_title), null) { pip.Show(pipSize) }
            WeightRuler(stringResource(R.string.weight), model.weightText, { model.weightText = it }, model.metricWeight, model.weightKg ?: 70.0, "onboardingWeight")
            UnitPicker(stringResource(R.string.setup_weight_unit), model.metricWeight, stringResource(R.string.unit_kg), stringResource(R.string.unit_lb), "onboardingWeightUnit", model::useMetricWeight)
            if (!model.weightValid) InvalidNote()
        }
        OnboardingViewModel.Step.birthYear -> {
            Header(stringResource(R.string.setup_birth_title), stringResource(R.string.setup_birth_note)) { pip.Show(pipSize) }
            MeasureRuler(stringResource(R.string.setup_birth_year), model.birthYearText, { model.birthYearText = it }, 1900.0..model.thisYear.toDouble(), 1.0, "",
                (model.thisYear - 30).toDouble(), "onboardingBirthYear", majorEvery = 10)
            if (model.tooYoung) InvalidNote(stringResource(R.string.setup_adults_only)) else if (!model.birthYearValid) InvalidNote()
        }
        OnboardingViewModel.Step.sex -> {
            Header(stringResource(R.string.setup_sex_title), stringResource(R.string.setup_sex_note)) { pip.Show(pipSize) }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(Sex.female to R.string.setup_female, Sex.male to R.string.setup_male, Sex.unspecified to R.string.setup_prefer_not).forEach { (sex, name) ->
                    val chosen = model.sexIsChosen(sex)
                    ChoiceCard(chosen, "onboardingSex-${sex.name}", Role.Button, { model.chooseSex(sex) }, minHeight = 56.dp) {
                        Text(stringResource(name), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        if (chosen) Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            Footnote(stringResource(R.string.setup_sex_footnote))
        }
        OnboardingViewModel.Step.goal -> {
            Header(stringResource(R.string.setup_goal_title), null) { pip.Show(pipSize) }
            WeightRuler(stringResource(R.string.setup_goal_weight), model.targetText, { model.targetText = it }, model.metricWeight, model.targetKg ?: model.weightKg ?: 70.0, "onboardingTarget")
            val answers = model.answers
            when {
                answers == null || !model.targetValid -> InvalidNote()
                !answers.targetIsHealthy -> Footnote(stringResource(R.string.setup_unhealthy_target))
                else -> Text(goalCaption(resources, answers, model.metricWeight), Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
            }
        }
        OnboardingViewModel.Step.pace -> {
            Header(stringResource(R.string.setup_pace_title), null) { pip.Show(pipSize) }
            Text(stringResource(R.string.setup_day_to_day), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Activity.entries.forEach { activity ->
                    val name = stringResource(when (activity) {
                        Activity.sitting -> R.string.setup_sitting; Activity.some -> R.string.setup_some; Activity.active -> R.string.setup_active
                    })
                    val chosen = model.shownActivity == activity
                    ChoiceCard(chosen, "onboardingActivity-${activity.name}", Role.RadioButton, { model.chooseActivity(activity) }) {
                        Text(name, Modifier.weight(1f), fontWeight = if (chosen) FontWeight.SemiBold else null)
                        RadioButton(chosen, onClick = null)
                    }
                }
            }
            val answers = model.answers
            if (answers != null && !answers.keepsWeight) {
                Text(stringResource(if (answers.targetKg < answers.weightKg) R.string.setup_lose_speed else R.string.setup_gain_speed),
                    Modifier.padding(top = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pace.entries.forEach { PaceRow(it, answers, model.pace == it, model.metricWeight, model.thisYear) { model.choosePace(it) } }
                }
                if (Pace.entries.any { atFloor(it, answers, model.thisYear) }) Footnote(stringResource(R.string.setup_floor, String.format(resources.locale, "%,.0f", answers.floor)))
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.setup_steady_note), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        OnboardingViewModel.Step.diet -> {
            Header(stringResource(R.string.setup_eat_title), null) { pip.Show(pipSize) }
            Text(stringResource(R.string.setup_right_now), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            DietChip(OnboardingAnswers.PREGNANCY_TAG, model.dietTags, model::toggleDiet)
            if (model.holdsPregnancy) Row(
                Modifier.fillMaxWidth().background(MivuTheme.colors.summarySurface, RoundedCornerShape(16.dp)).padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(painterResource(R.drawable.ic_favorite), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.setup_pregnancy_note))
            }
            Text(stringResource(R.string.setup_diet_health), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { ProfileAbout.dietChoices.forEach { DietChip(it, model.dietTags, model::toggleDiet) } }
            FoodWatchNote(model.dietTags)
            OutlinedTextField(model.notes, model::updateNotes, Modifier.fillMaxWidth(), textStyle = typedTextStyle(), label = { Text(stringResource(R.string.setup_notes_label)) },
                minLines = 2, maxLines = 5, keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }))
        }
        OnboardingViewModel.Step.results -> {
            Header(stringResource(R.string.setup_targets_title), null) { pip.Show(pipSize) }
            Results(model, connection, onAgree, onConnect, onChooseNano, onDownloadNano)
        }
    }
}

@Composable
private fun InvalidNote(text: String = stringResource(R.string.setup_check_value)) {
    Text(text, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
}

@Composable
private fun WeightRuler(title: String, text: String, onChange: (String) -> Unit, metric: Boolean, placeholderKg: Double, tag: String) {
    MeasureRuler(title, text, onChange, if (metric) 30.0..250.0 else 66.0..550.0, 0.1, stringResource(if (metric) R.string.unit_kg else R.string.unit_lb),
        tenth(if (metric) placeholderKg else placeholderKg / KG_PER_LB), tag)
}

/** A segmented unit switch; the screen's model converts what is typed when it changes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnitPicker(label: String, metric: Boolean, metricLabel: String, imperialLabel: String, tag: String, onMetric: (Boolean) -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        SingleChoiceSegmentedButtonRow(Modifier.widthIn(max = if (isLargeText()) Dp.Unspecified else 240.dp).fillMaxWidth().semantics { contentDescription = label }) {
            listOf(true to metricLabel, false to imperialLabel).forEachIndexed { i, (isMetric, name) ->
                SegmentedButton(metric == isMetric, { onMetric(isMetric) }, SegmentedButtonDefaults.itemShape(i, 2),
                    Modifier.heightIn(min = 48.dp).testTag("$tag-${if (isMetric) "metric" else "imperial"}")) { Text(name) }
            }
        }
    }
}

private fun goalCaption(resources: Resources, answers: OnboardingAnswers, metric: Boolean): String {
    if (answers.keepsWeight) return resources.getString(R.string.setup_keep_weight)
    val difference = abs(answers.targetKg - answers.weightKg) / (if (metric) 1.0 else KG_PER_LB)
    val amount = resources.getString(if (metric) R.string.amount_kg else R.string.setup_amount_lb, plain(resources, difference, 1))
    return resources.getString(if (answers.targetKg < answers.weightKg) R.string.setup_to_lose else R.string.setup_to_gain, amount)
}

/** One tappable choice: a card with a border that turns to the accent when chosen. */
@Composable
private fun ChoiceCard(chosen: Boolean, tag: String, role: Role, onClick: () -> Unit, minHeight: Dp = 48.dp, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        Modifier.fillMaxWidth().testTag(tag).selectable(chosen, role = role, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (chosen) MivuTheme.colors.summarySurface else MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (chosen) 2.dp else 1.dp, if (chosen) accent else MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(Modifier.heightIn(min = minHeight).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun DietChip(tag: String, tags: List<String>, onToggle: (String) -> Unit) {
    val chosen = tag in tags
    val title = dietTitle(tag)?.let { stringResource(it) } ?: tag
    FilterChip(chosen, { onToggle(tag) }, label = { Text(title) }, modifier = Modifier.heightIn(min = 48.dp).testTag("dietChip-$tag"),
        leadingIcon = if (chosen) { { Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(18.dp)) } } else null)
}

/** A diet tag's shown name; the stored tag stays English, and one this list does not know shows as saved. */
@StringRes
private fun dietTitle(tag: String): Int? = when (tag) {
    "Celiac" -> R.string.setup_diet_celiac
    "Gluten-free" -> R.string.setup_diet_gluten_free
    "Lactose-free" -> R.string.setup_diet_lactose_free
    "Vegetarian" -> R.string.setup_diet_vegetarian
    "Vegan" -> R.string.setup_diet_vegan
    "Type 1 diabetes" -> R.string.setup_diet_type1
    "Type 2 diabetes" -> R.string.setup_diet_type2
    "Crohn's" -> R.string.setup_diet_crohns
    "IBS" -> R.string.setup_diet_ibs
    "Nut allergy" -> R.string.setup_diet_nut
    OnboardingAnswers.PREGNANCY_TAG -> R.string.setup_diet_pregnant
    else -> null
}

private fun atFloor(pace: Pace, answers: OnboardingAnswers, year: Int) = answers.targetKg < answers.weightKg && answers.estimate(year, pace).kcal == answers.floor

@Composable
private fun PaceRow(pace: Pace, answers: OnboardingAnswers, chosen: Boolean, metric: Boolean, year: Int, onSelect: () -> Unit) {
    val resources = LocalResources.current
    val name = stringResource(when (pace) { Pace.gentle -> R.string.setup_gentle; Pace.steady -> R.string.setup_steady; Pace.faster -> R.string.setup_faster })
    val weekly = answers.weeklyKg(pace)
    val amount = if (metric) stringResource(R.string.kg_a_week, plain(resources, weekly, 2))
        else stringResource(R.string.setup_lb_week, plain(resources, weekly / KG_PER_LB, 1))
    val kcal = String.format(resources.locale, "%,.0f", answers.estimate(year, pace).kcal ?: 0.0)
    val detail = answers.goalDate(pace, year = year)?.let { stringResource(R.string.setup_kcal_day_by, kcal, monthAndYear(resources, it)) }
        ?: stringResource(R.string.setup_kcal_day_amount, kcal)
    ChoiceCard(chosen, "onboardingPace-${pace.name}", Role.RadioButton, onSelect, minHeight = 60.dp) {
        Column(Modifier.weight(1f)) {
            Text("$name · $amount", fontWeight = if (chosen) FontWeight.SemiBold else null)
            Text(detail, style = MaterialTheme.typography.bodyMedium,
                color = if (atFloor(pace, answers, year)) MivuTheme.colors.warning else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        RadioButton(chosen, onClick = null)
    }
}

/** What the estimate is built from, so the number is not a black box. */
private fun basis(resources: Resources, answers: OnboardingAnswers, year: Int): String {
    val activity = resources.getString(when (answers.about.activity ?: Activity.some) {
        Activity.sitting -> R.string.setup_basis_sitting; Activity.some -> R.string.setup_basis_some; Activity.active -> R.string.setup_basis_active
    })
    if (answers.holdsWeight) return resources.getString(R.string.setup_basis_hold, activity)
    val date = answers.goalDate(answers.about.pace, year = year) ?: return resources.getString(R.string.setup_basis, activity)
    return resources.getString(R.string.setup_basis_date, activity, monthAndYear(resources, date))
}

@Composable
private fun Results(
    model: OnboardingViewModel, connection: ConnectionState, onAgree: () -> Unit, onConnect: () -> Unit, onChooseNano: () -> Unit, onDownloadNano: () -> Unit,
) {
    WhiteCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                if (model.asking) Row(Modifier.heightIn(min = 32.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.setup_tuning), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    val tuned = model.explanation != null
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(if (tuned) R.drawable.ic_auto_awesome else R.drawable.ic_numbers), contentDescription = null,
                                Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(stringResource(if (tuned) R.string.setup_tuned else R.string.setup_estimate), style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            Column {
                Text(stringResource(R.string.calories), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(model.kcalText, { model.editKcal(it) }, stringResource(R.string.setup_calories_per_day), "onboardingKcal", width = 150.dp,
                        style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.SemiBold), align = TextAlign.Start,
                        keyboardType = KeyboardType.Number, enabled = !model.asking, onNext = null)
                    Text(stringResource(R.string.kcal_a_day), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("onboardingPortions").toggleable(model.portionsOn, role = Role.Switch) { model.trackPortions(it) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.setup_portions), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    Text(stringResource(R.string.setup_portions_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(model.portionsOn, onCheckedChange = null)
            }
            if (model.portionsOn) {
                FoodGroup.entries.forEach { group ->
                    Macro(stringResource(group.title), group.color, model.portionText(group), "onboardingPortions-${group.name}", !model.asking,
                        stringResource(group.portionsTitle), stringResource(R.string.setup_portions_unit), KeyboardType.Decimal) { model.editPortion(group, it) }
                }
                OutlinedButton({ model.save(sendPlan = true) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("onboardingDietitianPlan"), enabled = model.canContinue) {
                    Text(stringResource(R.string.setup_have_plan), textAlign = TextAlign.Center)
                }
                Text(stringResource(R.string.setup_have_plan_note), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            } else {
            Macro(stringResource(R.string.protein), MivuTheme.colors.protein, model.proteinText, "onboardingProtein", !model.asking) { model.proteinText = it }
            Macro(stringResource(R.string.carbs), MivuTheme.colors.carbs, model.carbsText, "onboardingCarbs", !model.asking) { model.carbsText = it }
            Macro(stringResource(R.string.fat), MivuTheme.colors.fat, model.fatText, "onboardingFat", !model.asking) { model.fatText = it }
            }
        }
    }
    // Right under the numbers it tunes, so the button is whole above the pinned Save.
    if (model.explanation == null && !connection.tunesTargets && connection.account != AccountState.planNotEligible) Tune(connection, onAgree, onConnect, onChooseNano, onDownloadNano)
    val answers = model.answers
    val explanation = model.explanation
    if (explanation != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(painterResource(R.drawable.ic_auto_awesome), contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Text(explanation, style = MaterialTheme.typography.bodyLarge)
    } else if (answers != null) Text(basis(LocalResources.current, answers, model.thisYear), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (model.askFailed) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Footnote(stringResource(R.string.setup_ask_failed))
        OutlinedButton({ model.askChatGPT() }, Modifier.heightIn(min = 48.dp)) {
            Icon(painterResource(R.drawable.ic_refresh), contentDescription = null, Modifier.size(18.dp))
            Text(stringResource(R.string.try_again), Modifier.padding(start = 8.dp))
        }
    }
    if (connection.account == AccountState.planNotEligible) Footnote(stringResource(PlanCopy.SHORT))
    Footnote(stringResource(R.string.setup_disclaimer))
}

/** The optional ChatGPT step, after the estimate: one tap to sign in and tune, or Gemini Nano for logging. */
@Composable
private fun Tune(connection: ConnectionState, onAgree: () -> Unit, onConnect: () -> Unit, onChooseNano: () -> Unit, onDownloadNano: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (connection.isConnecting) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
            Text(stringResource(R.string.setup_waiting))
        } else {
            ChatGPTPlanHint(connection)
            ChatGPTConnectButton(connection, onAgree, onConnect, if (connection.account == AccountState.planPermissionMissing) connection.buttonTitle else R.string.setup_tune,
                ConnectStyle.Outlined)
            if (connection.account != AccountState.planPermissionMissing) Footnote(stringResource(R.string.setup_share_note))
        }
        connection.notice?.takeUnless { it == ConnectionNotice.permission }?.let { Footnote(stringResource(it.text)) }
        val nano = connection.nano
        if (connection.storedProvider == CoachProvider.onDevice) Footnote(stringResource(R.string.setup_nano_chosen))
        else if (nano == NanoStatus.available || nano == NanoStatus.downloadable) {
            // The download carries on in the app, so setup does not wait for it.
            TextButton({ onChooseNano(); if (nano == NanoStatus.downloadable) onDownloadNano() }, Modifier.heightIn(min = 48.dp).testTag("onboardingChooseNano")) {
                Text(stringResource(if (nano == NanoStatus.available) R.string.setup_nano_use else R.string.setup_nano_download))
            }
            Footnote(stringResource(R.string.setup_nano_note))
        }
    }
}

@Composable
private fun Macro(name: String, color: Color, value: String, tag: String, enabled: Boolean, label: String = stringResource(R.string.setup_grams_field, name),
    unit: String = stringResource(R.string.unit_g),
    keyboardType: KeyboardType = KeyboardType.Number, onChange: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        NumberField(value, onChange, label, tag, keyboardType = keyboardType, enabled = enabled, onNext = null,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold))
        Text(unit, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Header(title: String, detail: String?, pip: (@Composable () -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            detail?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        pip?.invoke()
    }
}

@Composable
private fun Promise(icon: Int, title: String, detail: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp).semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Footnote(text: String) {
    Text(text, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun NumberField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    tag: String,
    modifier: Modifier = Modifier,
    width: Dp = 96.dp,
    style: TextStyle = MaterialTheme.typography.titleLarge,
    align: TextAlign = TextAlign.End,
    keyboardType: KeyboardType = KeyboardType.Decimal,
    enabled: Boolean = true,
    /** The field Next moves to; null ends with Done. */
    onNext: (() -> Unit)?,
) {
    val focus = LocalFocusManager.current
    val color = MaterialTheme.colorScheme.onSurface
    BasicTextField(
        value, { text -> onChange(text.filter { it.isDigit() || it == '.' || it == ',' }.take(7)) },
        modifier.widthIn(min = 48.dp, max = width).heightIn(min = 48.dp).testTag(tag).semantics { contentDescription = label },
        enabled = enabled,
        singleLine = true,
        textStyle = style.copy(color = color, textAlign = align, fontFeatureSettings = "tnum"),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = if (onNext != null) ImeAction.Next else ImeAction.Done),
        keyboardActions = KeyboardActions(onNext = { onNext?.invoke() }, onDone = { focus.clearFocus() }),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorationBox = { inner ->
            Box(contentAlignment = if (align == TextAlign.End) Alignment.CenterEnd else Alignment.CenterStart) {
                if (value.isEmpty()) Text(stringResource(R.string.setup_add), style = style.copy(textAlign = align), color = MaterialTheme.colorScheme.onSurfaceVariant)
                inner()
            }
        },
    )
}

/** Setup's one Pip: the rig once it loads (the still image until then), showing the model's latest reaction. */
private class SetupPip(val output: CompanionOutput?, val runtime: CompanionRuntime?, val onTouch: () -> Unit) {
    @Composable
    fun Show(size: Dp) {
        Box(Modifier.size(size * (399.8f / 455.5f), size), contentAlignment = Alignment.Center) {
            if (runtime != null && output != null) PipCompanion(output, CompanionSurface.Today, size, runtime, { onTouch() })
            else Image(painterResource(R.drawable.pip_preview), contentDescription = null, Modifier.size(size))
        }
    }
}

@Composable
private fun rememberSetupPip(model: OnboardingViewModel): SetupPip {
    val context = LocalContext.current
    val assets = produceState<Pair<PipRigScene, PipGestureLibrary>?>(null) {
        value = runCatching { PipAssets.load(context) }.getOrNull() // a missing rig keeps the still image
    }.value
    val scope = rememberCoroutineScope()
    val runtime = assets?.let { (scene, library) ->
        remember(scene) { CompanionRuntime(library, scene, scope, { System.nanoTime() / 1_000_000 }, Random.Default) }
    }
    val playback = rememberMotionPlayback()
    val reaction = model.reaction
    val output = if (playback == Playback.Hidden) null else CompanionOutput(reaction?.pose ?: CompanionPose.Resting, playback, reaction?.id)
    return SetupPip(output, runtime) { model.react(CompanionPose.Tapped) }
}
