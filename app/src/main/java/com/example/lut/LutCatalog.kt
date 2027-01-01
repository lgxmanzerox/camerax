package com.example.lut

import androidx.compose.ui.graphics.Color

/**
 * Provides only the clean Rec.709 neutral pass-through baseline ("Original").
 * All creative looks are either imported as .cube 3D LUT files or built by the user
 * inside the Recipe Studio, and organized into custom lists.
 */
object LutCatalog {

    const val ORIGINAL_ID = "neutral_original"

    val neutralLook: FilmLook = FilmLook(
        id = ORIGINAL_ID,
        name = "أصلي (محايد)",
        shortCode = "ORG",
        descriptionAr = "ألوان الكاميرا الأصلية بدون أي فلتر — أساس بناء الوصفات",
        category = LookCategory.NEUTRAL,
        badgeColor = Color(0xFF94A3B8),
        contrast = 0f,
        saturation = 1f,
        shoulderRoll = 0f
    )

    val allBuiltInLooks: List<FilmLook> = emptyList()

    val defaultLook: FilmLook = neutralLook

    fun findById(id: String): FilmLook? =
        if (id == ORIGINAL_ID || id == "cine_rec709") neutralLook else null
}
