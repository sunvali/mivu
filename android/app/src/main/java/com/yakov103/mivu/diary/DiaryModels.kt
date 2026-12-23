@file:UseSerializers(SwiftDate::class, SwiftUUID::class, SwiftData::class)
@file:Suppress("EnumEntryName") // entry names are the iOS raw values

package com.yakov103.mivu.diary

import android.content.res.Resources
import com.yakov103.mivu.R
import java.time.Instant
import java.util.UUID
import kotlin.reflect.KClass
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.SerializationException
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

// Ports of ios/Mivu/Diary/DiaryModels.swift and ManualNutrition.swift. As with Swift's synthesized Codable,
// non-optional fields have no default (required on decode); only WeightEntry and DiarySnapshot default missing keys.

@Serializable
data class DiaryProfile(
    val id: UUID,
    val name: String,
    val language: String,
    val timeZoneID: String,
    val preferences: String,
    val about: ProfileAbout? = null,
    /** Diet chips of a profile without setup answers, which cannot exist without a height and birth year. */
    val looseDietTags: List<String>? = null,
) {
    /** The diet chips, wherever they are stored. */
    val dietTags: List<String> get() = about?.dietTags ?: looseDietTags ?: emptyList()

    fun withDietTags(tags: List<String>) = if (about != null) copy(about = about.copy(dietTags = tags), looseDietTags = null)
        else copy(looseDietTags = tags.ifEmpty { null })
}

@Serializable
data class ProfileAbout(
    val heightCm: Double,
    val birthYear: Int,
    val sex: Sex,
    val pace: Pace,
    val dietTags: List<String>,
    val healthNotes: String,
    /** Optional so profiles saved before it existed still decode; null reads as [Activity.some]. */
    val activity: Activity? = null,
) {
    enum class Sex { female, male, unspecified }
    enum class Pace { gentle, steady, faster }
    enum class Activity(val factor: Double) { sitting(1.2), some(1.375), active(1.55) }

    companion object {
        /** The diet chips offered in setup and Settings. Stored and sent to the model in English. */
        val dietChoices = listOf("Celiac", "Gluten-free", "Lactose-free", "Vegetarian", "Vegan", "Type 1 diabetes", "Type 2 diabetes", "Crohn's", "IBS", "Nut allergy") // not shown: stored values
    }
}

enum class DayCompleteness { unknown, complete, partial, untracked }
enum class PhotoRole { unspecified, before, after }
enum class NutritionProvenance { sample, user, confirmedLabel, identifiedSource, estimate }
enum class SubmissionState { captured, waitingForConnection, analyzing, awaitingReview, saved, needsRetry, cancelled }
enum class MealTimePrecision { exact, dateOnly }
enum class WorkoutKind { strength, cardio, other }
/** `health` marks a workout imported from Apple Health (iOS) or Health Connect; its [WorkoutSession.healthSource] names the source app. */
enum class WorkoutBurnSource { userEstimate, modelEstimate, health }
enum class ManualNutritionOperation { create, append }

@Serializable
data class NutritionValues(
    val kcal: Double? = null,
    val carbs: Double? = null,
    val protein: Double? = null,
    val fat: Double? = null,
)

@Serializable
data class FoodItem(
    val id: UUID,
    val name: String,
    val quantity: Double,
    val unit: String,
    val nutrition: NutritionValues,
    val provenance: NutritionProvenance,
    val reference: String,
    val uncertain: Boolean,
    val nutrientSources: Map<String, NutritionProvenance>,
    val nutritionBasis: NutritionValues? = null,
    val estimatedBy: String? = null,
    /** Pip's checks for what the person watches, such as gluten; null when the food was never checked. */
    val checks: List<FoodCheck>? = null,
    /** The portion groups the food counts in: null when never grouped, empty when free. */
    val groups: List<String>? = null,
)

@Serializable
data class MealPhoto(
    val id: UUID,
    val data: ByteArray,
    val createdAt: Instant,
    val role: PhotoRole,
) {
    // ByteArray equality is by reference; compare photo bytes by content like Swift Data.
    override fun equals(other: Any?) = other is MealPhoto && id == other.id && data.contentEquals(other.data) &&
        createdAt == other.createdAt && role == other.role
    override fun hashCode() = listOf(id, data.contentHashCode(), createdAt, role).hashCode()
}

@Serializable
data class TrackingDay(
    val id: UUID,
    val localDate: String,
    val timeZoneID: String,
    val startAt: Instant,
    val completeness: DayCompleteness,
    val closedAt: Instant? = null,
)

@Serializable
data class MealSubmission(
    val id: UUID,
    val baseRevision: Int,
    val text: String,
    val photoIDs: List<UUID>,
    val reviewFirst: Boolean,
    val state: SubmissionState,
    val proposal: AnalysisOutput? = null,
    val manualAcceptance: ManualNutritionAcceptance? = null,
)

@Serializable
data class AnalysisOutput(
    val schemaVersion: Int,
    val profileID: UUID,
    val mealID: UUID,
    val submissionID: UUID,
    val baseRevision: Int,
    val items: List<FoodItem>,
)

@Serializable
data class ManualNutritionAcceptance(
    val schemaVersion: Int,
    val operation: ManualNutritionOperation,
    val payloadFingerprint: String,
    val target: ManualNutritionTarget,
    val capturedAt: Instant,
    val eatenAt: Instant,
    val timePrecision: MealTimePrecision,
    val expectedMealRevision: Int? = null,
    val enteredItemIDs: List<UUID>,
)

@Serializable(with = ManualNutritionTarget.Serializer::class)
sealed interface ManualNutritionTarget {
    @Serializable @SerialName("recorded")
    data class Recorded(val dayID: UUID, val localDate: String, val timeZoneID: String) : ManualNutritionTarget

    @Serializable @SerialName("active")
    data class Active(val dayID: UUID, val localDate: String, val timeZoneID: String, val confirmPrevious: Boolean) :
        ManualNutritionTarget

    @Serializable @SerialName("newCurrent")
    data class NewCurrent(
        val dayID: UUID,
        val localDate: String,
        val timeZoneID: String,
        val previousActiveDayID: UUID? = null,
    ) : ManualNutritionTarget

    object Serializer : SwiftEnumSerializer<ManualNutritionTarget>(
        Recorded::class to Recorded.serializer(),
        Active::class to Active.serializer(),
        NewCurrent::class to NewCurrent.serializer(),
    )
}

@Serializable
data class DiaryMeal(
    val id: UUID,
    val dayID: UUID,
    val capturedAt: Instant,
    val eatenAt: Instant,
    val revision: Int,
    val changedRevision: Int? = null,
    val timePrecision: MealTimePrecision? = null,
    val items: List<FoodItem>,
    val photos: List<MealPhoto>,
    val submissions: List<MealSubmission>,
    /** The Coach's name for a mixed meal; null when never titled. */
    val title: MealTitle? = null,
    /** The zone where the meal was eaten (iOS time zone travel); null means the day's zone. */
    val timeZoneID: String? = null,
    /** The linked Coach turn while unfinished, set only by [dayMealsWithCoachState]; never stored. */
    @Transient val coachState: CoachTurnState? = null,
)

/** A meal name plus the foods it described, so adding or removing a food anywhere drops a stale name. */
@Serializable
data class MealTitle(val text: String, val foods: List<String>) {
    companion object {
        private fun key(name: String) = name.trimmedLikeSwift().lowercase()
        // Swift sorts strings by Unicode scalar, Kotlin's own order is by UTF-16 unit.
        private val byScalar = Comparator<String> { a, b ->
            val x = a.codePoints().toArray(); val y = b.codePoints().toArray()
            x.indices.firstOrNull { it < y.size && x[it] != y[it] }?.let { x[it].compareTo(y[it]) } ?: x.size.compareTo(y.size)
        }
        fun of(text: String, foods: List<String>) = MealTitle(text, foods.map(::key).sortedWith(byScalar))
    }
    fun names(items: List<FoodItem>) = foods == items.map { key(it.name) }.sortedWith(byScalar)
}

/**
 * One food keeps its name; several use the Coach title while it still fits, else the first two names and a count.
 * [spoken] says the count in words, since TalkBack reads "+2" as "plus 2".
 */
fun mealTitle(resources: Resources, items: List<FoodItem>, title: MealTitle?, note: String, spoken: Boolean = false): String {
    fun name(item: FoodItem) = if (item.provenance == NutritionProvenance.sample) resources.getString(R.string.food_sample_apple) else item.name
    if (items.size > 1 && title != null && title.names(items)) return title.text
    if (items.size > 2) return if (spoken) resources.getString(R.string.meal_notification_more, name(items[0]), name(items[1]), items.size - 2)
        else "${name(items[0])}, ${name(items[1])} +${items.size - 2}"
    if (items.isNotEmpty()) return items.joinToString(", ", transform = ::name)
    return note.trim().ifEmpty { resources.getString(R.string.meal) }
}

@Serializable
data class WeightEntry(
    val id: UUID,
    val dayID: UUID? = null,
    val measuredAt: Instant,
    val value: Double,
    val unit: String,
    val revision: Int = 1,
    val timePrecision: MealTimePrecision = MealTimePrecision.exact,
)

@Serializable
data class GoalRecord(
    val id: UUID,
    val effectiveLocalDate: String,
    val timeZoneID: String,
    val revision: Int,
    val targets: NutritionValues,
    val goalWeightKg: Double? = null,
    val exerciseCreditEnabled: Boolean,
    /** How the person tracks from this date (iOS portions); null is calories and grams. */
    val plan: TrackingPlan? = null,
) {
    /** The plan when this goal counts in portions; null for calories and grams. */
    val portionPlan: TrackingPlan? get() = plan?.takeIf { it.isPortions }
}

@Serializable
data class WorkoutSet(val repetitions: Int, val loadKg: Double? = null)

@Serializable
data class WorkoutExercise(val name: String, val sets: List<WorkoutSet>)

data class WorkoutDraft(
    val kind: WorkoutKind,
    val durationMinutes: Int,
    val exercises: List<WorkoutExercise>,
    val estimatedBurnKcal: Double? = null,
    val burnSource: WorkoutBurnSource? = null,
)

@Serializable
data class WorkoutSession(
    val id: UUID,
    val dayID: UUID,
    val performedAt: Instant,
    val timePrecision: MealTimePrecision,
    val revision: Int,
    val kind: WorkoutKind,
    val durationMinutes: Int,
    val exercises: List<WorkoutExercise>,
    val estimatedBurnKcal: Double? = null,
    val burnSource: WorkoutBurnSource? = null,
    val healthSource: String? = null,
) {
    val isFromHealth get() = burnSource == WorkoutBurnSource.health
}

@Serializable
data class DiarySnapshot(
    val schemaVersion: Int,
    val revision: Int,
    val profile: DiaryProfile,
    val days: List<TrackingDay>,
    val meals: List<DiaryMeal>,
    val weights: List<WeightEntry>,
    val goals: List<GoalRecord> = emptyList(),
    val workouts: List<WorkoutSession> = emptyList(),
    val coachTurns: List<CoachTurn> = emptyList(),
    val activeDayID: UUID? = null,
    val previousDayConfirmedAt: Instant? = null,
    val deletedMealIDs: List<UUID>,
    val deletedWeightIDs: List<UUID> = emptyList(),
    val deletedWorkoutIDs: List<UUID> = emptyList(),
    val lineage: List<UUID>? = null,
    val activeConversationSegmentID: UUID? = null,
)

/**
 * A Swift enum with labelled associated values: `{"caseName":{"label":value,…}}`, nil labels omitted.
 * Each case is a @Serializable class whose @SerialName is the Swift case name.
 */
abstract class SwiftEnumSerializer<T : Any>(private vararg val cases: Pair<KClass<out T>, KSerializer<out T>>) :
    KSerializer<T> {
    override val descriptor: SerialDescriptor = JsonObject.serializer().descriptor

    @Suppress("UNCHECKED_CAST")
    override fun serialize(encoder: Encoder, value: T) {
        val case = cases.first { it.first == value::class }.second as KSerializer<T>
        val json = (encoder as JsonEncoder).json
        encoder.encodeJsonElement(JsonObject(mapOf(case.descriptor.serialName to json.encodeToJsonElement(case, value))))
    }

    override fun deserialize(decoder: Decoder): T {
        val json = decoder as JsonDecoder
        val entry = json.decodeJsonElement().jsonObject.entries.singleOrNull()
            ?: throw SerializationException("Expected exactly one enum case key")
        val case = cases.firstOrNull { it.second.descriptor.serialName == entry.key }?.second
            ?: throw SerializationException("Unknown enum case")
        return json.json.decodeFromJsonElement(case, entry.value)
    }
}
