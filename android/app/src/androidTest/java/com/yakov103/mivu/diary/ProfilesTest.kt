package com.yakov103.mivu.diary

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.yakov103.mivu.pip.CompanionLastActive
import com.yakov103.mivu.progress.PipNoticeStore
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Creating, leaving and deleting the separate diaries on one phone. Synthetic data only. */
class ProfilesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val folder = File(context.filesDir, "profiles")
    private val repository = DiaryRepository(context)
    private val open get() = (repository.bootstrapState.value as? Bootstrap.Ready)?.profileID

    @Before @After fun wipe() {
        folder.deleteRecursively()
        DiaryRepository.preferences(context).edit().clear().commit()
    }

    private fun create(name: String): UUID = runBlocking {
        repository.createProfile(name, setUp = false)
        open!!.also { repository.database(it).recordWeight(80.0) }
    }

    @Test fun deletingAnotherProfileRemovesOnlyItsData() = runBlocking {
        val doomed = create("Second")
        val kept = create("First")
        val before = repository.database(kept).snapshot()
        val active = CompanionLastActive(repository.preferences)
        active.record(doomed, 1); active.record(kept, 2)
        repository.preferences.edit().putString(PipNoticeStore.KEY + doomed, "{}").putString(PipNoticeStore.KEY + kept, "{}").commit()
        fun photo(id: UUID) = File(DiaryRepository.draftPhotos(context, id).apply { mkdirs() }, "p.jpg").apply { writeText("x") }
        val (doomedPhoto, keptPhoto) = photo(doomed) to photo(kept)

        assertFalse("another diary is left", repository.deleteProfile(doomed))

        assertEquals("the open diary stays open", kept, open)
        assertEquals(before, repository.database(kept).snapshot())
        assertEquals(listOf(kept.toString().uppercase()), folder.list()!!.toList())
        val keys = repository.preferences.all.keys
        assertTrue(keys.none { doomed.toString() in it }); assertEquals(2L, active.at(kept)); assertTrue(PipNoticeStore.KEY + kept in keys)
        assertFalse(doomedPhoto.exists()); assertTrue(keptPhoto.exists())
        assertThrows("late work never starts an empty diary in its place", DiaryError.WrongOwner::class.java) { repository.database(doomed) }
        assertFalse(repository.hasDiary(doomed))
        keptPhoto.delete()
        Unit
    }

    @Test fun deletingTheOpenProfileAsksWhichToOpenAndTheLastOneStartsOver() = runBlocking {
        val other = create("Other")
        assertFalse(repository.deleteProfile(create("Open")))
        assertEquals(listOf(other), (repository.bootstrapState.value as Bootstrap.Choose).profiles.map { it.id })

        repository.choose(other)
        assertTrue("it was the last one", repository.deleteProfile(other))
        val fresh = open!!
        assertEquals("My diary", repository.database(fresh).head().profile.name)
        assertTrue(repository.database(fresh).snapshot().weights.isEmpty())
        assertTrue("a new first diary offers setup", repository.takeSetup())
    }

    @Test fun signingOutKeepsTheDiaryAndIsRememberedByTheNextLaunch() = runBlocking {
        val id = create("Only")
        assertEquals(listOf(id), (repository.signOut() as Bootstrap.Choose).profiles.map { it.id })
        repository.database(id).close()
        val relaunched = DiaryRepository(context)
        assertEquals(listOf(id), (relaunched.bootstrap() as Bootstrap.Choose).profiles.map { it.id })
        assertEquals(1, relaunched.database(id).snapshot().weights.size)
        assertEquals(Bootstrap.Ready(id), relaunched.choose(id))
    }

    @Test fun aDeletedProfileCanComeBackFromItsArchive() = runBlocking {
        val id = create("Archived")
        val archive = repository.database(id).snapshot()
        repository.deleteProfile(id)
        PhotoSpool(File(context.cacheDir, "archive-${UUID.randomUUID()}")).use { repository.importProfile(archive, it) }
        assertEquals(1, repository.database(id).snapshot().weights.size)
    }
}
