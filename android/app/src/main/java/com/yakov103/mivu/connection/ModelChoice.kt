package com.yakov103.mivu.connection

import com.yakov103.mivu.analysis.AvailableModel

// Port of the model-naming half of ios/Mivu/Connection/ModelChoice.swift (ModelFamily.parse, match, newest).

object ModelFamily {
    private val shape = Regex("""(?i)gpt-?(\d+(?:\.\d+)*)\s+(.+)""")

    /** "GPT‑6.2 Sol" → ("sol", [6, 2]). Any other shape, a bare "GPT-6.2" too, returns null. */
    fun parse(displayName: String): Pair<String, List<Int>>? {
        val match = shape.matchEntire(displayName.replace('‑', '-').trim()) ?: return null
        return match.groupValues[2].lowercase() to match.groupValues[1].split(".").mapNotNull { it.toIntOrNull() }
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
