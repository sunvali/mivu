package com.yakov103.mivu.rating

import java.time.Duration
import java.time.Instant

/** The last time Mivu asked for a rating: the app version, when, and how many days were logged then. */
data class RatingAsk(val version: String, val at: Instant, val loggedDays: Int)

/**
 * When a saved meal may ask for a Play rating (iOS `RatingPrompt`). Google decides whether the sheet shows, and Play's
 * policy rules out asking about mood first or offering anything for a rating.
 */
object RatingRule {
    /** First after 3 logged days; then once per version, 30 days or 7 more logged days after the last ask. */
    fun shouldAsk(loggedDays: Int, version: String, last: RatingAsk?, now: Instant): Boolean {
        if (loggedDays < 3) return false
        if (last == null) return true
        if (last.version == version) return false
        return Duration.between(last.at, now) >= Duration.ofDays(30) || loggedDays - last.loggedDays >= 7
    }
}

/** Keeps the last ask on this phone. */
class RatingStore(private val prefs: android.content.SharedPreferences) {
    fun last(): RatingAsk? = prefs.getString("ratingAskedVersion", null)?.let {
        RatingAsk(it, Instant.ofEpochMilli(prefs.getLong("ratingAskedAt", 0)), prefs.getInt("ratingAskedLoggedDays", 0))
    }

    fun record(ask: RatingAsk) = prefs.edit().putString("ratingAskedVersion", ask.version).putLong("ratingAskedAt", ask.at.toEpochMilli())
        .putInt("ratingAskedLoggedDays", ask.loggedDays).apply()
}
