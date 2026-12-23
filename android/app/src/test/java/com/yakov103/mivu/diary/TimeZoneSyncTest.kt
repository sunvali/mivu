package com.yakov103.mivu.diary

import com.yakov103.mivu.ui.settings.utcOffset
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ports of ios/MivuTests/TimeZoneSyncTests.swift and the travel-day rule. */
class TimeZoneSyncTest {
    private val now = Instant.ofEpochSecond(1_800_000_000)
    private fun auto(zone: String) = TimeZoneState(TimeZoneMode.Automatic, zone)
    private val TimeZoneSync.Decision.announces get() = newProfileZone != null && state.lastSwitch?.announced == false

    @Test fun firstLaunchFollowsThePhoneAndOffersKeep() {
        val same = TimeZoneSync.decide(null, "Asia/Jerusalem", "Asia/Jerusalem", now)
        assertEquals(TimeZoneSync.Decision(auto("Asia/Jerusalem")), same)
        val moved = TimeZoneSync.decide(null, "Asia/Jerusalem", "America/New_York", now)
        assertEquals("America/New_York", moved.newProfileZone)
        assertTrue(moved.announces)
        assertEquals("Asia/Jerusalem", moved.state.lastSwitch?.from)
        assertEquals("America/New_York", moved.state.knownProfileZone)
    }

    @Test fun sameClockSwitchIsSilent() {
        val d = TimeZoneSync.decide(auto("Europe/Paris"), "Europe/Paris", "Europe/Berlin", now)
        assertEquals("Europe/Berlin", d.newProfileZone)
        assertFalse(d.announces)
    }

    @Test fun flipBackWithinAnHourIsSilent() {
        val first = TimeZoneSync.decide(auto("Asia/Jerusalem"), "Asia/Jerusalem", "Asia/Amman", now)
        val back = TimeZoneSync.decide(first.state, "Asia/Amman", "Asia/Jerusalem", now.plusSeconds(1800))
        assertEquals("Asia/Jerusalem", back.newProfileZone)
        assertFalse(back.announces)
    }

    @Test fun tripPinHoldsAwayAndReleasesAtHome() {
        val pin = TimeZoneState(TimeZoneMode.Pinned("Asia/Jerusalem", "Asia/Jerusalem"), "Asia/Jerusalem")
        assertNull(TimeZoneSync.decide(pin, "Asia/Jerusalem", "America/New_York", now).newProfileZone)
        val home = TimeZoneSync.decide(pin, "Asia/Jerusalem", "Asia/Jerusalem", now)
        assertEquals(TimeZoneSync.Decision(auto("Asia/Jerusalem")), home)
    }

    @Test fun outsideChangePinsWithoutRelease() {
        val d = TimeZoneSync.decide(auto("Asia/Jerusalem"), "Asia/Tokyo", "Asia/Jerusalem", now)
        assertEquals(TimeZoneMode.Pinned("Asia/Tokyo", null), d.state.mode)
        assertNull(d.newProfileZone)
    }

    @Test fun unknownZoneIsNotAClockChange() = assertFalse(TimeZoneSync.clockDiffers("Nope/Zone", "UTC", now))

    @Test fun stateSurvivesStorage() {
        val state = TimeZoneState(TimeZoneMode.Pinned("Asia/Jerusalem", null), "Asia/Jerusalem", TimeZoneSwitch("UTC", "Asia/Jerusalem", 5, true))
        for (s in listOf(state, auto("UTC"))) assertEquals(s, Json.decodeFromString(TimeZoneState.serializer(), Json.encodeToString(TimeZoneState.serializer(), s)))
    }

    @Test fun offsets() = assertEquals(listOf("GMT", "GMT+2", "GMT−5", "GMT+5:30", "GMT−3:30"), listOf(0, 7200, -18000, 19800, -12600).map(::utcOffset))

    @Test fun travelDayNeedsTwoOffsets() {
        val at = Instant.parse("2026-11-17T08:00:00Z")
        fun travel(dayZone: String, vararg zones: String?, revision: Int = 1): Boolean {
            val day = TrackingDay(UUID.randomUUID(), "2026-11-17", dayZone, at, DayCompleteness.unknown)
            return isTravelDay(day, zones.map { DiaryMeal(UUID.randomUUID(), day.id, at, at, revision, items = emptyList(), photos = emptyList(),
                submissions = emptyList(), timeZoneID = it) })
        }
        assertFalse(travel("Asia/Jerusalem", "Asia/Jerusalem", null))
        assertTrue(travel("Asia/Jerusalem", "America/New_York", null))
        assertFalse(travel("Europe/Paris", "Europe/Paris", "Europe/Berlin"))
        assertFalse(travel("Asia/Jerusalem", "America/New_York", null, revision = 0)) // unfinished captures do not count
    }
}
