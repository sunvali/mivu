package com.yakov103.mivu.diary

import java.time.Duration
import java.util.UUID

/** Port of iOS `ExerciseCredit`: known workout calories earn back food budget, and each overlap counts once with Health first. */
data class ExerciseCredit(
    val creditedKcal: Double = 0.0,
    /** The part of [creditedKcal] that came from imported Health workouts. */
    val healthKcal: Double = 0.0,
    /** Counted workouts whose calories are unknown. */
    val uncountedCount: Int = 0,
    /** Diary workouts left out because an imported Health workout covers them, mapped to that Health workout. */
    val coveredBy: Map<UUID, WorkoutSession> = emptyMap(),
) {
    companion object {
        /** [workouts] is one day's workouts in saved order; among Health workouts the earliest saved wins. */
        fun daily(workouts: List<WorkoutSession>): ExerciseCredit {
            val counted = mutableListOf<WorkoutSession>()
            val coveredBy = mutableMapOf<UUID, WorkoutSession>()
            val (health, diary) = workouts.partition { it.isFromHealth }
            for (workout in health + diary) {
                val cover = counted.firstOrNull { it.covers(workout) }
                if (cover == null) counted += workout else if (!workout.isFromHealth) coveredBy[workout.id] = cover
            }
            return ExerciseCredit(counted.sumOf { it.estimatedBurnKcal ?: 0.0 },
                counted.filter { it.isFromHealth }.sumOf { it.estimatedBurnKcal ?: 0.0 },
                counted.count { it.estimatedBurnKcal == null }, coveredBy)
        }
    }
}

/**
 * Only an imported Health workout covers another; two diary workouts always both count. A diary workout saved without a time
 * ("ran this morning") is covered by a Health workout of the same kind. A Health workout without calories never cancels one
 * whose calories are known.
 */
internal fun WorkoutSession.covers(other: WorkoutSession): Boolean {
    if (!isFromHealth || (estimatedBurnKcal == null && other.estimatedBurnKcal != null)) return false
    if (timePrecision != MealTimePrecision.exact || other.timePrecision != MealTimePrecision.exact) return kind == other.kind
    return performedAt < other.endedAt && other.performedAt < endedAt
}

private val WorkoutSession.endedAt get() = performedAt + Duration.ofMinutes(durationMinutes.toLong())
