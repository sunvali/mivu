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
    "medium" -> R.string.unit_medium
    "tbsp" -> R.string.unit_tbsp
    "tsp" -> R.string.unit_tsp
    "kg" -> R.string.unit_kg
    "lb" -> R.string.unit_lb
    else -> null
}?.let(::getString) ?: unit
