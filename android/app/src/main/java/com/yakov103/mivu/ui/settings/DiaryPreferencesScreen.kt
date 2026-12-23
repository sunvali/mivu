package com.yakov103.mivu.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.DiaryProfile
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.ProfileAbout
import com.yakov103.mivu.diary.atMost
import com.yakov103.mivu.diary.updateProfile
import com.yakov103.mivu.ui.CaptureDialog
import com.yakov103.mivu.ui.meal.FoodWatchNote
import com.yakov103.mivu.ui.onboarding.DietChip
import com.yakov103.mivu.ui.progress.EditorSection
import com.yakov103.mivu.ui.progress.LoadError
import com.yakov103.mivu.ui.typedTextStyle
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One edited setting: [saved] is what the diary held when [draft] was last in step with it. */
data class DraftField<T>(val saved: T, val draft: T = saved, val conflict: Boolean = false) {
    /** Follows a change made elsewhere, such as by Coach, unless the person already typed something different. */
    fun synchronized(latest: T) = when {
        latest == saved -> this
        draft == saved || draft == latest -> DraftField(latest)
        else -> copy(saved = latest, conflict = true)
    }
}

/** iOS `DiaryPreferencesDraft`. */
data class DiaryPreferencesDraft(val preferences: DraftField<String>, val dietTags: DraftField<List<String>>) {
    constructor(profile: DiaryProfile) : this(DraftField(profile.preferences), DraftField(profile.dietTags))

    val hasConflict get() = preferences.conflict || dietTags.conflict
    val isDirty get() = preferences.draft != preferences.saved || dietTags.draft != dietTags.saved
    val valid get() = preferences.draft.atMost(10_000)

    fun synchronized(profile: DiaryProfile) = DiaryPreferencesDraft(preferences.synchronized(profile.preferences), dietTags.synchronized(profile.dietTags))
    fun applying(profile: DiaryProfile) = profile.copy(preferences = preferences.draft).withDietTags(dietTags.draft)
}

class DiaryPreferencesViewModel(private val repository: DiaryRepository, private val profileID: UUID) : ViewModel() {
    /** Null until the first read. */
    var draft by mutableStateOf<DiaryPreferencesDraft?>(null); private set
    var failed by mutableStateOf(false); private set
    var saving by mutableStateOf(false); private set
    var saved by mutableStateOf(false); private set

    init {
        load()
        viewModelScope.launch { repository.changes.collect { load() } }
    }

    fun load() { viewModelScope.launch { read()?.let { profile -> draft = draft?.synchronized(profile) ?: DiaryPreferencesDraft(profile) } } }

    fun edit(change: (DiaryPreferencesDraft) -> DiaryPreferencesDraft) { draft = draft?.let(change) }

    fun useSaved() { viewModelScope.launch { read()?.let { draft = DiaryPreferencesDraft(it) } } }

    /** Saves onto the latest profile; a setting changed elsewhere meanwhile keeps the draft and says so. */
    fun save() {
        if (saving) return
        saving = true
        viewModelScope.launch {
            try {
                val latest = read() ?: return@launch
                val current = draft?.synchronized(latest) ?: return@launch
                draft = current
                if (current.hasConflict) return@launch
                withContext(Dispatchers.IO) { repository.database(profileID).updateProfile(current.applying(latest), latest) }
                saved = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally {
                saving = false
            }
        }
    }

    private suspend fun read(): DiaryProfile? = try {
        withContext(Dispatchers.IO) { repository.database(profileID).head().profile }.also { failed = false }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        failed = true
        null
    }
}

/** iOS Settings' "Diary preferences": the [timeZone] rows, which apply at once, the diet chips, which switch the gluten check on, and the dietary notes Pip reads. */
@Composable
fun DiaryPreferencesScreen(model: DiaryPreferencesViewModel, onClose: () -> Unit, timeZone: @Composable () -> Unit = {}) {
    LaunchedEffect(model.saved) { if (model.saved) onClose() }
    val draft = model.draft
    CaptureDialog(
        title = stringResource(R.string.preferences_title), closeTag = "cancelPreferences", saveTag = "savePreferences",
        canSave = draft?.run { isDirty && valid && !hasConflict } == true, saving = model.saving, dirty = draft?.isDirty == true,
        discardMessage = stringResource(R.string.preferences_discard), onClose = onClose, onSave = model::save, textSave = true,
    ) {
        if (model.failed) LoadError(stringResource(R.string.preferences_load_failed), stringResource(R.string.preferences_retry), model::load)
        timeZone()
        if (draft == null) return@CaptureDialog
        if (draft.hasConflict) {
            Text(stringResource(R.string.preferences_conflict), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
            TextButton(model::useSaved, Modifier.heightIn(min = 48.dp).testTag("useSavedPreferences")) { Text(stringResource(R.string.preferences_use_saved)) }
        }
        EditorSection(stringResource(R.string.preferences_how_you_eat))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // A chip chosen elsewhere that this list does not offer, such as pregnancy, stays saved.
            ProfileAbout.dietChoices.forEach { tag ->
                DietChip(tag, draft.dietTags.draft) { _ ->
                    model.edit { it.copy(dietTags = it.dietTags.copy(draft = it.dietTags.draft.let { on -> if (tag in on) on - tag else on + tag })) }
                }
            }
        }
        FoodWatchNote(draft.dietTags.draft)
        OutlinedTextField(draft.preferences.draft, { text -> model.edit { it.copy(preferences = it.preferences.copy(draft = text)) } },
            Modifier.fillMaxWidth().testTag("dietaryPreferences"), textStyle = typedTextStyle(), label = { Text(stringResource(R.string.preferences_dietary)) }, minLines = 3, maxLines = 6,
            isError = !draft.valid)
        Footnote(stringResource(R.string.preferences_photo_note))
    }
}
