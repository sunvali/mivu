package com.yakov103.mivu.diary

import androidx.annotation.VisibleForTesting
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What the screens show of one diary's time zone; [notice] is a switch the person has not been told about yet. */
data class TimeZoneView(val profileID: UUID, val mode: TimeZoneMode, val profileZone: String, val deviceZone: String, val notice: TimeZoneSwitch?) {
    /** Pinned to a zone whose clock differs from the phone's, so Today says which clock the diary is on. */
    val isAway get() = mode is TimeZoneMode.Pinned && TimeZoneSync.clockDiffers(profileZone, deviceZone, Instant.now())
}

/** Keeps each diary's zone on the phone's, as iOS `DiaryViewModel.syncTimeZone` and its actions. One per repository. */
class TimeZoneFollower(private val repository: DiaryRepository) {
    @VisibleForTesting var deviceZone: () -> String = { ZoneId.systemDefault().id }
    private val states = TimeZoneStateStore(repository.preferences)
    private val lock = Mutex()
    private val _view = MutableStateFlow<TimeZoneView?>(null)
    val view: StateFlow<TimeZoneView?> = _view.asStateFlow()

    /** Follows the phone at an activity point; a failed write leaves the state alone so the next sync retries. */
    suspend fun sync(profileID: UUID, now: Instant = Instant.now()) = change(profileID) { db -> follow(db, now) }

    suspend fun markNoticeShown(profileID: UUID) = change(profileID) { db ->
        states.state(profileID)?.let { state -> show(db, state.copy(lastSwitch = state.lastSwitch?.copy(announced = true))) }
    }

    /** "Keep Tel Aviv": back to the zone before the last switch, until the phone returns there. */
    suspend fun keepPrevious(profileID: UUID) = change(profileID) { db ->
        val state = states.state(profileID) ?: return@change
        val last = state.lastSwitch ?: return@change
        write(db, last.from)
        show(db, state.copy(mode = TimeZoneMode.Pinned(last.from, last.from), knownProfileZone = last.from, lastSwitch = last.copy(announced = true)))
    }

    suspend fun follow(profileID: UUID) = change(profileID) { db ->
        val zone = db.head().profile.timeZoneID
        states.save((states.state(profileID) ?: TimeZoneState(TimeZoneMode.Automatic, zone)).copy(mode = TimeZoneMode.Automatic), profileID)
        follow(db, Instant.now())
    }

    /** Stays on [zone], or on the current one, until the person changes it. */
    suspend fun pin(profileID: UUID, zone: String? = null) = change(profileID) { db ->
        val pinned = zone ?: db.head().profile.timeZoneID
        write(db, pinned)
        show(db, (states.state(profileID) ?: TimeZoneState(TimeZoneMode.Automatic, pinned)).copy(mode = TimeZoneMode.Pinned(pinned, null), knownProfileZone = pinned))
    }

    private suspend fun change(profileID: UUID, action: (DiaryDatabase) -> Unit) = withContext(Dispatchers.IO) {
        lock.withLock {
            try { action(repository.database(profileID)) } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        }
    }

    private fun follow(db: DiaryDatabase, now: Instant) {
        val profile = db.head().profile
        val decision = TimeZoneSync.decide(states.state(profile.id), profile.timeZoneID, deviceZone(), now)
        decision.newProfileZone?.let { write(db, it) }
        // A switch made without a screen shows once on the next open while it is still the same day.
        val zone = decision.state.knownProfileZone
        show(db, decision.state, decision.state.lastSwitch?.takeIf {
            !it.announced && wakingDateLabel(Instant.ofEpochMilli(it.at), zone) == wakingDateLabel(now, zone)
        })
    }

    private fun write(db: DiaryDatabase, zone: String) {
        val profile = db.head().profile
        if (profile.timeZoneID != zone) db.updateProfile(profile.copy(timeZoneID = zone), profile)
    }

    private fun show(db: DiaryDatabase, state: TimeZoneState, notice: TimeZoneSwitch? = null) {
        val profile = db.head().profile
        if (states.state(profile.id) != state) states.save(state, profile.id)
        _view.value = TimeZoneView(profile.id, state.mode, profile.timeZoneID, deviceZone(), notice)
    }
}
