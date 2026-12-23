package com.yakov103.mivu.diary

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.math.roundToInt

/** One workout as Health Connect reports it; [id] is its record ID and becomes the diary workout's ID. */
data class HealthWorkout(
    val id: UUID,
    val start: Instant,
    val end: Instant,
    val activeKcal: Double?,
    /** The app that recorded it; null when that app is no longer on this phone. */
    val sourceName: String?,
    val kind: WorkoutKind,
)

/**
 * Applies Health changes to today and the 6 days before; older days stay as they were (iOS `applyHealthWorkouts`).
 * Never creates a day, and never brings back a workout deleted in Mivu (its ID is tombstoned).
 */
fun DiaryDatabase.applyHealthWorkouts(upserts: List<HealthWorkout>, deletedIDs: List<UUID>, now: Instant = Instant.now()) = transaction(null) { tx ->
    val zone = tx.head.profile.timeZoneID
    val today = LocalDate.parse(diaryDateLabel(now, zone))
    val window = (0L..6L).map { today.minusDays(it).toString() }.toSet()
    fun existing(id: UUID) = try { tx.workout(id) } catch (_: DiaryError.NotFound) { null }
    fun WorkoutSession.changeable() = isFromHealth && tx.trackingDay(dayID).localDate in window
    for (id in deletedIDs.distinct()) existing(id)?.takeIf { it.changeable() }?.let { tx.deleteWorkout(id, it.revision) }
    for (health in upserts) {
        val label = diaryDateLabel(health.start, zone)
        if (label !in window || tx.isTombstoned(DiaryDatabase.Tombstone.workout, health.id)) continue
        val day = tx.dayForDate(label) ?: continue
        val saved = existing(health.id)
        if (saved != null && !saved.changeable()) continue
        val value = WorkoutSession(health.id, day.id, health.start.stored, MealTimePrecision.exact, saved?.revision ?: 1, health.kind,
            (Duration.between(health.start, health.end).toMillis() / 60_000.0).roundToInt().coerceIn(1, 1440), emptyList(),
            // Zero means the source has no energy for it, so it must not cancel a known estimate.
            health.activeKcal?.takeIf { it.isFinite() && it > 0 }?.coerceAtMost(100_000.0), WorkoutBurnSource.health,
            health.sourceName?.trim()?.take(100)?.ifEmpty { null } ?: saved?.healthSource ?: "Health Connect")
        if (value != saved) tx.putWorkout(if (saved == null) value else value.copy(revision = saved.revision + 1))
    }
}

/** Turns on exercise credit from [date] onward; earlier goals keep their setting. Without a goal there is no budget to credit. */
fun DiaryDatabase.enableExerciseCredit(date: String) = transaction(null) { tx ->
    val goal = tx.effectiveGoal(date)?.takeIf { !it.exerciseCreditEnabled } ?: return@transaction
    val exact = goal.effectiveLocalDate == date
    tx.setGoal(goal.copy(id = if (exact) goal.id else UUID.randomUUID(), effectiveLocalDate = date, exerciseCreditEnabled = true),
        goal.revision.takeIf { exact })
}
