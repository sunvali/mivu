package com.yakov103.mivu.health

import androidx.core.content.edit
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.applyHealthWorkouts
import com.yakov103.mivu.diary.diaryDateLabel
import com.yakov103.mivu.diary.enableExerciseCredit
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * iOS `HealthWorkoutSync`: brings Health Connect workouts into a diary that turned them on. Imported workouts stay when it is
 * turned off. The switch and the change token are this phone's, so they live in the preferences and never in the diary.
 *
 * Health Connect has no background delivery without one more permission, so Mivu reads each time it comes on screen.
 */
class HealthWorkoutSync(private val repository: DiaryRepository, val reader: HealthWorkoutReading, private val now: () -> Instant = Instant::now) {
    private val preferences = repository.preferences
    private val lock = Mutex()
    private val _connected = MutableStateFlow(preferences.getStringSet(CONNECTED, null).orEmpty().toSet())
    /** The IDs of the diaries that read Health Connect. */
    val connected: StateFlow<Set<String>> = _connected

    init {
        // A deleted diary never comes back connected, even when the app stopped before [disconnect].
        _connected.value.map(UUID::fromString).filterNot(repository::hasDiary).forEach(::disconnect)
    }

    /** Call once access is granted. [addToBudget] turns on exercise credit from today. False when the diary could not be written. */
    suspend fun connect(profileID: UUID, addToBudget: Boolean): Boolean {
        try {
            if (addToBudget) withContext(Dispatchers.IO) {
                repository.database(profileID).run { enableExerciseCredit(diaryDateLabel(now(), head().profile.timeZoneID)) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        }
        setConnected(profileID, true)
        sync(profileID)
        return true
    }

    /** Keeps the token: on reconnect, Health Connect reports what was deleted while Mivu was not reading. */
    fun disconnect(profileID: UUID) = setConnected(profileID, false)

    /** Safe to call often. A failed read, such as when Mivu left the screen, keeps the token and is repeated next time. */
    suspend fun sync(profileID: UUID) = lock.withLock {
        withContext(Dispatchers.IO) {
            if (!isConnected(profileID)) return@withContext
            try {
                if (reader.availability() != HealthAvailability.Ready) return@withContext
                // Access taken back in Android's settings turns the switch off; what was imported stays.
                if (!reader.granted()) return@withContext disconnect(profileID)
                // The diary keeps only the last 7 local days; a day of margin covers time zones.
                val changes = reader.changes(now() - Duration.ofDays(8), preferences.getString(TOKEN + profileID, null))
                if (!isConnected(profileID)) return@withContext
                repository.database(profileID).applyHealthWorkouts(changes.workouts, changes.deletedIDs, now())
                preferences.edit { putString(TOKEN + profileID, changes.token) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Never logged: the message could name health data.
            }
        }
    }

    private fun isConnected(profileID: UUID) = profileID.toString() in _connected.value

    @Synchronized private fun setConnected(profileID: UUID, on: Boolean) {
        _connected.value = _connected.value.let { if (on) it + profileID.toString() else it - profileID.toString() }
        preferences.edit { putStringSet(CONNECTED, _connected.value) }
    }

    private companion object {
        const val CONNECTED = "health.connected"
        const val TOKEN = "health.token."
    }
}
