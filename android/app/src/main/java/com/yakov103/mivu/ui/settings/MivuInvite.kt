package com.yakov103.mivu.ui.settings

import android.content.Intent
import android.net.Uri

/** The "Share Mivu" invite (iOS `MivuInvite`): one string, so Copy and apps that drop a separate message still get both. */
object MivuInvite {
    const val TEXT = "I've been logging my meals with Mivu: just snap a photo and it does the counting. Try it: ${MivuLinks.SHARE_URL}"

    fun intent(): Intent = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, TEXT), "Share Mivu")
}

/** Rate Mivu: the Play Store app's listing, or its web page when no store app answers. */
fun rateMivu(start: (Intent) -> Boolean) =
    start(Intent(Intent.ACTION_VIEW, Uri.parse(MivuLinks.PLAY_MARKET))) || start(Intent(Intent.ACTION_VIEW, Uri.parse(MivuLinks.PLAY_STORE)))
