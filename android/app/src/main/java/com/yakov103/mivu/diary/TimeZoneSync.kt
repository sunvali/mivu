package com.yakov103.mivu.diary

import android.content.SharedPreferences
import android.icu.text.TimeZoneNames
import android.icu.util.ULocale
import androidx.core.content.edit
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Ports of ios/Mivu/Diary/TimeZoneSync.swift and the day rules of DiaryDatabaseMealMutations.swift.

@Serializable
sealed interface TimeZoneMode {
    @Serializable @SerialName("automatic") data object Automatic : TimeZoneMode
    /** The diary stays on [zone]; once the phone is back on [untilDeviceZone] it follows the phone again. */
    @Serializable @SerialName("pinned") data class Pinned(val zone: String, val untilDeviceZone: String?) : TimeZoneMode
}

/** One change of the diary's zone made by following the phone; [announced] once the person was told, or need not be. */
@Serializable
data class TimeZoneSwitch(val from: String, val to: String, val at: Long, val announced: Boolean)

@Serializable
data class TimeZoneState(val mode: TimeZoneMode, val knownProfileZone: String, val lastSwitch: TimeZoneSwitch? = null)

object TimeZoneSync {
    /** The state to save, and the zone to write to the profile first when it should follow the phone. */
    data class Decision(val state: TimeZoneState, val newProfileZone: String? = null)

    fun decide(state: TimeZoneState?, profileZone: String, deviceZone: String, now: Instant): Decision {
        // First launch: a zone saved long ago is usually stale, so follow the phone; the announcement's Keep restores a real choice.
        val known = state ?: TimeZoneState(TimeZoneMode.Automatic, profileZone)
        // The profile zone changed elsewhere (Coach, a restore): adopt it, pinned when it differs from the phone.
        if (known.knownProfileZone != profileZone) return Decision(known.copy(knownProfileZone = profileZone,
            mode = if (profileZone == deviceZone) TimeZoneMode.Automatic else TimeZoneMode.Pinned(profileZone, null)))
        val mode = known.mode.let { if (it is TimeZoneMode.Pinned && it.untilDeviceZone == deviceZone) TimeZoneMode.Automatic else it }
        if (mode != TimeZoneMode.Automatic || profileZone == deviceZone) return Decision(known.copy(mode = mode))
        // Two switches within an hour are a border, not a trip.
        val announce = clockDiffers(profileZone, deviceZone, now) &&
            (known.lastSwitch == null || Duration.between(Instant.ofEpochMilli(known.lastSwitch.at), now) >= Duration.ofHours(1))
        return Decision(TimeZoneState(mode, deviceZone, TimeZoneSwitch(profileZone, deviceZone, now.toEpochMilli(), !announce)), deviceZone)
    }

    /** Whether two zones show different clock times at [at]; an unknown zone (a corrupt backup) reads as no difference. */
    fun clockDiffers(a: String, b: String, at: Instant): Boolean {
        val offsets = listOf(a, b).map { (zoneOrNull(it) ?: return false).rules.getOffset(at) }
        return offsets[0] != offsets[1]
    }

    /** The zone's city in [locale] ("Нью-Йорк" for "America/New_York"); a zone with no city ("UTC", "Etc/GMT+5") keeps its own name. */
    fun city(zoneID: String, locale: Locale = Locale.getDefault()): String {
        val name = zoneID.substringAfterLast('/').replace('_', ' ')
        if ('/' !in zoneID || zoneID.startsWith("Etc/")) return name
        return TimeZoneNames.getInstance(ULocale.forLocale(locale)).getExemplarLocationName(zoneID) ?: name
    }
}

internal fun zoneOrNull(id: String): ZoneId? = runCatching { ZoneId.of(id, ZoneId.SHORT_IDS) }.getOrNull()

/** The mode per diary on this phone, never in the diary: another phone has its own clock. */
class TimeZoneStateStore(private val preferences: SharedPreferences) {
    fun state(profileID: UUID): TimeZoneState? = preferences.getString(KEY + profileID, null)
        ?.let { runCatching { Json.decodeFromString(TimeZoneState.serializer(), it) }.getOrNull() }
    fun save(state: TimeZoneState, profileID: UUID) = preferences.edit { putString(KEY + profileID, Json.encodeToString(TimeZoneState.serializer(), state)) }
    companion object { const val KEY = "timeZoneState." }
}

/** Whether [at] belongs to [day]: its own date there, or the travel day (its waking date in the profile zone is not past it). */
internal fun fallsOn(at: Instant, day: TrackingDay, profileZone: String): Boolean =
    diaryDateLabel(at, day.timeZoneID) == day.localDate || (wakingDateLabel(at, profileZone) <= day.localDate && at >= day.startAt)

/** A day whose saved meals were eaten on more than one clock; a meal without its own zone ate on the day's. */
fun isTravelDay(day: TrackingDay, meals: List<DiaryMeal>): Boolean =
    meals.filter { it.revision > 0 }.map { zoneOrNull(it.timeZoneID ?: day.timeZoneID)?.rules?.getOffset(day.startAt) }.distinct().size > 1
