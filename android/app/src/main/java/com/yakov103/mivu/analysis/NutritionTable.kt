package com.yakov103.mivu.analysis

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File
import kotlin.math.abs

/** Read-only USDA FNDDS table bundled for on-device estimates; built by scripts/nutrition/build_fndds.py. Ports ios NutritionTable.swift. */
class NutritionTable(private val file: File) : FoodTable {
    data class Food(val code: Int, val description: String, val kcal: Double, val carbs: Double, val protein: Double, val fat: Double)

    private val database by lazy { SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY) }

    private class Entry(val food: Food, val parts: List<Set<String>>) { val words = parts.flatten().toSet() }

    // shortcut: the whole foods table (~7k rows) is ranked in memory and FTS5 is skipped (it may be missing on Android SQLite); index it if the table grows 10x.
    private val entries by lazy {
        database.rawQuery("select code, description, kcal, carbs, protein, fat from foods order by code", null).use {
            buildList {
                while (it.moveToNext()) {
                    val food = Food(it.getInt(0), it.getString(1), it.getDouble(2), it.getDouble(3), it.getDouble(4), it.getDouble(5))
                    add(Entry(food, food.description.split(',').map(::stems)))
                }
            }
        }
    }

    /** Foods sharing a word with the phrase, so plain foods ("Apple, raw") beat dishes that mention them ("Pie, apple"). */
    override fun search(phrase: String) = search(phrase, 5)

    fun search(phrase: String, limit: Int): List<Food> {
        val terms = stems(phrase)
        if (terms.isEmpty()) return emptyList()
        val lead = terms + stems(phrase.trim().substringBefore(' '))
        // A plain food is a heading or a quality of its own ("Rice, white", "Bread, rye, toasted"); inside a longer name
        // the word means another food ("Rice milk", "Melba toast").
        fun plain(entry: Entry) = when {
            entry.parts[0].isNotEmpty() && terms.containsAll(entry.parts[0]) -> 2
            terms.size == 1 && terms in entry.parts -> 1
            else -> 0
        }
        val ranked = entries.filter { entry -> entry.words.any { it in terms } }.sortedWith(
            compareByDescending<Entry> { entry -> entry.words.count { it in terms } }.thenByDescending(::plain)
                .thenByDescending { entry -> entry.parts[0].any { it in lead } }.thenBy { it.food.description.length }.thenBy { it.food.code })
        // "Milk, NFS" is milk: offered skim and whole beside it, the model can pick either.
        ranked.firstOrNull { it.words - stems("NFS") == terms }?.let { return listOf(it.food) }
        return ranked.take(limit).map { it.food }
    }

    /**
     * Grams for one of `unit`: a portion of one that names the unit or a synonym. General "NFS" comes first, then the bare
     * unit, then a medium one, then the closest to the usual amount, so a slice of bread is not the 10 g "snack-size".
     * No default serving.
     */
    override fun portionGrams(code: Int, unit: String): Double? {
        val all = portions(code)
        val usual = all.usual()
        val synonyms = mapOf("slice" to setOf("slice", "piece"), "glass" to setOf("glass", "cup"),
            "bowl" to setOf("bowl", "cup"), "mug" to setOf("mug", "cup"), "bar" to setOf("bar", "piece"))
        val unitWords = words(unit).map(::unitWord).toSet()
        val wanted = unitWords.map { synonyms[it] ?: setOf(it) }
        // "1 cup, pieces" is a cup, not a piece.
        fun named(portion: Portion) = words(portion.head).let { head -> wanted.count { names -> names.any { it in head } } }
        // "1 piece/slice" is a slice: a whole carrot is not 5 g.
        return all.filter { it.isOne && named(it) > 0 && !(unitWords == setOf("piece") && "piece/slice" in it.description) }.maxWithOrNull(
            compareBy<Portion>(::named).thenBy { "NFS" in it.description }
                .thenBy { '(' !in it.description && wanted.flatten().containsAll(words(it.description)) }
                .thenBy { portion -> words(portion.description).any { it in setOf("medium", "regular", "standard") } }
                .thenBy { if (usual != null) -abs(it.grams - usual) else -it.description.length.toDouble() })?.grams
    }

    /**
     * Grams of one whole [food], for food people count: "two bananas" are two pieces, and the table has "1 banana", "1 fruit"
     * or "1 medium". Only for an entry headed by the food that was named or listing it as a kind ("Bread, pita"; a tostada is
     * not a taco salad), and only near the usual amount (a piece of pie is not the whole 1,200 g one).
     */
    override fun wholeGrams(food: Food, named: String): Double? {
        val name = words(named)
        val own = food.description.split(',').map(::words).filter { it.isNotEmpty() && name.containsAll(it) }.flatten() + "fruit"
        if (own.size == 1) return null
        val all = portions(food.code)
        val usual = all.usual() ?: return null
        val sizes = setOf("medium", "regular")
        return all.filter { portion ->
            val head = words(portion.head)
            portion.isOne && portion.grams <= usual * 1.5 && head.isNotEmpty() && (sizes.containsAll(head) || head.any { it in own })
        }.maxWithOrNull(compareBy<Portion> { portion -> words(portion.description).any { it in sizes } }.thenBy { -abs(it.grams - usual) })?.grams
    }

    private class Portion(val description: String, val grams: Double) {
        val isOne = description.startsWith("1 ")
        val head = description.substringBefore(',').substringBefore('(')
    }

    private fun portions(code: Int) = database.rawQuery("select description, grams from portions where code = ?", arrayOf(code.toString())).use {
        buildList { while (it.moveToNext()) add(Portion(it.getString(0), it.getDouble(1))) }
    }

    private fun List<Portion>.usual() = firstOrNull { it.description == "Quantity not specified" }?.grams

    // Search-only stem approximating iOS's porter FTS: "potatoes" meets "Potato", "berries" meets "Berry", "toast" meets "toasted". words() stays as on iOS for grounding.
    private val sibilantPlural = Regex(".*(s|x|z|ch|sh)es")
    private fun stems(text: String): Set<String> = letters.findAll(text.lowercase()).map { it.value }.filter { it.length >= 3 }.map {
        when {
            it.endsWith("ies") && it.length > 4 -> it.dropLast(3) + "y"
            it.endsWith("ie") -> it.dropLast(2) + "y" // cookie and cookies meet at "cooky"
            it.endsWith("oes") -> it.dropLast(2)
            it.matches(sibilantPlural) -> it.dropLast(2)
            else -> words(it).firstOrNull() ?: it
        }
    }.map { if (it.length > 4 && it.endsWith("ed")) it.dropLast(2) else it }.toSet() - setOf("with", "and")

    companion object {
        private val letters = Regex("\\p{L}+")

        /** Lowercased words of three or more letters with a plural "s" dropped, so "eggs" names "Boiled egg" and "glass" stays whole. */
        fun words(text: String): Set<String> = letters.findAll(text.lowercase()).map { it.value }.filter { it.length >= 3 }
            .map { if (it.endsWith("s") && !it.endsWith("ss")) it.dropLast(1) else it }.toSet()

        // shortcut: slices and pieces in the shipped languages; add a language's words when it ships.
        private val slice = Regex("""rebanad\p{L}*|lonchas?|פרוס(?:ה|ות|ת)|ломт\p{L}*|кус|кусо[кч]\p{L}*|куск(?:а|и|ов|у|ом|ами)""")
        private val piece = Regex("""piezas?|unidad(?:es)?|יחיד(?:ה|ות|ת)|חתיכ(?:ה|ות|ת)|шт|шту[кч]\p{L}*""")

        /** A lowercased unit word in English when it means a slice or a piece, so "rebanada" finds the table's "slice". */
        fun unitWord(word: String) = if (slice.matches(word)) "slice" else if (piece.matches(word)) "piece" else word

        fun bundled(context: Context): NutritionTable {
            val copy = File(context.noBackupFilesDir, "fndds.sqlite")
            val size = context.assets.openFd("fndds.sqlite").use { it.length }
            if (!copy.exists() || copy.length() != size) {
                context.assets.open("fndds.sqlite").use { input -> copy.outputStream().use { input.copyTo(it) } }
            }
            return NutritionTable(copy)
        }
    }
}
