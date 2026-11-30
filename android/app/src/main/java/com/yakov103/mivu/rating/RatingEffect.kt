package com.yakov103.mivu.rating

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import com.google.android.play.core.review.ReviewManagerFactory
import com.yakov103.mivu.SampleMode
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.loggedDayCount
import com.yakov103.mivu.ui.Route
import com.yakov103.mivu.ui.coach.CoachViewModel
import com.yakov103.mivu.ui.today.TodayViewModel
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext

/** Google Play In-App Review: the one call tests never make. Play decides whether the sheet shows, and any failure is silent. */
object PlayReview {
    fun request(activity: Activity) {
        val manager = ReviewManagerFactory.create(activity)
        manager.requestReviewFlow().addOnSuccessListener { info -> manager.launchReviewFlow(activity, info) }
    }
}

/**
 * A save is the happy moment (iOS `considerRating`): wait past Pip's reaction, and skip, without recording, when anything
 * else is going on: the app is not in front, no dialog or sheet may hold the window, Coach is sending or replying, or
 * neither Today nor Coach shows. Sample mode never asks.
 */
@Composable
internal fun RatingEffect(
    repository: DiaryRepository, profileID: UUID, navController: NavController, host: Activity, today: TodayViewModel,
    coach: CoachViewModel, requestReview: (Activity) -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(profileID) {
        if (SampleMode.enabled) return@LaunchedEffect
        val version = host.packageManager.getPackageInfo(host.packageName, 0).versionName.orEmpty()
        merge(today.saves, coach.saves).collectLatest {
            delay(1_000)
            val showing = navController.currentBackStackEntry?.destination
            val onTab = showing?.hasRoute(Route.Today::class) == true || showing?.hasRoute(Route.Coach::class) == true
            // A Compose dialog or bottom sheet is its own window, so the activity's loses focus while one is open.
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || !host.hasWindowFocus() || !onTab ||
                coach.sending.value || coach.activity.value != null) return@collectLatest
            val days = runCatching { withContext(Dispatchers.IO) { repository.database(profileID).loggedDayCount() } }.getOrNull() ?: return@collectLatest
            val store = RatingStore(repository.preferences)
            val now = Instant.now()
            if (RatingRule.shouldAsk(days, version, store.last(), now)) {
                store.record(RatingAsk(version, now, days))
                requestReview(host)
            }
        }
    }
}
