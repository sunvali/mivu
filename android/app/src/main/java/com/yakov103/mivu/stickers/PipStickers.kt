package com.yakov103.mivu.stickers

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import com.yakov103.mivu.R

data class PipStickerItem(val id: String, @StringRes val accessibilityText: Int, val animated: Boolean) {
    val shareAsset: String get() = "stickers/$id." + if (animated) "gif" else "png"
}

object PipStickers {
    val all = listOf(
        Triple("hi", R.string.stickers_hi, true), Triple("thanks", R.string.stickers_thanks, false),
        Triple("love-it", R.string.stickers_love_it, false), Triple("lol", R.string.stickers_lol, false),
        Triple("ok", R.string.stickers_ok, false), Triple("oops", R.string.stickers_oops, false),
        Triple("good-night", R.string.stickers_good_night, true), Triple("yum", R.string.stickers_yum, false),
        Triple("hungry", R.string.stickers_hungry, false), Triple("hydrate", R.string.stickers_hydrate, false),
        Triple("snack", R.string.stickers_snack, false), Triple("you-got-it", R.string.stickers_you_got_it, true),
    ).map { PipStickerItem(it.first, it.second, it.third) }

    fun authority(context: Context) = "${context.packageName}.stickers"

    // https://github.com/WhatsApp/stickers/blob/main/Android/app/src/main/java/com/example/samplestickerapp/StickerPackDetailsActivity.java
    fun enableIntent(context: Context, animated: Boolean): Intent =
        Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK")
            .putExtra("sticker_pack_id", if (animated) "mivu-pip-animated" else "mivu-pip-still")
            .putExtra("sticker_pack_authority", authority(context))
            .putExtra("sticker_pack_name", if (animated) "Pip moves" else "Pip") // not shown: the pack's name in WhatsApp, as in its JSON

    fun whatsAppInstalled(context: Context): Boolean =
        listOf("com.whatsapp", "com.whatsapp.w4b").any {
            try { context.packageManager.getPackageInfo(it, 0); true } catch (_: PackageManager.NameNotFoundException) { false }
        }
}
