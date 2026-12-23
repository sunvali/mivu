package com.yakov103.mivu.ui.settings

import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import com.yakov103.mivu.R

/** The "Share Mivu" invite (iOS `MivuInvite`): one string, so Copy and apps that drop a separate message still get both. */
object MivuInvite {
    fun text(resources: Resources) = "${resources.getString(R.string.settings_invite)} ${MivuLinks.SHARE_URL}"

    fun intent(resources: Resources): Intent = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text(resources)),
        resources.getString(R.string.settings_share))
}

/** Rate Mivu: the Play Store app's listing, or its web page when no store app answers. */
fun rateMivu(start: (Intent) -> Boolean) =
    start(Intent(Intent.ACTION_VIEW, Uri.parse(MivuLinks.PLAY_MARKET))) || start(Intent(Intent.ACTION_VIEW, Uri.parse(MivuLinks.PLAY_STORE)))
