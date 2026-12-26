package com.yakov103.mivu.ui.settings

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.yakov103.mivu.backup.BackupFolder
import com.yakov103.mivu.backup.FolderBackup
import com.yakov103.mivu.diary.Bootstrap
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.recordWeight
import com.yakov103.mivu.ui.theme.MivuTheme
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class FolderBackupSectionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val root = File(context.cacheDir, "folder-backup-section-test")
    private val repository = DiaryRepository(context)
    private var bytes: ByteArray? = null
    private var broken = false
    private val folder = object : BackupFolder {
        override fun read(name: String) = bytes?.inputStream()
        override fun replace(name: String, fresh: String, file: File) { if (broken) throw IOException("cut off"); bytes = file.readBytes() }
        override fun delete(name: String) { bytes = null }
    }

    @Before @After fun wipe() {
        root.deleteRecursively()
        File(context.filesDir, "profiles").deleteRecursively()
        DiaryRepository.preferences(context).edit().clear().commit()
    }

    private fun waitFor(text: String) = compose.waitUntil(15_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun savedIsNotShownAboveALaterFailure() {
        root.mkdirs()
        runBlocking { repository.createProfile("Sample", setUp = false) }
        val id = (repository.bootstrapState.value as Bootstrap.Ready).profileID
        val backup = FolderBackup(File(root, "settings"), context.cacheDir, repository) { folder }
        runBlocking { backup.select(id, "a"); backup.save(id) }
        compose.setContent { MivuTheme { FolderBackupSection(id, backup, CoroutineScope(Dispatchers.Main)) } }
        waitFor("Saved to backup folder")
        broken = true
        repository.database(id).recordWeight(81.0)
        runBlocking { backup.save(id) }
        waitFor("Backup pending")
        compose.onNodeWithText("Saved to backup folder").assertDoesNotExist()
    }

    @Test fun turningItOffSaysTheCopyStays() {
        root.mkdirs()
        runBlocking { repository.createProfile("Sample", setUp = false) }
        val id = (repository.bootstrapState.value as Bootstrap.Ready).profileID
        val backup = FolderBackup(File(root, "settings"), context.cacheDir, repository) { folder }
        compose.setContent { MivuTheme { FolderBackupSection(id, backup, CoroutineScope(Dispatchers.Main)) } }
        waitFor("No backup folder selected")
        compose.onNodeWithText("Turn off folder backup").assertDoesNotExist()
        runBlocking { backup.select(id, "a"); backup.save(id) }
        waitFor("Saved to backup folder")
        compose.onNodeWithText("Turning backup off keeps the copy already in the folder.", substring = true).assertExists()
        compose.onNodeWithText("Turn off folder backup").performClick()
        waitFor("No backup folder selected")
        assertNotNull(bytes)
    }
}
