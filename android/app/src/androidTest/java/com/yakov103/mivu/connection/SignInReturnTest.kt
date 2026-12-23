package com.yakov103.mivu.connection

import android.app.ActivityManager
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.yakov103.mivu.MainActivity
import com.yakov103.mivu.ui.settings.openCustomTab
import org.junit.Assert.assertEquals
import org.junit.Test

/** The ChatGPT sign-in tab must close once the page hands back to mivu://connected, not linger behind Mivu. A new emulator needs Chrome past its welcome screen. */
class SignInReturnTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val tasks = context.getSystemService(ActivityManager::class.java)

    @Test fun returningFromSignInClosesTheBrowserTab() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            scenario.onActivity { it.openCustomTab("about:blank") }
            waitFor("the sign-in tab opens above Mivu, in Mivu's task") { top()?.packageName != context.packageName }

            Thread.sleep(3_000) // the browser first opens a launcher screen, then the tab
            // What the sign-in page's redirect does: another app opens the link, as a new task.
            InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("am start -a android.intent.action.VIEW -d mivu://connected").close()
            waitFor("Mivu is back on top") { top()?.className == MainActivity::class.java.name }
            assertEquals("only Mivu is left in its task", 1, tasks.appTasks.single().taskInfo?.numActivities)
        } finally {
            tasks.appTasks.forEach { it.finishAndRemoveTask() } // the scenario cannot close an activity the return gave a new intent
        }
    }

    private fun top() = tasks.appTasks.singleOrNull()?.taskInfo?.topActivity

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out: $what" }
            Thread.sleep(100)
        }
    }
}
