package com.yakov103.mivu.ui.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.R
import com.yakov103.mivu.connection.AccountState
import com.yakov103.mivu.connection.ConnectionNotice
import com.yakov103.mivu.connection.ConnectionState

object MivuLinks {
    // Android has its own policy page; /privacy is the iPhone one.
    const val PRIVACY = "https://mivuapp.com/privacy/android"
    const val USAGE = "https://chatgpt.com/settings/usage"
    const val PLAN_HELP = "https://help.openai.com/en/articles/20001542-using-your-chatgpt-plan-in-other-apps-and-sites"
    // Coach reply reports: sent in the app to the mivu-infra worker, with the mailbox as the fallback.
    const val REPORT_URL = "https://reports.mivuapp.com/"
    const val REPORT_EMAIL = "support@mivuapp.com"
    const val PLAY_STORE = "https://play.google.com/store/apps/details?id=com.yakov103.mivu"
    const val PLAY_MARKET = "market://details?id=com.yakov103.mivu"
    // The referrer lets Play's console count installs that come from shares.
    const val SHARE_URL = "$PLAY_STORE&referrer=utm_source%3Dshare"
    /** Sent with the picture of Pip's weekly letter. */
    const val SHARE_LETTER_URL = "$PLAY_STORE&referrer=utm_source%3Dletter"
    const val FEEDBACK_URL = "https://reports.mivuapp.com/feedback"
}

/**
 * Opens [url] in a Custom Tab: the system browser, as the sign-in requires. From an activity the tab joins Mivu's task,
 * so [SignInReturnActivity] can close it on return; any other context needs a task of its own.
 */
fun Context.openCustomTab(url: String) =
    CustomTabsIntent.Builder().build().apply { if (this@openCustomTab !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        .launchUrl(this, Uri.parse(url))

/** The shared wording for a ChatGPT plan that can't be used in other apps (OpenAI decides which plans can). */
internal object PlanCopy {
    const val REQUIREMENT = "Requires ChatGPT Go or higher."
    const val TITLE = "Your ChatGPT plan can’t be used in Mivu"
    const val BODY = "You’re signed in, but your ChatGPT plan can’t be used in other apps. You can keep logging meals by hand."
    const val SHORT = "Your ChatGPT plan can’t be used in other apps."
    const val ON_DEVICE = "Using on-device AI. Your ChatGPT plan can’t be used in other apps."
    const val MEAL = "Your ChatGPT plan can’t be used in other apps. Add nutrition by hand."
}

/** The plan minimum before connecting, and why a sign-in that came back without plan permission still can't analyze. */
@Composable
fun ChatGPTPlanHint(state: ConnectionState, modifier: Modifier = Modifier) {
    val missing = state.account == AccountState.planPermissionMissing
    if (state.registrationID != null && !missing) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (missing) Text(ConnectionNotice.permission.text, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(PlanCopy.REQUIREMENT, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Opens OpenAI's page on which plans work in other apps. */
@Composable
fun PlanLearnMore(modifier: Modifier = Modifier) {
    val uri = LocalUriHandler.current
    TextButton({ uri.openUri(MivuLinks.PLAN_HELP) }, modifier.heightIn(min = 48.dp).semantics { contentDescription = "Learn more about ChatGPT plans in other apps" },
        contentPadding = PaddingValues(horizontal = 4.dp)) {
        Text("Learn more", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}

enum class ConnectStyle { Filled, Outlined, Link }

/** iOS `ChatGPTConnectButton`: the one way to start a ChatGPT connection, sharing consent first, then sign-in. */
@Composable
fun ChatGPTConnectButton(
    state: ConnectionState,
    onAgree: () -> Unit,
    onConnect: () -> Unit,
    title: String = state.buttonTitle,
    style: ConnectStyle = ConnectStyle.Filled,
) {
    // Missing plan permission names its own action wherever the button sits.
    val title = if (state.account == AccountState.planPermissionMissing) state.buttonTitle else title
    var askConsent by rememberSaveable { mutableStateOf(false) }
    val onClick = { if (state.consented) onConnect() else askConsent = true }
    val enabled = !state.isConnecting && !state.isDisconnecting
    val modifier = Modifier.heightIn(min = 48.dp).testTag("connectChatGPT")
    when (style) {
        ConnectStyle.Filled -> Button(onClick, modifier.fillMaxWidth(), enabled) { Text(title) }
        ConnectStyle.Outlined -> OutlinedButton(onClick, modifier.fillMaxWidth(), enabled,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)) { Text(title) }
        // An inline link, as the action in Pip's Coach bubble.
        ConnectStyle.Link -> TextButton(onClick, modifier, enabled, contentPadding = PaddingValues(horizontal = 4.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
    if (askConsent) OpenAIConsent(onAgree = { askConsent = false; onAgree(); onConnect() }, onDismiss = { askConsent = false })
}

/** iOS `openAIConsent` (App Review 5.1.2(i)): names OpenAI and the data before anything is shared with it. */
@Composable
private fun OpenAIConsent(onAgree: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ic_shield), contentDescription = null) },
        title = { Text("Share with OpenAI?") },
        // The iOS USDA sentence is dropped until Android has a nutrition source.
        text = {
            Text("To estimate nutrition and answer Coach, Mivu sends OpenAI, through your ChatGPT account, what you record: meals, " +
                "photos, messages, weights, workouts, goals and profile details, including the diet and health conditions you choose. Your diary stays on this phone, and you can " +
                "disconnect any time in Settings.")
        },
        confirmButton = { TextButton(onAgree, Modifier.heightIn(min = 48.dp)) { Text("Agree and Continue") } },
        dismissButton = { TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text("Not Now") } },
    )
}
