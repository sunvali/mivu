package com.yakov103.mivu.diary

import android.content.res.Resources
import com.yakov103.mivu.R

/** iOS `shownUnit`: a stored food or weight unit in the app's language; the stored value stays as it was saved. */
fun Resources.shownUnit(unit: String): String = when (unit.lowercase()) {
    "g" -> R.string.unit_g
    "ml" -> R.string.unit_ml
    "piece" -> R.string.unit_piece
    "pieces" -> R.string.unit_pieces
    "slice" -> R.string.unit_slice
    "slices" -> R.string.unit_slices
    "cup" -> R.string.unit_cup
    "cups" -> R.string.unit_cups
    "serving" -> R.string.unit_serving
    "servings" -> R.string.unit_servings
    "bowl" -> R.string.unit_bowl
    "bowls" -> R.string.unit_bowls
    "medium" -> R.string.unit_medium
    "tbsp" -> R.string.unit_tbsp
    "tbsps" -> R.string.unit_tbsps
    "tsp" -> R.string.unit_tsp
    "tsps" -> R.string.unit_tsps
    "kg" -> R.string.unit_kg
    "lb" -> R.string.unit_lb
    else -> null
}?.let(::getString) ?: unit

/** [shownUnit] agreeing with its number, "2 יחידות" for a saved "2 piece". English shows the unit as it was saved. */
fun Resources.shownUnit(unit: String, quantity: Double): String {
    if (getString(R.string.app_language) == "en") return shownUnit(unit)
    val one = unit.lowercase().removeSuffix("s")
    val counted = one in setOf("piece", "slice", "cup", "serving", "bowl", "tbsp", "tsp")
    return shownUnit(if (!counted) unit else if (quantity > 1) one + "s" else one)
}
