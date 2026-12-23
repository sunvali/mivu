package com.yakov103.mivu

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.yakov103.mivu.coach.CoachReplyNotification
import com.yakov103.mivu.connection.AccountState
import com.yakov103.mivu.diary.Bootstrap
import com.yakov103.mivu.quick.QuickAction
import com.yakov103.mivu.rating.PlayReview
import com.yakov103.mivu.quick.receive
import com.yakov103.mivu.ui.CoachHooks
import com.yakov103.mivu.ui.MivuApp
import com.yakov103.mivu.ui.theme.MivuTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var language = ""
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SampleMode.configure(intent)
        val app = application as MivuApplication
        // A restored activity (rotation, or a process death) already handled its intent: bring back only a request it had
        // not opened yet. Recents re-sends the original intent, which must not open the camera again.
        if (savedInstanceState != null) savedInstanceState.getString(PENDING_QUICK)?.let { name ->
            app.quickRequest.value = QuickAction.entries.firstOrNull { it.name == name }
        } else if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) app.receive(intent)
        app.drainSampleAnalysis()
        app.watchNetworkForCoach()
        // Each time Mivu comes on screen or another profile opens: Health Connect answers only the app on screen.
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.RESUMED) { app.repository.bootstrapState.collect { if (it is Bootstrap.Ready) app.syncHealth() } } }
        // Screen models hold text they already worded; in a new language they start again from the diary.
        language = getString(R.string.app_language)
        if (savedInstanceState != null && savedInstanceState.getString(LANGUAGE) != language) viewModelStore.clear()
        enableEdgeToEdge()
        val coach = CoachHooks(
            drain = { app.drainCoach(retryWaiting = it) },
            connected = app.chatGPT.state.map { it.canInfer }.stateIn(lifecycleScope, SharingStarted.Eagerly, app.chatGPT.state.value.canInfer),
            activity = app.coachWorker.activity,
            tryAgain = app.coachWorker::noteTryAgain,
            // Only a reply that can finish away from the screen will ever be announced.
            onSent = { if (app.chatGPT.state.value.canInfer && !app.onDevice && CoachReplyNotification.shouldAskPermission(this))
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) },
        )
        setContent {
            MivuTheme {
                MivuApp(app.repository, onMealCaptured = { app.drainSampleAnalysis() }, coach = coach, connection = app.chatGPT, backup = app.folderBackup,
                    update = app.appUpdate, whatsNew = app.whatsNew,
                    appScope = app.scope, setupNewDiary = true, quickRequest = app.quickRequest, openedMeal = { app.openedMeal },
                    requestReview = PlayReview::request, health = app.health.takeUnless { SampleMode.enabled })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        (application as MivuApplication).receive(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(LANGUAGE, language)
        (application as MivuApplication).quickRequest.value?.let { outState.putString(PENDING_QUICK, it.name) }
    }

    override fun onStart() {
        super.onStart()
        val app = application as MivuApplication
        app.screenVisible = true
        app.chatGPT.refreshNano() // a download or AICore update may have finished while Mivu was away
        app.rollOverDay()
        app.scope.launch { app.appUpdate.check() } // iOS on launch and on every return; at most hourly
        // A plan OpenAI refused may be allowed now; the check is throttled, so repeated starts send at most one.
        if (app.chatGPT.state.value.account == AccountState.planNotEligible) app.scope.launch(Dispatchers.IO) { app.chatGPT.checkEligibility() }
        app.drainCoach(retryWaiting = true) // a reply cut off or left waiting while Mivu was away finishes without a tap
    }

    override fun onStop() {
        super.onStop()
        val app = application as MivuApplication
        app.screenVisible = false
        if (isChangingConfigurations) return // a rotation, not leaving the app
        // The process scope, so the check outlives an activity that is finishing.
        // Gemini Nano cannot run in the background, so on-device turns wait for the next start instead of a job.
        app.scope.launch { if (app.hasPendingWork() && !app.onDevice) app.scheduleBackgroundDrain() }
    }

    private companion object {
        const val LANGUAGE = "language"
        const val PENDING_QUICK = "pendingQuickAction"
    }
}
