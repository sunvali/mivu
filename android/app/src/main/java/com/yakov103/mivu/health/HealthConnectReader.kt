package com.yakov103.mivu.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.changes.DeletionChange
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.request.ChangesTokenRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.yakov103.mivu.diary.HealthWorkout
import com.yakov103.mivu.diary.WorkoutKind
import java.time.Duration
import java.time.Instant
import java.util.UUID

enum class HealthAvailability { Ready, NeedsInstall, Unavailable }

/** [workouts] is the whole window; [deletedIDs] is what left Health Connect since the last [token]. */
class HealthChanges(val workouts: List<HealthWorkout>, val deletedIDs: List<UUID>, val token: String)

/** Reads workouts from Health Connect. A seam so tests use synthetic workouts only. */
interface HealthWorkoutReading {
    fun availability(): HealthAvailability
    suspend fun granted(): Boolean
    /** Every workout that started since [since], plus workouts deleted after [token] (null: none yet). */
    suspend fun changes(since: Instant, token: String?): HealthChanges
}

class HealthConnectReader(private val context: Context) : HealthWorkoutReading {
    private val client by lazy { HealthConnectClient.getOrCreate(context) }

    override fun availability() = when (HealthConnectClient.getSdkStatus(context)) {
        HealthConnectClient.SDK_AVAILABLE -> HealthAvailability.Ready
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthAvailability.NeedsInstall
        else -> HealthAvailability.Unavailable
    }

    override suspend fun granted() = client.permissionController.getGrantedPermissions().containsAll(PERMISSIONS)

    override suspend fun changes(since: Instant, token: String?): HealthChanges {
        // The log first, so a deletion during the window read is still reported next time.
        val (deleted, next) = deletions(token)
        // The full window every time: a session keeps its version when only its calories arrive or change later.
        val sessions = client.readRecords(ReadRecordsRequest(ExerciseSessionRecord::class, TimeRangeFilter.after(since))).records
        return HealthChanges(sessions.map { workout(it) }, deleted, next)
    }

    private suspend fun deletions(token: String?): Pair<List<UUID>, String> {
        val deleted = mutableListOf<UUID>()
        var next = token
        while (next != null) {
            // A token Health Connect no longer knows, such as after its data was cleared, starts over like an expired one.
            val page = try { client.getChanges(next) } catch (_: IllegalArgumentException) { break }
            if (page.changesTokenExpired) break // over 30 days old, and everything imported before it is out of the window
            deleted += page.changes.filterIsInstance<DeletionChange>().map { UUID.fromString(it.recordId) }
            next = page.nextChangesToken
            if (!page.hasMore) return deleted to next
        }
        return deleted to client.getChangesToken(ChangesTokenRequest(setOf(ExerciseSessionRecord::class)))
    }

    private suspend fun workout(session: ExerciseSessionRecord): HealthWorkout {
        val source = session.metadata.dataOrigin
        // Sessions carry no calories: take the active ones the same app wrote for the same time, so two apps never add up. Not
        // `aggregate`, which leaves out apps that are missing from Health Connect's priority list. From an hour before: Health
        // Connect finds records by their start, and an hourly total starts before the workout. An all-day one says too little about it.
        val burns = client.readRecords(ReadRecordsRequest(ActiveCaloriesBurnedRecord::class,
            TimeRangeFilter.between(session.startTime - Duration.ofHours(1), session.endTime), setOf(source), pageSize = 5_000)).records.map { Burn(it.startTime, it.endTime, it.energy.inKilocalories, it.metadata.lastModifiedTime) }
        val name = runCatching { context.packageManager.run { getApplicationLabel(getApplicationInfo(source.packageName, 0)).toString() } }.getOrNull()
        return HealthWorkout(UUID.fromString(session.metadata.id), session.startTime, session.endTime, activeKcal(burns, session.startTime, session.endTime), name,
            healthWorkoutKind(session.exerciseType))
    }

    companion object {
        val PERMISSIONS = setOf(HealthPermission.getReadPermission(ExerciseSessionRecord::class),
            HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class))
    }
}

internal class Burn(val start: Instant, val end: Instant, val kcal: Double, val modified: Instant)

/**
 * The calories burned from [start] to [end]; null when no record says. A record that reaches outside counts by its share of time,
 * and where one app's records overlap, such as an all-day total and the workout's own, the shortest counts, then the latest written.
 */
internal fun activeKcal(burns: List<Burn>, start: Instant, end: Instant): Double? {
    val inside = burns.filter { it.start < it.end && it.start < end && it.end > start }
        .sortedWith(compareBy<Burn> { Duration.between(it.start, it.end) }.thenByDescending { it.modified })
    if (inside.isEmpty()) return null
    val edges = (inside.flatMap { listOf(it.start, it.end) }.filter { it > start && it < end } + start + end).distinct().sorted()
    return edges.zipWithNext { from, to ->
        val burn = inside.firstOrNull { it.start <= from && it.end >= to } ?: return@zipWithNext 0.0
        burn.kcal * Duration.between(from, to).toMillis() / Duration.between(burn.start, burn.end).toMillis()
    }.sum()
}

/** Maps Health Connect exercise types onto Mivu's three workout kinds, as iOS does for Apple Health's. */
internal fun healthWorkoutKind(type: Int): WorkoutKind = when (type) {
    ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING,
    ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS -> WorkoutKind.strength
    ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL,
    ExerciseSessionRecord.EXERCISE_TYPE_WALKING, ExerciseSessionRecord.EXERCISE_TYPE_HIKING,
    ExerciseSessionRecord.EXERCISE_TYPE_BIKING, ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY,
    ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL, ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER,
    ExerciseSessionRecord.EXERCISE_TYPE_ROWING, ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE,
    ExerciseSessionRecord.EXERCISE_TYPE_PADDLING, ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL,
    ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING, ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE,
    ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING, ExerciseSessionRecord.EXERCISE_TYPE_SKIING,
    ExerciseSessionRecord.EXERCISE_TYPE_WHEELCHAIR -> WorkoutKind.cardio
    else -> WorkoutKind.other
}
