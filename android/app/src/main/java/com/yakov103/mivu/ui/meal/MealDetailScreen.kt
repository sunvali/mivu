package com.yakov103.mivu.ui.meal

import android.content.res.Resources
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.annotation.StringRes
import com.yakov103.mivu.date
import com.yakov103.mivu.R
import com.yakov103.mivu.analysis.OnDeviceInference
import com.yakov103.mivu.connection.AccountState
import com.yakov103.mivu.diary.DiaryMeal
import com.yakov103.mivu.diary.FoodGroup
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.MealPhoto
import com.yakov103.mivu.diary.MealSubmission
import com.yakov103.mivu.diary.MealTimePrecision
import com.yakov103.mivu.diary.NutritionProvenance
import com.yakov103.mivu.diary.Portions
import com.yakov103.mivu.diary.SubmissionState
import com.yakov103.mivu.diary.TrackingDay
import com.yakov103.mivu.diary.TrackingPlan
import com.yakov103.mivu.diary.hasUnresolvedInput
import com.yakov103.mivu.diary.nutritionTotals
import com.yakov103.mivu.diary.shownChecks
import com.yakov103.mivu.diary.shownUnit
import com.yakov103.mivu.diary.zoneOrNull
import com.yakov103.mivu.locale
import com.yakov103.mivu.ui.coach.AskPip
import com.yakov103.mivu.ui.diary.NutritionSummary
import com.yakov103.mivu.ui.diary.fixed
import com.yakov103.mivu.ui.directedBy
import com.yakov103.mivu.ui.settings.PlanCopy
import com.yakov103.mivu.ui.settings.PlanLearnMore
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.LocalDeviceZone
import com.yakov103.mivu.ui.today.WhiteCard
import com.yakov103.mivu.ui.today.color
import com.yakov103.mivu.ui.today.isLargeText
import com.yakov103.mivu.ui.today.mealTime
import com.yakov103.mivu.ui.today.mealTitle
import com.yakov103.mivu.ui.today.state
import com.yakov103.mivu.ui.today.tabular
import com.yakov103.mivu.ui.today.title
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.launch

private val Gutter = 16.dp
private val HeroHeight = 240.dp
private val CardOverlap = 32.dp

private sealed interface Deletion {
    data class Meal(val revision: Int, val title: String, val date: String) : Deletion
    data class Food(val item: FoodItem, val revision: Int) : Deletion
    data class Photo(val id: UUID) : Deletion
}

private fun FoodItem.displayName(resources: Resources) =
    if (provenance == NutritionProvenance.sample) resources.getString(R.string.food_sample_apple) else name
private fun Double.amount(locale: Locale): String = NumberFormat.getNumberInstance(locale).format(this)
private fun FoodItem.portion(resources: Resources) =
    resources.getString(R.string.amount_unit, quantity.amount(resources.locale), resources.shownUnit(unit, quantity))
private fun FoodItem.kcalText(resources: Resources) = resources.getString(R.string.amount_kcal, nutrition.kcal?.fixed(0, resources.locale) ?: "—")

/** A food's stored reference: the ones Mivu wrote are shown in the app's language, the rest as saved. */
internal fun shownReference(resources: Resources, reference: String): String = when (reference) {
    "Entered manually" -> R.string.food_reference_manual
    "Read from package label" -> R.string.food_reference_label
    "Unverified portion estimate" -> R.string.food_reference_estimate
    "Synthetic medium apple" -> R.string.food_reference_sample
    else -> null
}?.let(resources::getString) ?: reference

/** A submission's stored text: Mivu's own edit notes are shown in the app's language, the person's words as typed. */
private fun shownSubmissionText(resources: Resources, text: String): String = when (text) {
    "Direct item edit" -> R.string.meal_note_edit
    "Direct item delete" -> R.string.meal_note_delete
    "Direct meal scale" -> R.string.meal_note_scale
    "Entered manually" -> R.string.food_reference_manual
    else -> null
}?.let(resources::getString) ?: text

/** iOS `FoodItem.sourceCaption`: the provenance, and the model that estimated it unless the person edited it. */
internal fun FoodItem.sourceCaption(resources: Resources): String = listOfNotNull(
    resources.getString(when (provenance) {
        NutritionProvenance.sample -> R.string.food_source_sample
        NutritionProvenance.user -> R.string.food_source_user
        NutritionProvenance.confirmedLabel -> R.string.from_package_label
        NutritionProvenance.identifiedSource -> R.string.food_source_retrieved
        NutritionProvenance.estimate -> R.string.estimated_nutrition
    }),
    estimatedBy?.takeIf { provenance != NutritionProvenance.user }?.let {
        when (it) {
            OnDeviceInference.MODEL -> "Gemini Nano"
            "apple-intelligence" -> "Apple Intelligence" // restored iOS archives
            else -> "ChatGPT"
        }
    },
).joinToString(" · ")

private val DiaryMeal.pendingReview: MealSubmission?
    get() = submissions.lastOrNull { it.state == SubmissionState.awaitingReview && it.proposal != null }

/**
 * Port of iOS MealDetailView in direction B: an edge-to-edge photo hero, the meal summary, a pending review, attached
 * photos and the foods, with Ask Pip pinned at the bottom. Foods open the editor; the summary adjusts the total and the
 * menu moves the meal. "Add note or photo" quotes the meal in Coach, which takes both; "Record history" lists what was sent.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MealDetailScreen(
    viewModel: MealDetailViewModel,
    onBack: () -> Unit,
    onAskPip: (AskPip) -> Unit,
    onAddFoodManually: () -> Unit,
    onRetryAnalysis: () -> Unit = {},
    /** An accepted review's submission, once it is saved. */
    onReviewed: (UUID) -> Unit = {},
    account: AccountState = AccountState.connected,
) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    val deleted by viewModel.deleted.collectAsStateWithLifecycle()
    LaunchedEffect(deleted) { if (deleted) onBack() }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it, withDismissAction = true) } }
    var deletion by remember { mutableStateOf<Deletion?>(null) }
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }
    // The revision (and for a move, the day) each sheet opened with; null while it is closed.
    /** The food whose marks are open. */
    var checking by rememberSaveable { mutableStateOf<String?>(null) }
    var scaleRevision by rememberSaveable { mutableStateOf<Int?>(null) }
    var moveFrom by rememberSaveable { mutableStateOf<List<String>?>(null) }
    val movedDayID by viewModel.movedDayID.collectAsStateWithLifecycle()
    val editing = viewModel.editing
    val busy = viewModel.busy
    val plan = state?.plan.takeUnless { LocalPortions.current.showGrams }

    val meal = state?.meal?.takeUnless { deleted }
    val hero = meal?.photos?.firstOrNull()
    val resources = LocalResources.current
    val addNote = { meal?.let { onAskPip(AskPip.Meal(it.id, mealTitle(resources, it))) }; Unit }
    val list = rememberLazyListState()
    val density = LocalDensity.current
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // Over the hero the bar is clear with floating buttons; once the hero scrolls away it becomes a plain bar.
    val collapsed by remember(hero) {
        derivedStateOf {
            hero == null || list.firstVisibleItemIndex > 0 ||
                list.firstVisibleItemScrollOffset > with(density) { (HeroHeight - 64.dp).roundToPx() }
        }
    }
    StatusIconsOverPhoto(!collapsed)
    val barColor by animateColorAsState(if (collapsed) MaterialTheme.colorScheme.background else Color.Transparent, label = "bar")

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        // While the editor or a sheet is open its own window shows the snackbar.
        snackbarHost = { if (editing == null && scaleRevision == null && moveFrom == null && checking == null) SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { if (collapsed) Text(stringResource(R.string.meal), Modifier.semantics { heading() }) },
                navigationIcon = { FloatingIcon(R.drawable.ic_arrow_back, stringResource(R.string.back), "mealBack", collapsed, onBack) },
                actions = {
                    if (meal != null) MealActions(meal, collapsed, busy, onAddNote = addNote,
                        onMove = { moveFrom = listOf(meal.revision.toString(), meal.dayID.toString()) }, onRetry = onRetryAnalysis) {
                        deletion = Deletion.Meal(meal.revision, mealTitle(resources, meal, spoken = true), resources.date(state.day?.localDate.orEmpty()))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = barColor, scrolledContainerColor = barColor),
            )
        },
        bottomBar = {
            if (meal != null) BottomActions(meal, state.day?.takeIf { it.id == movedDayID }?.localDate, busy, addNote) {
                viewModel.acceptReview(it.id, meal.revision) { onReviewed(it.id) }
            }
        },
    ) { padding -> Box {
        val bottom = padding.calculateBottomPadding()
        when {
            state == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            state.failed -> Message(stringResource(R.string.meal_load_failed), stringResource(R.string.meal_diary_preserved), Modifier.padding(padding)) {
                FilledTonalButton(viewModel::retry, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.try_again)) }
            }
            meal == null -> if (!deleted) Message(stringResource(R.string.meal_unavailable), stringResource(R.string.meal_unavailable_detail),
                Modifier.padding(padding))
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                state = list,
                contentPadding = PaddingValues(top = if (hero != null) 0.dp else padding.calculateTopPadding(), bottom = bottom + 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "summary") {
                    val summary = @Composable { m: Modifier -> Summary(meal, state.day, plan, viewModel.sampleMode, busy, account, { scaleRevision = meal.revision }, m) }
                    if (hero != null) Box {
                        Hero(hero, HeroHeight + statusBar, viewModel::photoBytes) { viewing = hero.id.toString() }
                        summary(Modifier.padding(start = Gutter, end = Gutter, top = HeroHeight + statusBar - CardOverlap))
                    } else summary(Modifier.padding(horizontal = Gutter, vertical = 4.dp))
                }
                meal.pendingReview?.let { review ->
                    item(key = "review") { ReviewSection(review.proposal!!.items, plan, { viewModel.edit(it, meal.revision, review.id) }, Modifier.padding(horizontal = Gutter)) }
                }
                if (meal.photos.size > 1) {
                    item(key = "photosHeader") { SectionHeader(stringResource(R.string.meal_attached_photos)) }
                    items(meal.photos, key = { it.id }) { photo ->
                        AttachedPhoto(photo, busy, viewModel::photoBytes, { viewing = photo.id.toString() }, { deletion = Deletion.Photo(photo.id) })
                    }
                }
                item(key = "foodsHeader") { SectionHeader(stringResource(R.string.meal_foods)) }
                item(key = "foods") {
                    FoodsCard(meal, plan, busy, onEdit = { viewModel.edit(it, meal.revision, null) }, onAskPip = { onAskPip(askFood(meal, it, state.day)) }, onCheck = { checking = it.id.toString() }, onDelete = {
                        // A meal's only food deletes the meal, as the food editor does.
                        deletion = if (meal.items.size > 1) Deletion.Food(it, meal.revision)
                        else Deletion.Meal(meal.revision, mealTitle(resources, meal, spoken = true), resources.date(state.day?.localDate.orEmpty()))
                    })
                }
                item(key = "add") {
                    FlowRow(Modifier.padding(horizontal = Gutter), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AddButton(stringResource(R.string.meal_add_note), R.drawable.ic_photo_camera, "correctMeal", addNote)
                        if (meal.revision > 0 && !meal.hasUnresolvedInput) AddButton(stringResource(R.string.meal_add_food_manually), R.drawable.ic_add, "addFoodManually", onAddFoodManually)
                    }
                }
                item(key = "history") { RecordHistory(meal, state.day, Modifier.padding(horizontal = Gutter)) }
            }
        }
        // Keeps the light status-bar icons readable on a bright photo while it is under them.
        if (!collapsed) Box(Modifier.fillMaxWidth().height(statusBar + 56.dp)
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.35f), Color.Transparent))))
    } }

    meal?.photos?.firstOrNull { it.id.toString() == viewing }?.let { photo ->
        MealPhotoViewer(photo, busy, viewModel::photoBytes, onDelete = { viewModel.deletePhoto(photo.id) { viewing = null } }, onClose = { viewing = null })
    }
    if (meal != null && editing != null) {
        val saved = editing.submissionID == null && meal.state == SubmissionState.saved
        val several = meal.items.size > 1
        FoodItemEditor(
            editing, state.plan, viewModel.busy, snackbar, canDeleteFood = saved && several, canDeleteMeal = saved && !several,
            onChange = viewModel::updateEdit, onClose = { viewModel.updateEdit(null) }, onSave = viewModel::saveEdit,
            onAskPip = { viewModel.updateEdit(null); onAskPip(askFood(meal, editing.item, state.day)) },
            onDelete = {
                viewModel.updateEdit(null)
                if (several) viewModel.deleteItem(editing.item.id, editing.revision) else viewModel.deleteMeal(editing.revision)
            },
        )
    }
    // The food as the meal has it now, so a correction made elsewhere shows in the open sheet.
    meal?.items?.firstOrNull { it.id.toString() == checking }?.takeIf { it.shownChecks.isNotEmpty() }?.let { item ->
        FoodCheckSheet(item, busy, snackbar, onSet = { check, level -> viewModel.setCheck(item.id, check, level) { checking = null } },
            onTellPip = { checking = null; onAskPip(askFood(meal, item, state.day)) }, onDismiss = { checking = null })
    }
    // Each sheet stays open, with what was typed or picked, until its write succeeds; a stale meal moves it to the reload.
    if (meal != null) scaleRevision?.let { revision ->
        ScaleMealSheet(nutritionTotals(meal.items).kcal ?: 0.0, busy, snackbar, onDismiss = { scaleRevision = null }) {
            viewModel.scaleMeal(it, revision, onStale = { scaleRevision = it }) { scaleRevision = null }
        }
    }
    if (meal != null) moveFrom?.let { (revision, dayID) ->
        val from = UUID.fromString(dayID)
        MoveMealSheet(from, busy, snackbar, { viewModel.destinations(it, from) }, onDismiss = { moveFrom = null }) {
            viewModel.moveMeal(it, revision.toInt(), from, onStale = { r, d -> moveFrom = listOf(r.toString(), d.toString()) }) { moveFrom = null }
        }
    }
    when (val target = deletion) {
        is Deletion.Meal -> ConfirmDelete(stringResource(R.string.meal_delete_named_on, target.title, target.date), stringResource(R.string.delete_meal_message),
            stringResource(R.string.delete_meal), "confirmDeleteMeal", { deletion = null; viewModel.deleteMeal(target.revision) }, { deletion = null })
        is Deletion.Food -> ConfirmDelete(stringResource(R.string.profiles_delete_title, target.item.name), stringResource(R.string.food_delete_message),
            stringResource(R.string.food_delete), "confirmDeleteFood", { deletion = null; viewModel.deleteItem(target.item.id, target.revision) }, { deletion = null })
        is Deletion.Photo -> ConfirmDelete(stringResource(R.string.photo_delete_title), stringResource(R.string.photo_delete_message),
            stringResource(R.string.photo_delete), "confirmDeletePhoto", { deletion = null; viewModel.deletePhoto(target.id) }, { deletion = null })
        null -> Unit
    }
}

/** A top-bar icon: a tonal circle over the photo, a plain icon once the bar is solid. */
@Composable
private fun FloatingIcon(icon: Int, label: String, tag: String, plain: Boolean, onClick: () -> Unit) {
    val container by animateColorAsState(if (plain) Color.Transparent else MaterialTheme.colorScheme.surface.copy(alpha = 0.9f), label = "icon")
    FilledIconButton(onClick, Modifier.padding(horizontal = 4.dp).size(48.dp).testTag(tag),
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = container, contentColor = MaterialTheme.colorScheme.onSurface)) {
        Icon(painterResource(icon), contentDescription = label)
    }
}

@Composable
private fun AddButton(label: String, icon: Int, tag: String, onClick: () -> Unit) =
    FilledTonalButton(onClick, Modifier.heightIn(min = 48.dp).testTag(tag)) {
        Icon(painterResource(icon), contentDescription = null, Modifier.size(18.dp))
        Spacer(Modifier.size(8.dp))
        Text(label)
    }

/** iOS "Meal actions": Add note or photo, Move to another day, Retry analysis (failed or captured) and Delete meal. */
@Composable
private fun MealActions(meal: DiaryMeal, plain: Boolean, busy: Boolean, onAddNote: () -> Unit, onMove: () -> Unit, onRetry: () -> Unit, onDelete: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        FloatingIcon(R.drawable.ic_more_vert, stringResource(R.string.meal_actions), "mealActions", plain) { open = true }
        DropdownMenu(open, onDismissRequest = { open = false }, shape = RoundedCornerShape(16.dp)) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.meal_add_note)) },
                onClick = { open = false; onAddNote() },
                leadingIcon = { Icon(painterResource(R.drawable.ic_photo_camera), contentDescription = null) },
                modifier = Modifier.testTag("addNoteToMeal"),
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.meal_move_to_day)) },
                onClick = { open = false; onMove() },
                enabled = !busy,
                leadingIcon = { Icon(painterResource(R.drawable.ic_event), contentDescription = null) },
                modifier = Modifier.testTag("moveMeal"),
            )
            if (meal.state == SubmissionState.needsRetry || meal.state == SubmissionState.captured) DropdownMenuItem(
                text = { Text(stringResource(R.string.meal_retry_analysis)) },
                onClick = { open = false; onRetry() },
                leadingIcon = { Icon(painterResource(R.drawable.ic_refresh), contentDescription = null) },
                modifier = Modifier.testTag("retryAnalysis"),
            )
            HorizontalDivider()
            val error = MaterialTheme.colorScheme.error
            DropdownMenuItem(
                text = { Text(stringResource(R.string.delete_meal)) },
                onClick = { open = false; onDelete() },
                enabled = !busy,
                leadingIcon = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null) },
                colors = MenuDefaults.itemColors(textColor = error, leadingIconColor = error),
                modifier = Modifier.testTag("deleteMeal"),
            )
        }
    }
}

@Composable
private fun Hero(photo: MealPhoto, height: Dp, load: suspend (UUID) -> ByteArray?, onOpen: () -> Unit) {
    val (image) = rememberPhoto(photo, load)
    val openLabel = stringResource(R.string.photo_open_viewer)
    val spoken = stringResource(R.string.photo_meal_photo)
    val modifier = Modifier.fillMaxWidth().height(height).background(MivuTheme.colors.summarySurface)
        .testTag("viewMealPhoto")
        .clickable(onClickLabel = openLabel, role = Role.Button, onClick = onOpen)
        .semantics { this.contentDescription = spoken }
    if (image != null) Image(image, contentDescription = null, modifier, contentScale = ContentScale.Crop) else Box(modifier)
}

@Composable
private fun Summary(meal: DiaryMeal, day: TrackingDay?, plan: TrackingPlan?, sampleMode: Boolean, busy: Boolean, account: AccountState, onAdjust: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    WhiteCard(modifier) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(mealTitle(resources, meal), Modifier.semantics { heading(); contentDescription = mealTitle(resources, meal, spoken = true) }, style = MaterialTheme.typography.headlineSmall.directedBy(mealTitle(resources, meal)), fontWeight = FontWeight.Bold)
            if (meal.timePrecision == MealTimePrecision.dateOnly) {
                Text(day?.localDate?.let { resources.date(it, R.string.date_weekday_month_day_year) } ?: stringResource(R.string.meal_historical),
                    style = MaterialTheme.typography.bodyMedium, color = secondary)
                Text(stringResource(R.string.time_unspecified), style = MaterialTheme.typography.bodyMedium, color = secondary)
            } else {
                val date = meal.eatenAt.atZone(zoneOrNull(meal.timeZoneID ?: LocalDeviceZone.current) ?: ZoneId.systemDefault()).format(catalogDate(resources, R.string.date_month_day))
                val clock = mealTime(context, meal, LocalDeviceZone.current)
                Text("$date, ${clock.text}", Modifier.semantics { contentDescription = "$date, ${clock.spoken}" }, style = MaterialTheme.typography.bodyMedium, color = secondary)
            }
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null, Modifier.size(20.dp), tint = MivuTheme.colors.success)
                Text(stringResource(R.string.saved_on_this_phone), style = MaterialTheme.typography.bodyMedium, color = MivuTheme.colors.success)
            }
            val state = meal.state
            if (state != SubmissionState.saved) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.padding(horizontal = 6.dp).size(8.dp).background(state.color, CircleShape))
                Text(stringResource(state.title), style = MaterialTheme.typography.bodyMedium, color = state.color)
            }
            if (sampleMode) Text(stringResource(R.string.meal_sample_estimate), style = MaterialTheme.typography.bodySmall, color = secondary)
            Spacer(Modifier.height(10.dp))
            val totals = nutritionTotals(meal.items)
            if (meal.revision > 0) {
                val adjustLabel = stringResource(R.string.meal_adjust_hint)
                val adjust = @Composable {
                    OutlinedButton(onAdjust, Modifier.heightIn(min = 48.dp).testTag("adjustMealTotal")
                        .semantics { onClick(label = adjustLabel) { onAdjust(); true } },
                        enabled = !busy) { Text(stringResource(R.string.meal_adjust_total)) }
                }
                NutritionSummary(totals.kcal, totals.protein, totals.carbs, totals.fat, totals.unknownItemCount > 0, title = null, used = plan?.let { Portions.used(meal.items, it.sizes) },
                    trailing = adjust.takeIf { state == SubmissionState.saved && (totals.kcal ?: 0.0) > 0 })
            } else if (state != SubmissionState.awaitingReview) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.meal_nutrition), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.amount_kcal, "—"), style = MaterialTheme.typography.headlineLarge.tabular(), fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.not_estimated_yet), style = MaterialTheme.typography.bodyMedium, color = secondary)
                    Text(when (state) {
                        SubmissionState.cancelled -> stringResource(R.string.meal_analysis_cancelled)
                        SubmissionState.needsRetry -> stringResource(R.string.meal_analysis_retry)
                        SubmissionState.waitingForConnection -> when (account) {
                            AccountState.planNotEligible -> stringResource(PlanCopy.MEAL)
                            AccountState.planPermissionMissing -> stringResource(R.string.meal_analysis_resume)
                            else -> stringResource(R.string.meal_analysis_connect)
                        }
                        else -> stringResource(R.string.meal_analysis_resume)
                    }, style = MaterialTheme.typography.bodyMedium, color = secondary)
                    if (state == SubmissionState.waitingForConnection) when (account) {
                        AccountState.planNotEligible -> PlanLearnMore()
                        AccountState.disconnected -> Text(stringResource(PlanCopy.REQUIREMENT), style = MaterialTheme.typography.bodyMedium, color = secondary)
                        else -> {}
                    }
                }
            }
        }
    }
}

private fun catalogDate(resources: Resources, @StringRes pattern: Int) = DateTimeFormatter.ofPattern(resources.getString(pattern), resources.locale)

@Composable
private fun SectionHeader(text: String) {
    Text(text, Modifier.padding(start = Gutter, end = Gutter, top = 12.dp).semantics { heading() },
        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
}

/** iOS "Review estimate": the proposal's totals and foods; it counts only once marked reviewed (bottom bar). */
@Composable
private fun ReviewSection(items: List<FoodItem>, plan: TrackingPlan?, onEdit: (FoodItem) -> Unit, modifier: Modifier) {
    val resources = LocalResources.current
    val editLabel = stringResource(R.string.meal_edit_ingredient)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.meal_review_estimate), Modifier.padding(top = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold)
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MivuTheme.colors.summarySurface) {
            Column(Modifier.padding(vertical = 16.dp)) {
                Text(stringResource(R.string.meal_review_note),
                    Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                val totals = nutritionTotals(items)
                Box(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
                    NutritionSummary(totals.kcal, totals.protein, totals.carbs, totals.fat, totals.unknownItemCount > 0, title = stringResource(R.string.meal_estimated_totals),
                        used = plan?.let { Portions.used(items, it.sizes) })
                }
                items.forEach { item ->
                    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .clickable(onClickLabel = editLabel) { onEdit(item) }
                            .testTag("editItem").padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.displayName(resources), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(item.portion(resources), style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(item.sourceCaption(resources), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (item.uncertain) Text(stringResource(R.string.food_uncertain), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    PortionPills(plan?.let { Portions.counts(item.groups, item.nutrition, it.sizes) }, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp))
                    if (item.reference.isNotEmpty()) SourceDetails(item.reference, Modifier.padding(horizontal = 12.dp))
                }
            }
        }
    }
}

/** iOS "Source details": the food's reference behind a disclosure. */
@Composable
private fun SourceDetails(reference: String, modifier: Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(modifier) {
        MoreDetailsToggle(open, stringResource(R.string.meal_source_details), "sourceDetails") { open = !open }
        AnimatedVisibility(open) {
            Text(shownReference(LocalResources.current, reference), Modifier.padding(horizontal = 8.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AttachedPhoto(photo: MealPhoto, busy: Boolean, load: suspend (UUID) -> ByteArray?, onOpen: () -> Unit, onDelete: () -> Unit) {
    val (image) = rememberPhoto(photo, load)
    val openLabel = stringResource(R.string.photo_open_viewer)
    val spoken = stringResource(R.string.photo_meal_photo)
    Column(Modifier.padding(horizontal = Gutter)) {
        val shape = RoundedCornerShape(20.dp)
        val modifier = Modifier.fillMaxWidth().height(200.dp).clip(shape).background(MivuTheme.colors.summarySurface)
            .testTag("viewMealPhoto")
            .clickable(onClickLabel = openLabel, role = Role.Button, onClick = onOpen)
            .semantics { this.contentDescription = spoken }
        if (image != null) Image(image, contentDescription = null, modifier, contentScale = ContentScale.Crop) else Box(modifier)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(photo.role.timing?.let { stringResource(it) }.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onDelete, Modifier.heightIn(min = 48.dp), enabled = !busy, colors = ButtonDefaults.textButtonColors(
                contentColor = MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.photo_delete)) }
        }
    }
}

/**
 * The saved foods in one card; each row has a Delete button (saved meals) and swipes left to delete (more than one food) and
 * right to Ask Pip.
 */
@Composable
private fun FoodsCard(meal: DiaryMeal, plan: TrackingPlan?, busy: Boolean, onEdit: (FoodItem) -> Unit, onAskPip: (FoodItem) -> Unit, onCheck: (FoodItem) -> Unit, onDelete: (FoodItem) -> Unit) {
    WhiteCard(Modifier.padding(horizontal = Gutter)) {
        Column {
            if (meal.items.isEmpty()) Text(stringResource(R.string.meal_no_items), Modifier.padding(20.dp), style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            val saved = meal.state == SubmissionState.saved
            val canSwipe = meal.items.size > 1 && saved && !busy
            meal.items.forEachIndexed { index, item ->
                key(item.id) {
                    if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    FoodRow(item, plan?.let { Portions.counts(item.groups, item.nutrition, it.sizes) }, canSwipe, saved && !busy, { onEdit(item) }, { onAskPip(item) }, { onDelete(item) })
                    FoodCheckButton(item, { onCheck(item) }, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun FoodRow(item: FoodItem, counts: Map<FoodGroup, String>?, canDelete: Boolean, canRemove: Boolean, onEdit: () -> Unit, onAskPip: () -> Unit, onDelete: () -> Unit) {
    val resources = LocalResources.current
    val editLabel = stringResource(R.string.meal_edit_food_hint)
    val deleteLabel = stringResource(R.string.delete)
    val askLabel = stringResource(R.string.ask_pip)
    val swipe = rememberSwipeToDismissBoxState()
    val scope = rememberCoroutineScope()
    SwipeToDismissBox(
        swipe,
        backgroundContent = {
            val toDelete = swipe.dismissDirection == SwipeToDismissBoxValue.EndToStart
            Row(
                Modifier.fillMaxSize().background(if (toDelete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (toDelete) Arrangement.End else Arrangement.Start,
            ) {
                val tint = if (toDelete) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
                Icon(painterResource(if (toDelete) R.drawable.ic_delete else R.drawable.ic_auto_awesome), contentDescription = null, tint = tint)
                Spacer(Modifier.size(8.dp))
                Text(if (toDelete) deleteLabel else askLabel, color = tint, style = MaterialTheme.typography.labelLarge)
            }
        },
        enableDismissFromStartToEnd = true,
        enableDismissFromEndToStart = canDelete,
        onDismiss = { value ->
            scope.launch { swipe.reset() }
            if (value == SwipeToDismissBoxValue.EndToStart) onDelete() else if (value == SwipeToDismissBoxValue.StartToEnd) onAskPip()
        },
    ) {
        val secondary = MaterialTheme.colorScheme.onSurfaceVariant
        val text = @Composable { m: Modifier ->
            Column(m, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.displayName(resources), style = MaterialTheme.typography.bodyLarge.directedBy(item.displayName(resources)), fontWeight = FontWeight.SemiBold)
                val details = listOfNotNull(
                    item.portion(resources),
                    resources.getString(R.string.estimated_nutrition).takeIf { item.provenance == NutritionProvenance.estimate },
                    resources.getString(R.string.food_uncertain).takeIf { item.uncertain },
                )
                Text(details.joinToString(" · "), style = MaterialTheme.typography.bodyMedium.tabular(), color = secondary)
                PortionPills(counts, Modifier.padding(top = 4.dp))
            }
        }
        val actions = @Composable {
            Text(item.kcalText(resources), style = MaterialTheme.typography.titleMedium.tabular(), fontWeight = FontWeight.Medium)
            FilledTonalIconButton(onAskPip, Modifier.size(48.dp).testTag("askPipFood"),
                colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MivuTheme.colors.summarySurface,
                    contentColor = MaterialTheme.colorScheme.primary)) {
                Icon(painterResource(R.drawable.ic_auto_awesome), contentDescription = stringResource(R.string.meal_ask_pip_about, item.name))
            }
            if (canRemove) IconButton(onDelete, Modifier.size(48.dp).testTag("deleteFoodRow")) {
                Icon(painterResource(R.drawable.ic_delete), contentDescription = stringResource(R.string.profiles_delete_named, item.name), tint = MaterialTheme.colorScheme.error)
            }
        }
        val row =
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).heightIn(min = 64.dp)
                .clickable(onClickLabel = editLabel, onClick = onEdit)
                .semantics {
                    // TalkBack reaches the swipe actions without swiping.
                    customActions = listOfNotNull(
                        CustomAccessibilityAction(deleteLabel) { onDelete(); true }.takeIf { canDelete },
                        CustomAccessibilityAction(askLabel) { onAskPip(); true },
                    )
                }
                .testTag("editItem")
                .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)
        // At large text the calories and buttons would leave the food's name a few letters a line.
        if (isLargeText()) Column(row, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            text(Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp, Alignment.End), Alignment.CenterVertically) { actions() }
        } else Row(row, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            text(Modifier.weight(1f))
            actions()
        }
    }
}

/** iOS "Record history": when the meal was captured, its revision and every submission with what was estimated from it. */
@Composable
private fun RecordHistory(meal: DiaryMeal, day: TrackingDay?, modifier: Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    WhiteCard(modifier) {
        Column {
            MoreDetailsToggle(open, stringResource(R.string.meal_record_history), "recordHistory", inset = 20.dp) { open = !open }
            AnimatedVisibility(open) {
                Column(Modifier.testTag("recordHistoryDetails").fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val resources = LocalResources.current
                    val zone = (meal.timeZoneID ?: day?.timeZoneID)?.let(::zoneOrNull) ?: ZoneId.systemDefault()
                    val time = DateFormat.getBestDateTimePattern(resources.locale, if (DateFormat.is24HourFormat(LocalContext.current)) "HHmm" else "hmm")
                    val captured = meal.capturedAt.atZone(zone)
                    Fact(stringResource(R.string.meal_history_captured), captured.format(catalogDate(resources, R.string.date_month_day_year)) + ", " +
                        captured.format(DateTimeFormatter.ofPattern(time, resources.locale)))
                    Fact(stringResource(R.string.meal_history_revision), meal.revision.toDouble().amount(resources.locale))
                    Text(stringResource(R.string.meal_history_note), style = MaterialTheme.typography.bodyMedium, color = secondary)
                    if (meal.submissions.isEmpty()) Text(stringResource(R.string.meal_history_none), color = secondary)
                    meal.submissions.forEachIndexed { index, submission -> key(submission.id) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        Text(stringResource(R.string.meal_history_submission, index + 1), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        if (submission.text.isNotEmpty()) Text(shownSubmissionText(resources, submission.text))
                        Fact(stringResource(R.string.meal_history_base), submission.baseRevision.toDouble().amount(resources.locale))
                        Text(stringResource(submission.state.title), style = MaterialTheme.typography.bodyMedium, color = submission.state.color)
                        submission.proposal?.let { StoredProposal(it.items) }
                    } }
                }
            }
        }
    }
}

@Composable
private fun Fact(label: String, value: String) = FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, Modifier.padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium)
    Text(value, style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun StoredProposal(items: List<FoodItem>) {
    var open by rememberSaveable { mutableStateOf(false) }
    MoreDetailsToggle(open, stringResource(R.string.meal_history_proposal), "storedProposal", inset = 0.dp) { open = !open }
    AnimatedVisibility(open) {
        val resources = LocalResources.current
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEach { item ->
                Column {
                    Text(item.displayName(resources), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(item.portion(resources), style = MaterialTheme.typography.bodyMedium.tabular())
                    Text(item.sourceCaption(resources), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** iOS bottom inset: "Mark reviewed" leads while a review is pending, and Ask Pip shrinks to an icon beside it. */
@Composable
private fun BottomActions(meal: DiaryMeal, movedTo: String?, busy: Boolean, onAskPip: () -> Unit, onAccept: (MealSubmission) -> Unit) {
    val review = meal.pendingReview
    Surface(color = MaterialTheme.colorScheme.background) { Column(Modifier.navigationBarsPadding().padding(horizontal = Gutter, vertical = 12.dp)) {
        // The Diary tab shows the destination day; this only confirms the move.
        if (movedTo != null) Row(
            Modifier.heightIn(min = 48.dp).testTag("movedMealDayReceipt").semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null, Modifier.size(20.dp), tint = MivuTheme.colors.success)
            val resources = LocalResources.current
            val date = LocalDate.parse(movedTo).format(DateTimeFormatter.ofPattern(resources.getString(R.string.meal_date_moved), resources.locale))
            Text(stringResource(R.string.moved_to, date),
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MivuTheme.colors.success)
        }
        Row(Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (review != null) {
                Button({ onAccept(review) }, Modifier.weight(1f).heightIn(min = 56.dp).testTag("acceptReview"), enabled = !busy) {
                    Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null)
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.meal_mark_reviewed), style = MaterialTheme.typography.titleMedium)
                }
                FilledTonalIconButton(onAskPip, Modifier.size(56.dp).testTag("mealAskPip")) {
                    Icon(painterResource(R.drawable.ic_auto_awesome), contentDescription = stringResource(R.string.meal_ask_pip_meal))
                }
            } else {
                Button(onAskPip, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("mealAskPip")) {
                    Icon(painterResource(R.drawable.ic_auto_awesome), contentDescription = null)
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.meal_ask_pip_meal), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    } }
}

@Composable
private fun Message(title: String, body: String, modifier: Modifier, action: (@Composable () -> Unit)? = null) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(R.drawable.ic_today), contentDescription = null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        action?.invoke()
    }
}

/** iOS askPip(about:in:): the food is quoted with an unsent message naming it and its day ("Sat 24 Oct"). */
private fun askFood(meal: DiaryMeal, item: FoodItem, day: TrackingDay?) =
    AskPip.Food(meal.id, item.id, item.name, day?.takeIf { it.id == meal.dayID }?.localDate)
