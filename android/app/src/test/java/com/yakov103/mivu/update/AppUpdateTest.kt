package com.yakov103.mivu.update

import com.yakov103.mivu.connection.MemoryPreferences
import com.yakov103.mivu.update.AppUpdate.StoreVersion
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The iOS `AppUpdateTests` rules over scripted answers from Play and the website. */
class AppUpdateTest {
    private val prefs = MemoryPreferences()
    private val hour = 3_600_000L
    private val day = 24 * hour
    private var now = 1_000 * day
    private var store: () -> StoreVersion? = { null }
    private var config: () -> String = { throw IOException("offline") }
    private var requests = 0
    private fun update(version: String = "1.9") = AppUpdate(prefs, version, { requests++; store() }, { config() }, { now })
    private fun AppUpdate.checked() = apply { runBlocking { check() } }

    @Test fun versionsCompareByNumber() {
        assertTrue(isOlder("1.9", "1.10"))
        assertTrue(isOlder("1.9", "1.9.1"))
        assertFalse(isOlder("1.10", "1.9.4"))
        assertFalse(isOlder("1.9", "1.9.0"))
    }

    @Test fun aVersionIsOfferedOnlyAfterAWeekOnPlay() {
        store = { StoreVersion(20, 6) }
        val update = update().checked()
        assertNull(update.available.value)
        store = { StoreVersion(20, 7) }
        now += hour - 1; update.checked()
        assertNull("checked less than an hour ago", update.available.value)
        now += 1; update.checked()
        assertEquals(20, update.available.value)
        store = { throw IOException("offline") }
        now += hour; update.checked()
        assertEquals("a failure changes nothing", 20, update.available.value)
        assertEquals(3, requests)
    }

    @Test fun theCardShowsOncePerVersionAndOnceMoreAWeekLater() {
        store = { StoreVersion(20, 7) }
        val update = update().checked()
        assertTrue(update.showsCard())
        update.dismissCard()
        now += 7 * day - 1; assertFalse(update.showsCard())
        now += 1; assertTrue(update.showsCard())
        update.dismissCard()
        now += 30 * day; assertFalse(update.showsCard())
        store = { StoreVersion(21, 7) }
        assertTrue("a newer version starts over", update.checked().showsCard())
    }

    @Test fun theMinimumBlocksUntilItIsLoweredAndSurvivesFailures() {
        config = { """{"ios":"99.0","android":"99.0"}""" }
        assertFalse("another platform's minimum, and the key the live file already fills", update().checked().blocked.value)
        config = { """{"androidMinimum":"1.10"}""" }
        assertFalse(update("1.10").checked().blocked.value)
        assertTrue(update().checked().blocked.value)
        for (broken in listOf<() -> String>({ throw IOException("offline") }, { "<html>" })) {
            config = broken
            val offline = update()
            assertTrue("blocked from the first frame", offline.blocked.value)
            assertTrue(offline.checked().blocked.value)
            config = { """{"androidMinimum":null}""" }
            assertFalse("a blocked person is checked again at once", offline.checked().blocked.value)
            config = { """{"androidMinimum":"1.10"}""" }
            update().checked()
        }
    }

    @Test fun highlightsShowOnceToPeopleWhoUpdated() {
        val notes = mapOf("1.9" to listOf(1, 2), "2.0" to listOf(3))
        fun launch(version: String) = WhatsNew(prefs, version, notes).apply { recordLaunch() }
        assertNull("a new install", launch("1.9").pending.value)
        assertNull("a version without notes", launch("1.9.1").pending.value)
        assertEquals(listOf(3), launch("2.0").pending.value)
        val again = launch("2.0")
        assertEquals("kept until it is seen", listOf(3), again.pending.value)
        again.markSeen()
        assertNull(again.pending.value)
        assertNull(launch("2.0").pending.value)
    }
}
