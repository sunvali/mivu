package com.yakov103.mivu.connection

import com.yakov103.mivu.analysis.AvailableModel
import kotlinx.serialization.Serializable

// Port of ios/Mivu/Connection/ModelChoice.swift, without the default family iOS reads from its update config.

/** The model someone picked. A family follows that family's newer versions; null pins this exact model. */
@Serializable
data class ModelChoice(
    val slug: String,
    val family: String? = null,
    /** The upgrade they undid: they stay put until a version newer than it appears. */
    val declinedSlug: String? = null,
)

/** A model change shown once in Coach; it is never saved to the diary. [undoSlug] is null when there is nothing to undo. */
data class ModelNotice(val kind: Kind, val from: String, val to: String, val undoSlug: String?) {
    enum class Kind { Changed, Upgraded, Reanswering }
}

object ModelFamily {
    private val shape = Regex("""(?i)gpt-?(\d+(?:\.\d+)*)\s+(.+)""")

    /** "GPT‑6.2 Sol" → ("sol", [6, 2]). Any other shape, a bare "GPT-6.2" too, returns null. */
    fun parse(displayName: String): Pair<String, List<Int>>? {
        val match = shape.matchEntire(displayName.replace('‑', '-').trim()) ?: return null
        return match.groupValues[2].lowercase() to match.groupValues[1].split(".").mapNotNull { it.toIntOrNull() }
    }

    data class Resolution(val slug: String, val choice: ModelChoice?, val upgradedFrom: String? = null)

    /** Which listed model to use. Only listed models are ever returned, so every plan keeps working. */
    fun resolve(catalog: List<AvailableModel>, remembered: ModelChoice?): Resolution {
        val first = catalog.firstOrNull() ?: return Resolution("", remembered)
        val listed = catalog.any { it.slug == remembered?.slug }
        // An exact pin holds while it is listed.
        if (remembered?.family == null) return if (listed) Resolution(remembered!!.slug, remembered) else Resolution(first.slug, null)
        val latest = newest(remembered.family, catalog) ?: return Resolution(first.slug, null)
        if (latest.slug == remembered.slug || (latest.slug == remembered.declinedSlug && listed)) return Resolution(remembered.slug, remembered)
        // A retired version moves within its family without a note; there is nothing to undo to.
        return Resolution(latest.slug, ModelChoice(latest.slug, remembered.family), remembered.slug.takeIf { listed })
    }

    /** The listed model someone named in chat: a slug, a full name, or a family word for its newest version. */
    fun match(asked: String, catalog: List<AvailableModel>): AvailableModel? {
        val key = asked.replace('‑', '-').trim().lowercase()
        catalog.firstOrNull { it.slug.lowercase() == key || it.displayName.replace('‑', '-').lowercase() == key }?.let { return it }
        parse(key)?.let { wanted -> return catalog.firstOrNull { parse(it.displayName) == wanted } }
        return newest(key, catalog)
    }

    /** The highest version listed in a family. */
    private fun newest(family: String, catalog: List<AvailableModel>): AvailableModel? =
        catalog.mapNotNull { model -> parse(model.displayName)?.takeIf { it.first == family }?.let { model to it.second } }
            .maxWithOrNull { a, b -> compareVersions(a.second, b.second) }?.first

    private fun compareVersions(a: List<Int>, b: List<Int>): Int {
        for (i in 0 until minOf(a.size, b.size)) if (a[i] != b[i]) return a[i].compareTo(b[i])
        return a.size.compareTo(b.size)
    }
}
