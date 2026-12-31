package com.example.lut

import androidx.compose.ui.graphics.Color

enum class LookCategory(val labelAr: String, val labelShort: String) {
    ALL("الكل", "ALL"),
    FUJI_COLOR("Fuji ألوان", "FUJI"),
    FUJI_BW("Fuji B&W", "B&W"),
    CINEMA("سينما", "CINE"),
    CUSTOM_CUBE(".cube", "LUT"),
    USER_RECIPE("وصفاتي", "REC")
}

/**
 * 6-band selective HSL shift modeled after photographic film dye responses.
 * Each float array has 6 entries corresponding to: [Red, Yellow, Green, Cyan, Blue, Magenta].
 */
data class HueBandShifts(
    val hueDeg: FloatArray = FloatArray(6),   // -40..+40 deg
    val satMult: FloatArray = FloatArray(6) { 1f }, // 0..2
    val lumShift: FloatArray = FloatArray(6)  // -0.4..+0.4
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HueBandShifts) return false
        return hueDeg.contentEquals(other.hueDeg) &&
            satMult.contentEquals(other.satMult) &&
            lumShift.contentEquals(other.lumShift)
    }

    override fun hashCode(): Int {
        var r = hueDeg.contentHashCode()
        r = 31 * r + satMult.contentHashCode()
        r = 31 * r + lumShift.contentHashCode()
        return r
    }
}

/**
 * Complete photographic film simulation / 3D LUT profile.
 */
data class FilmLook(
    val id: String,
    val name: String,
    val shortCode: String,
    val descriptionAr: String,
    val category: LookCategory,
    val badgeColor: Color = Color(0xFFFFA01C),
    // Core tonal curve
    val exposureEv: Float = 0f,
    val contrast: Float = 0f,      // -1..+1
    val highlights: Float = 0f,    // -1..+1
    val shadows: Float = 0f,       // -1..+1
    val fade: Float = 0f,          // 0..0.4 (black lift)
    val shoulderRoll: Float = 0.08f, // soft film highlight roll-off
    // Color character
    val saturation: Float = 1f,    // 0..2
    val vibrance: Float = 0f,      // -1..+1
    val colorChrome: Float = 0f,   // 0..1 deepens highly saturated colors
    val colorChromeBlue: Float = 0f, // 0..1 deepens blues/skies
    val wbRedShift: Float = 0f,    // -1..+1
    val wbBlueShift: Float = 0f,   // -1..+1
    val temperature: Float = 0f,   // -1..+1 warm/cool
    val tint: Float = 0f,          // -1..+1 green/magenta
    // Split toning (dye casts)
    val highlightTintR: Float = 0f,
    val highlightTintG: Float = 0f,
    val highlightTintB: Float = 0f,
    val shadowTintR: Float = 0f,
    val shadowTintG: Float = 0f,
    val shadowTintB: Float = 0f,
    // 6-band dye matrix
    val hueBands: HueBandShifts = HueBandShifts(),
    // Monochrome / optical filter weights
    val isMonochrome: Boolean = false,
    val bwWeightR: Float = 0.299f,
    val bwWeightG: Float = 0.587f,
    val bwWeightB: Float = 0.114f,
    val sepiaAmount: Float = 0f,
    // Micro texture defaults
    val grainIntensity: Float = 0f, // 0..1
    val grainSize: Float = 0.45f,   // 0..1
    val halation: Float = 0f,       // 0..1
    // External .cube reference
    val isCustomCube: Boolean = false,
    val cubeFilePath: String? = null,
    // User recipe reference
    val recipeDbId: Long? = null,
    val baseLookId: String? = null
)

/**
 * Real-time adjustable parameters layered on top of the active FilmLook.
 */
data class RecipeAdjustments(
    val intensity: Float = 1f,       // 0..1 blend strength
    val exposureEv: Float = 0f,      // -2..+2
    val contrast: Float = 0f,        // -1..+1
    val highlights: Float = 0f,      // -1..+1
    val shadows: Float = 0f,         // -1..+1
    val saturation: Float = 0f,      // -1..+1 (additive offset)
    val colorChrome: Float = 0f,     // 0..1 extra depth
    val wbRedShift: Float = 0f,      // -1..+1
    val wbBlueShift: Float = 0f,     // -1..+1
    val fade: Float = 0f,            // 0..0.4
    val grainIntensity: Float = 0f,  // -1..+1 offset
    val grainSize: Float = 0.5f,     // 0..1
    val halation: Float = 0f         // 0..1
) {
    val isDefault: Boolean
        get() = intensity == 1f && exposureEv == 0f && contrast == 0f &&
            highlights == 0f && shadows == 0f && saturation == 0f &&
            colorChrome == 0f && wbRedShift == 0f && wbBlueShift == 0f &&
            fade == 0f && grainIntensity == 0f && halation == 0f
}
