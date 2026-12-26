package com.yakov103.mivu

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

/** A person sees one date order per language: "December 23" never beside "23 December" or "2026-12-23". */
class DateStyleTest {
    private fun patterns(folder: String): Map<String, String> {
        val all = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml")).getElementsByTagName("string")
        return (0 until all.length).map { all.item(it) as Element }.associate { it.getAttribute("name") to it.textContent }
            .filter { (name, value) -> "date" in name && Regex("\\bd\\b").containsMatchIn(value) && "MMM" in value }
    }

    /** What stands between the weekday, the day, the month and the year, whatever their lengths. */
    private fun style(pattern: String) = pattern.replace(Regex("E+"), "E").replace(Regex("M+"), "M").replace(Regex(",? *y+"), "").replace(" \\'de\\'", "")

    @Test fun eachLanguageHasOneStyle() {
        for ((folder, expected) in mapOf("values" to setOf("M d", "E, M d"), "values-iw" to setOf("d בM", "E, d בM"),
            "values-es" to setOf("d M", "E, d M"), "values-ru" to setOf("d M", "E, d M"))) {
            assertEquals(folder, expected, patterns(folder).values.map(::style).toSet())
        }
    }

    /** The system's own patterns follow the phone's region, so an English screen in London would mix both orders. */
    @Test fun screensTakeTheirDatesFromTheCatalog() {
        val own = File("src/main/java").walk().filter { it.extension == "kt" }.flatMap { file ->
            file.readLines().filter { Regex("getBestDateTimePattern\\([^)]*\"[^\"]*M").containsMatchIn(it) }.map { "${file.name}: ${it.trim()}" }
        }.toList()
        assertEquals(emptyList<String>(), own)
    }
}
