package com.yakov103.mivu.update

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.install.model.UpdateAvailability
import com.google.android.play.core.ktx.requestAppUpdateInfo
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val DAY = 86_400_000L

/** True when [version] comes before [other], comparing "1.9" and "1.10" by number, as iOS's numeric compare. */
internal fun isOlder(version: String, other: String): Boolean {
    val (a, b) = listOf(version, other).map { v -> v.split('.').map { part -> part.takeWhile(Char::isDigit).toIntOrNull() ?: 0 } }
    for (i in 0 until maxOf(a.size, b.size)) (a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }).let { if (it != 0) return it < 0 }
    return false
}

/**
 * iOS `AppUpdate`: a newer version on Google Play for the update card and the Settings row, and the website's emergency
 * minimum. Neither request carries anything about the person.
 *
 * [store] returns the newer version's code and how many days Play has offered it, or null when there is none; [config]
 * returns the website's file. Both throw on any failure, which changes nothing: the last minimum stays, so a broken
 * website never blocks and an offline phone stays blocked.
 */
class AppUpdate(
    private val prefs: SharedPreferences,
    private val version: String,
    private val store: suspend () -> StoreVersion?,
    private val config: suspend () -> String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    data class StoreVersion(val code: Int, val days: Int)

    private val _available = MutableStateFlow<Int?>(null)
    /** Only once Play has offered it for 7 days, so a staged rollout reaches people before the nudge does. */
    val available: StateFlow<Int?> = _available
    private val _blocked = MutableStateFlow(blockedBy(prefs.getString(MINIMUM, null)))
    val blocked: StateFlow<Boolean> = _blocked
    private var lastCheck: Long? = null

    private fun blockedBy(minimum: String?) = minimum != null && isOlder(version, minimum)

    suspend fun check() = coroutineScope {
        // A blocked person checks every time, so a lowered minimum frees them on their next return.
        val at = now()
        if (!_blocked.value && lastCheck?.let { at - it < 3_600_000 } == true) return@coroutineScope
        lastCheck = at
        val newer = async { attempt(store) }
        attempt { JSONObject(config()) }?.onSuccess { file ->
            // Not "android": the live file already holds "1.0.0" there, which would lock out every 0.x version.
            val minimum = file.opt("androidMinimum") as? String
            prefs.edit { putString(MINIMUM, minimum) }
            _blocked.value = blockedBy(minimum)
        }
        newer.await()?.onSuccess { found -> _available.value = found?.takeIf { it.days >= 7 }?.code }
        Unit
    }

    private suspend fun <T> attempt(step: suspend () -> T): Result<T>? =
        try { Result.success(step()) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    /** Once per version, then once more a week after the first dismissal. */
    fun showsCard(): Boolean {
        val code = _available.value ?: return false
        if (prefs.getInt(CARD, 0) != code) return true
        return prefs.getInt(DISMISSALS, 0) == 1 && now() - prefs.getLong(DISMISSED_AT, 0) >= 7 * DAY
    }

    fun dismissCard() {
        val code = _available.value ?: return
        val count = if (prefs.getInt(CARD, 0) == code) prefs.getInt(DISMISSALS, 0) else 0
        prefs.edit { putInt(CARD, code); putInt(DISMISSALS, count + 1); putLong(DISMISSED_AT, now()) }
    }

    companion object {
        private const val MINIMUM = "appMinimumVersion"
        private const val CARD = "updateCardVersion"
        private const val DISMISSALS = "updateCardDismissals"
        private const val DISMISSED_AT = "updateCardDismissedAt"
        const val CONFIG_URL = "https://mivuapp.com/app-config.json"

        /** What Google Play offers this phone; it throws for a copy that Play did not install. */
        suspend fun playStore(context: Context): StoreVersion? {
            val info = AppUpdateManagerFactory.create(context).requestAppUpdateInfo()
            if (info.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE) return null
            return StoreVersion(info.availableVersionCode(), info.clientVersionStalenessDays() ?: 0)
        }

        suspend fun website(url: String = CONFIG_URL): String = withContext(Dispatchers.IO) {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 15_000
                connection.readTimeout = 15_000
                connection.useCaches = false
                if (connection.responseCode != 200) throw IOException("status ${connection.responseCode}")
                connection.inputStream.use { it.readBytes() }.decodeToString()
            } finally { connection.disconnect() }
        }
    }
}

/** iOS `WhatsNew`: bundled highlights, shown once by Pip to people who updated into a feature release. */
class WhatsNew(private val prefs: SharedPreferences, val version: String, private val notes: Map<String, List<Int>> = NOTES) {
    private val _pending = MutableStateFlow<List<Int>?>(null)
    val pending: StateFlow<List<Int>?> = _pending

    /** A first run records the version silently, so new installs never see notes for the version they installed. */
    fun recordLaunch() {
        val previous = prefs.getString(LAST_RUN, null)
        prefs.edit {
            if (previous != null && isOlder(previous, version) && version in notes) putString(UNSEEN, version)
            putString(LAST_RUN, version)
        }
        _pending.value = notes[version].takeIf { prefs.getString(UNSEEN, null) == version }
    }

    fun markSeen() {
        prefs.edit { remove(UNSEEN) }
        _pending.value = null
    }

    companion object {
        /** Add one entry per feature release, at most three short lines of string resources. Fix-only versions get none. */
        val NOTES: Map<String, List<Int>> = emptyMap()
        private const val LAST_RUN = "lastRunVersion"
        private const val UNSEEN = "whatsNewVersion"
    }
}
