package com.yakov103.mivu.health

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import com.yakov103.mivu.diary.Bootstrap
import com.yakov103.mivu.diary.DayCompleteness
import com.yakov103.mivu.diary.DiaryArchive
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.DiaryProfile
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.ExerciseCredit
import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.HealthWorkout
import com.yakov103.mivu.diary.MealTimePrecision
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.TrackingDay
import com.yakov103.mivu.diary.WorkoutBurnSource
import com.yakov103.mivu.diary.WorkoutDraft
import com.yakov103.mivu.diary.WorkoutKind
import com.yakov103.mivu.diary.applyHealthWorkouts
import com.yakov103.mivu.diary.createWorkout
import com.yakov103.mivu.diary.deleteWorkout
import com.yakov103.mivu.diary.exportArchive
import com.yakov103.mivu.diary.importArchive
import com.yakov103.mivu.diary.setGoals
import com.yakov103.mivu.diary.withoutHealthWorkouts
import com.yakov103.mivu.widget.widgetSnapshot
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** iOS `HealthWorkoutStoreTests` and `HealthWorkoutSyncTests` on synthetic workouts and a fake Health Connect. */
class HealthWorkoutSyncTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone = "Asia/Jerusalem"
    /** 10:00 in Jerusalem on 2027-01-15. */
    private val now = Instant.parse("2027-01-15T08:00:00Z")
    private lateinit var repository: DiaryRepository
    private lateinit var db: DiaryDatabase
    private lateinit var profileID: UUID
    private val reader = FakeReader()
    private lateinit var sync: HealthWorkoutSync

    private class FakeReader : HealthWorkoutReading {
        var workouts = listOf<HealthWorkout>()
        var deleted = listOf<UUID>()
        var allowed = true
        var available = HealthAvailability.Ready
        var failure: Exception? = null
        val tokens = mutableListOf<String?>()
        override fun availability() = available
        override suspend fun granted() = allowed
        override suspend fun changes(since: Instant, token: String?): HealthChanges {
            failure?.let { throw it }
            tokens += token
            return HealthChanges(workouts, deleted, "token-${tokens.size}")
        }
    }

    @Before fun open() = runBlocking {
        clear()
        repository = DiaryRepository(context)
        profileID = (repository.bootstrap() as Bootstrap.Ready).profileID
        db = repository.database(profileID)
        days("2027-01-15")
        sync = HealthWorkoutSync(repository, reader) { now }
    }

    @After fun clear() {
        File(context.filesDir, "profiles").deleteRecursively()
        DiaryRepository.preferences(context).edit { clear() }
    }

    /** The diary with exactly these days, each opened at 07:00 in Jerusalem, and the last one active. */
    private fun days(vararg labels: String) {
        val days = labels.map { TrackingDay(UUID.randomUUID(), it, zone, Instant.parse("${it}T05:00:00Z"), DayCompleteness.unknown) }
        val old = db.snapshot()
        db.replaceAll(old.copy(revision = old.revision + 1, profile = old.profile.copy(timeZoneID = zone), days = days, activeDayID = days.last().id))
    }

    private fun run(start: String, minutes: Double = 45.0, kcal: Double? = 412.0, id: UUID = UUID.randomUUID(), source: String? = "Garmin Connect") =
        Instant.parse(start).let { HealthWorkout(id, it, it + Duration.ofMillis((minutes * 60_000).toLong()), kcal, source, WorkoutKind.cardio) }

    private fun apply(vararg workouts: HealthWorkout, deleted: List<UUID> = emptyList(), at: Instant = now) = db.applyHealthWorkouts(workouts.toList(), deleted, at)
    private val workouts get() = db.snapshot().workouts

    @Test fun importsIntoTheDayWithItsSource() {
        val run = run("2027-01-15T05:00:00Z")
        apply(run)
        val saved = workouts.single()
        assertEquals(run.id, saved.id)
        assertEquals(db.head().activeDayID, saved.dayID)
        assertEquals("Garmin Connect", saved.healthSource)
        assertEquals(WorkoutBurnSource.health, saved.burnSource)
        assertEquals(MealTimePrecision.exact, saved.timePrecision)
        assertEquals(listOf(45, 1), listOf(saved.durationMinutes, saved.revision))
        assertEquals(412.0, saved.estimatedBurnKcal!!, 0.0)
        // Reading the same window again changes nothing, not even the diary's revision.
        val before = db.snapshot()
        apply(run)
        assertEquals(before, db.snapshot())
    }

    @Test fun skipsDatesWithoutADayAndBeforeTheWindow() {
        days("2027-01-07", "2027-01-15")
        apply(run("2027-01-12T05:00:00Z"), run("2027-01-07T05:00:00Z"))
        assertTrue(workouts.isEmpty())
        assertEquals(2, db.snapshot().days.size)
    }

    @Test fun theDiarysZoneDecidesTheDateAndAMovedWorkoutFollowsIt() {
        days("2027-01-14", "2027-01-15")
        val id = UUID.randomUUID()
        apply(run("2027-01-14T23:30:00Z", id = id)) // 01:30 the next day in Jerusalem
        val (thursday, friday) = db.snapshot().days
        assertEquals(friday.id, workouts.single().dayID)
        apply(run("2027-01-14T10:00:00Z", id = id))
        assertEquals(thursday.id, workouts.single().dayID)
    }

    @Test fun aChangeUpdatesAndADeletionStaysDeleted() {
        val id = UUID.randomUUID()
        val own = db.createWorkout("2027-01-15", WorkoutDraft(WorkoutKind.strength, 30, emptyList()))
        apply(run("2027-01-15T05:00:00Z", id = id))
        apply(run("2027-01-15T05:00:00Z", kcal = 430.0, id = id, source = null))
        workouts.single { it.id == id }.let {
            assertEquals(2, it.revision)
            assertEquals(430.0, it.estimatedBurnKcal!!, 0.0)
            assertEquals("Garmin Connect", it.healthSource) // its app was uninstalled since
        }
        apply(deleted = listOf(id, own.id, UUID.randomUUID())) // only an imported workout can be deleted at the source
        apply(run("2027-01-15T05:00:00Z", id = id))
        assertEquals(listOf(own.id), workouts.map { it.id })
    }

    @Test fun aWorkoutDeletedInMivuIsNotImportedAgain() {
        val run = run("2027-01-15T05:00:00Z")
        apply(run)
        db.deleteWorkout(run.id, 1)
        apply(run)
        assertTrue(workouts.isEmpty())
    }

    @Test fun olderDaysStayAsTheyWere() {
        days("2027-01-07", "2027-01-15")
        val id = UUID.randomUUID()
        apply(run("2027-01-07T05:00:00Z", id = id), at = Instant.parse("2027-01-08T08:00:00Z"))
        val before = db.snapshot()
        assertEquals(listOf(id), before.workouts.map { it.id })
        apply(run("2027-01-07T05:00:00Z", kcal = 999.0, id = id))
        apply(run("2027-01-15T05:00:00Z", id = id)) // nor can an edit move it out of a frozen day
        apply(deleted = listOf(id))
        assertEquals(before, db.snapshot())
    }

    @Test fun zeroCaloriesAreUnknownAndDurationIsClamped() {
        val short = run("2027-01-15T05:00:00Z", minutes = 1.0 / 3, kcal = 0.0)
        val long = run("2027-01-15T06:00:00Z", minutes = 1800.0)
        apply(short, long)
        val saved = workouts.associateBy { it.id }
        assertNull(saved.getValue(short.id).estimatedBurnKcal)
        assertEquals(listOf(1, 1440), listOf(short, long).map { saved.getValue(it.id).durationMinutes })
    }

    @Test fun connectingImportsAndAddsCreditFromToday() = runBlocking {
        db.setGoals(GoalRecord(UUID.randomUUID(), "2027-01-01", zone, 0, NutritionValues(kcal = 2_000.0), exerciseCreditEnabled = false), null)
        reader.workouts = listOf(run("2027-01-15T05:00:00Z"))
        assertTrue(sync.connect(profileID, addToBudget = true))
        assertTrue(sync.connect(profileID, addToBudget = true))
        val goals = db.snapshot().goals.sortedBy { it.effectiveLocalDate }
        assertEquals(listOf("2027-01-01" to false, "2027-01-15" to true), goals.map { it.effectiveLocalDate to it.exerciseCreditEnabled })
        assertEquals(1, workouts.size)
        assertEquals(listOf(null, "token-1"), reader.tokens)
        assertEquals(2_412.0, db.widgetSnapshot(now).target!!, 0.0) // the widget shows Today's budget
        // The switch is this phone's and survives a restart.
        assertEquals(setOf(profileID.toString()), HealthWorkoutSync(repository, reader).connected.value)
    }

    @Test fun turningItOffKeepsWorkoutsAndLaterReportsWhatWasDeleted() = runBlocking {
        val run = run("2027-01-15T05:00:00Z")
        reader.workouts = listOf(run)
        sync.connect(profileID, addToBudget = false)
        sync.disconnect(profileID)
        reader.workouts = emptyList(); reader.deleted = listOf(run.id)
        sync.sync(profileID)
        assertEquals(listOf(run.id), workouts.map { it.id })
        sync.connect(profileID, addToBudget = false)
        assertEquals(listOf(null, "token-1"), reader.tokens)
        assertTrue(workouts.isEmpty())
    }

    /** The app can stop after the diary is gone and before the switch is off. */
    @Test fun aDeleteCutShortDoesNotReconnectTheRestoredDiary() = runBlocking {
        assertTrue(sync.connect(profileID, addToBudget = false))
        val diary = File(context.filesDir, "profiles")
        val aside = File(context.cacheDir, "profiles-aside").apply { deleteRecursively() }
        assertTrue(diary.renameTo(aside))
        assertEquals("started without the diary", emptySet<String>(), HealthWorkoutSync(repository, reader).connected.value)
        assertTrue(aside.renameTo(diary))
        assertEquals("started again after it was restored", emptySet<String>(), HealthWorkoutSync(repository, reader).connected.value)
    }

    @Test fun accessTakenBackTurnsItOffAndKeepsWorkouts() = runBlocking {
        reader.workouts = listOf(run("2027-01-15T05:00:00Z"))
        sync.connect(profileID, addToBudget = false)
        reader.allowed = false
        sync.sync(profileID)
        assertTrue(sync.connected.value.isEmpty())
        assertEquals(1, reader.tokens.size)
        assertEquals(1, workouts.size)
    }

    @Test fun aFailedReadOrMissingHealthConnectChangesNothing() = runBlocking {
        reader.workouts = listOf(run("2027-01-15T05:00:00Z"))
        sync.connect(profileID, addToBudget = false)
        reader.failure = SecurityException("synthetic")
        sync.sync(profileID)
        reader.failure = null
        reader.available = HealthAvailability.NeedsInstall
        sync.sync(profileID)
        assertTrue(profileID.toString() in sync.connected.value)
        assertEquals(1, workouts.size)
        reader.available = HealthAvailability.Ready
        sync.sync(profileID)
        assertEquals("token-1", reader.tokens.last()) // the next good read continues from the last good one
    }

    @Test fun neverReadsUntilTurnedOn() = runBlocking {
        sync.sync(profileID)
        assertTrue(reader.tokens.isEmpty())
        assertFalse(profileID.toString() in sync.connected.value)
    }

    /** A person moving from an iPhone: the same run is in the restored diary under its Apple Health ID and in Health Connect. */
    @Test fun aRunRestoredFromIosAndImportedHereEarnsOnceAndSurvivesTheWayBack() {
        val restored = run("2027-01-15T05:00:00Z")
        apply(restored)
        apply(run("2027-01-15T05:00:10Z", kcal = 415.0))
        val both = workouts
        assertEquals(2, both.size)
        assertEquals(412.0, ExerciseCredit.daily(both).creditedKcal, 0.0)
        val archive = ByteArrayOutputStream().also(db::exportArchive).toByteArray()
        assertEquals(both, DiaryArchive.decode(ByteArrayInputStream(archive)).workouts)
        // A folder backup leaves them out, and restoring it keeps this phone's copies.
        val backup = ByteArrayOutputStream().also { DiaryArchive.encode(db.snapshot().withoutHealthWorkouts(), it) }.toByteArray()
        assertFalse(backup.decodeToString().contains("Garmin Connect"))
        db.importArchive(ByteArrayInputStream(backup))
        assertEquals(both.toSet(), workouts.toSet())
    }
}
