package com.yakov103.mivu.backup

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.yakov103.mivu.backup.FolderBackupStatus.Problem
import com.yakov103.mivu.diary.Bootstrap
import com.yakov103.mivu.diary.DiaryArchive
import com.yakov103.mivu.diary.DiaryError
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.DiarySnapshot
import com.yakov103.mivu.diary.recordWeight
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The backup rules over plain folders; the system folder itself is checked by hand. Synthetic data only. */
class FolderBackupTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val root = File(context.cacheDir, "folder-backup-test")
    private val settings = File(root, "settings")
    private val repository = DiaryRepository(context)
    /** Folders by address; one that is missing here no longer opens. */
    private val folders = mutableMapOf("a" to PlainFolder(File(root, "a")), "b" to PlainFolder(File(root, "b")))
    private var clock = 1_000L
    private lateinit var id: UUID
    private var backup = make()

    private class PlainFolder(val directory: File) : BackupFolder {
        var broken = false
        override fun read(name: String) = File(directory, name).takeIf { it.isFile }?.inputStream()
        override fun replace(name: String, fresh: String, file: File) {
            if (broken) { File(directory, fresh).writeText("{"); throw IOException("cut off") }
            file.copyTo(File(directory, name), overwrite = true)
            File(directory, fresh).delete()
        }
        override fun delete(name: String) { File(directory, name).delete() }
    }

    private fun make() = FolderBackup(settings, context.cacheDir, repository, { clock }) { folders[it] }

    @Before fun open() = runBlocking {
        wipe()
        folders.values.forEach { it.directory.mkdirs() }
        repository.createProfile("Sample", setUp = false)
        id = (repository.bootstrapState.value as Bootstrap.Ready).profileID
        log(80.0)
    }

    @After fun wipe() {
        root.deleteRecursively()
        File(context.filesDir, "profiles").deleteRecursively()
        DiaryRepository.preferences(context).edit().clear().commit()
    }

    private fun log(weight: Double) { repository.database(id).recordWeight(weight) }
    private fun status() = runBlocking { backup.status(id).first() }
    private fun save(force: Boolean = false) = runBlocking { backup.save(id, force) }
    private fun select(folder: String) = runBlocking { backup.select(id, folder) }
    private fun file(folder: String) = File(folders.getValue(folder).directory, FolderBackup.name(id))
    private fun copy(folder: String): DiarySnapshot = file(folder).inputStream().use { DiaryArchive.decode(it, id) }
    private fun put(folder: String, snapshot: DiarySnapshot) = file(folder).outputStream().use { DiaryArchive.encode(snapshot, it) }

    @Test fun theFolderFollowsTheDiaryAndSavedMeansWritten() {
        assertEquals(FolderBackupStatus(), status())
        select("a")
        assertEquals("nothing is written yet", FolderBackupStatus(true, null, Problem.Pending), status())
        save()
        assertEquals(FolderBackupStatus(true, 1_000), status())
        assertEquals(repository.database(id).snapshot(), copy("a"))
        clock = 2_000
        save()
        assertEquals("an unchanged diary is not written again", 1_000L, status().savedAt)
        log(81.0); save()
        assertEquals(81.0, copy("a").weights.single().value, 0.0)
        assertEquals(2_000L, status().savedAt)
    }

    @Test fun aFailedWriteStaysVisibleUntilOneSucceeds() {
        select("a"); save()
        folders.getValue("a").broken = true
        log(81.0); save()
        assertEquals(FolderBackupStatus(true, 1_000, Problem.Pending), status())
        assertEquals("the last good copy is still there", 80.0, copy("a").weights.single().value, 0.0)
        backup = make() // the app was restarted
        assertEquals(Problem.Pending, status().problem)
        val gone = folders.remove("a")!!
        save()
        assertEquals("a folder that no longer opens holds nothing saved", FolderBackupStatus(true, null, Problem.Pending), status())
        folders["a"] = gone.apply { broken = false }
        save()
        assertNull(status().problem)
        assertEquals(81.0, copy("a").weights.single().value, 0.0)
    }

    @Test fun aNewerOrUnrelatedCopyIsNeverOverwritten() {
        val older = repository.database(id).snapshot()
        for (other in listOf(
            older.copy(revision = older.revision + 5, lineage = older.lineage!! + UUID.randomUUID()), // the same diary, further on elsewhere
            older.copy(revision = 0, lineage = listOf(UUID.randomUUID())), // the same profile on another timeline
            older.copy(revision = 0, deletedMealIDs = listOf(UUID.randomUUID()), lineage = listOf(older.lineage!!.first())), // a deletion this diary lacks
        )) {
            put("a", other)
            val before = file("a").readBytes()
            select("a"); save(); save(force = true)
            assertEquals(Problem.Conflict, status().problem)
            assertNull(status().savedAt)
            assertArrayEquals(before, file("a").readBytes())
            assertThrows(DiaryError.StaleArchive::class.java) { runBlocking { backup.removeProfile(id) } }
            assertTrue(file("a").exists())
        }
        file("a").delete()
        save()
        assertNull("once the copy is moved away the backup resumes", status().problem)
    }

    @Test fun aDamagedCopyIsNotReplaced() {
        file("a").writeText("not an archive")
        select("a"); save()
        assertEquals(Problem.Pending, status().problem)
        assertEquals("not an archive", file("a").readText())
    }

    @Test fun anotherFolderTakesOverOnlyOnceItHoldsACopy() {
        select("a"); save()
        folders.getValue("b").broken = true
        select("b"); save()
        assertTrue("the only good copy stays", file("a").exists())
        folders.getValue("b").broken = false
        save()
        assertFalse(file("a").exists())
        assertEquals(80.0, copy("b").weights.single().value, 0.0)
        assertEquals(FolderBackupStatus(true, 1_000), status())
    }

    @Test fun removingAProfileRemovesItsCopyAndNothingElse() = runBlocking {
        val neighbour = File(folders.getValue("a").directory, FolderBackup.name(UUID.randomUUID())).apply { writeText("another profile") }
        select("a"); save()
        backup.removeProfile(id)
        assertFalse(file("a").exists())
        assertEquals("another profile", neighbour.readText())
        assertEquals(FolderBackupStatus(), status())
        select("a"); save(); folders.remove("a")
        backup.removeProfile(id) // a folder that is gone cannot be cleaned and does not keep the profile
        assertEquals(FolderBackupStatus(), status())
    }

    @Test fun aCopyFromAnotherPhoneCarriesOnWhereItWasRestored() = runBlocking {
        select("a"); save()
        settings.deleteRecursively(); backup = make() // the new phone: same diary, no record of the folder
        log(81.0)
        select("a"); save()
        assertNotNull(status().savedAt)
        assertEquals(81.0, copy("a").weights.single().value, 0.0)
    }

    @Test fun turnedOffItWritesNothingAndKeepsTheCopy() = runBlocking {
        select("a"); save()
        backup.turnOff(id)
        assertEquals(FolderBackupStatus(), status())
        log(81.0); save(); save(force = true)
        assertEquals("the copy stays as it was", 80.0, copy("a").weights.single().value, 0.0)
        backup = make() // the app was restarted
        assertEquals(FolderBackupStatus(), status())
        select("a"); save()
        assertEquals("turned on again in the same folder, it carries on", FolderBackupStatus(true, 1_000), status())
        assertEquals(81.0, copy("a").weights.single().value, 0.0)
    }

    /** The question before deleting a diary promises that its copy goes too. */
    @Test fun deletingTheDiaryAfterTurningOffStillRemovesOurCopy() = runBlocking {
        select("a"); save()
        backup.turnOff(id)
        backup.removeProfile(id)
        assertFalse(file("a").exists())
    }

    @Test fun afterTurningOffACopyThatIsNoLongerOursNeverStopsADelete() = runBlocking {
        select("a"); save()
        backup.turnOff(id)
        val theirs = copy("a").let { it.copy(lineage = it.lineage.orEmpty() + UUID.randomUUID()) }
        put("a", theirs)
        backup.removeProfile(id)
        assertTrue(file("a").exists())
    }

    @Test fun deletingTheDiaryAlsoRemovesTheCopyFromBeforeBackupWasTurnedOff() = runBlocking {
        select("a"); save()
        backup.turnOff(id)
        select("b"); save()
        assertTrue("the turned-off copy stays until then", file("a").exists())
        backup.removeProfile(id)
        assertFalse(file("a").exists())
        assertFalse(file("b").exists())
    }

    @Test fun afterTurningOffADamagedCopyNeverStopsADelete() = runBlocking {
        select("a"); save()
        backup.turnOff(id)
        file("a").writeText("damaged")
        backup.removeProfile(id)
        assertTrue(file("a").exists())
    }

    @Test fun turnedOffInTheMiddleOfAMoveItKeepsBothFolders() = runBlocking {
        select("a"); save()
        folders.getValue("b").broken = true
        select("b"); save()
        backup.turnOff(id)
        folders.getValue("b").broken = false
        file("b").parentFile!!.listFiles()!!.forEach { it.delete() }
        save()
        assertTrue(file("a").exists())
        assertFalse(file("b").exists())
    }
}
