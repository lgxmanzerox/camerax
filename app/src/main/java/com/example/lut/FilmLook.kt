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
    fun isDefault(): Boolean =
        hueDeg.all { kotlin.math.abs(it) < 0.01f } &&
            satMult.all { kotlin.math.abs(it - 1f) < 0.005f } &&
            lumShift.all { kotlin.math.abs(it) < 0.005f }

    fun serialize(): String =
        (hueDeg.toList() + satMult.toList() + lumShift.toList())
            .joinToString(",") { "%.4f".format(java.util.Locale.US, it) }

    companion object {
        fun deserialize(raw: String): HueBandShifts {
            if (raw.isBlank()) return HueBandShifts()
            val parts = raw.split(",").mapNotNull { it.trim().toFloatOrNull() }
            if (parts.size < 18) return HueBandShifts()
            return HueBandShifts(
                hueDeg = FloatArray(6) { parts[it].coerceIn(-40f, 40f) },
                satMult = FloatArray(6) { parts[6 + it].coerceIn(0f, 2f) },
                lumShift = FloatArray(6) { parts[12 + it].coerceIn(-0.4f, 0.4f) }
            )
        }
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
 * Shader-fast uniforms update at 60fps; baked LUT fields (temp, tint, vibrance,
 * colorChromeBlue, shoulderRoll, split toning, 6-band HSL) smoothly regenerate the 3D LUT strip
 * so live camera preview, photo capture, gallery studio, and exported .cube match identically.
 */
data class RecipeAdjustments(
    val intensity: Float = 1f,          // 0..1 blend strength
    val exposureEv: Float = 0f,         // -2..+2
    val contrast: Float = 0f,           // -1..+1
    val highlights: Float = 0f,         // -1..+1
    val shadows: Float = 0f,            // -1..+1
    val saturation: Float = 0f,         // -1..+1 (additive offset)
    val colorChrome: Float = 0f,        // 0..1 extra depth
    val wbRedShift: Float = 0f,         // -1..+1
    val wbBlueShift: Float = 0f,        // -1..+1
    val fade: Float = 0f,               // 0..0.4
    val grainIntensity: Float = 0f,     // -1..+1 offset
    val grainSize: Float = 0.5f,        // 0..1
    val halation: Float = 0f,           // 0..1
    // Pro grading parameters (baked into 3D LUT & .cube export)
    val temperature: Float = 0f,        // -1..+1 cool..warm
    val tint: Float = 0f,               // -1..+1 green..magenta
    val vibrance: Float = 0f,           // -1..+1
    val colorChromeBlue: Float = 0f,    // 0..1
    val shoulderRoll: Float = 0f,       // 0..0.4 extra highlight roll-off
    val shadowHue: Float = 210f,        // 0..360
    val shadowSat: Float = 0f,          // 0..1
    val highlightHue: Float = 40f,      // 0..360
    val highlightSat: Float = 0f,       // 0..1
    val hueBands: HueBandShifts = HueBandShifts()
) {
    val hasBakedColorEdits: Boolean
        get() = temperature != 0f || tint != 0f || vibrance != 0f ||
            colorChromeBlue != 0f || shoulderRoll != 0f ||
            shadowSat > 0.001f || highlightSat > 0.001f ||
            !hueBands.isDefault()

    val isDefault: Boolean
        get() = intensity == 1f && exposureEv == 0f && contrast == 0f &&
            highlights == 0f && shadows == 0f && saturation == 0f &&
            colorChrome == 0f && wbRedShift == 0f && wbBlueShift == 0f &&
            fade == 0f && grainIntensity == 0f && halation == 0f &&
            !hasBakedColorEdits

    fun activeEditCount(): Int {
        var c = 0
        if (kotlin.math.abs(intensity - 1f) > 0.005f) c++
        if (kotlin.math.abs(exposureEv) > 0.01f) c++
        if (kotlin.math.abs(contrast) > 0.01f) c++
        if (kotlin.math.abs(highlights) > 0.01f) c++
        if (kotlin.math.abs(shadows) > 0.01f) c++
        if (fade > 0.005f) c++
        if (kotlin.math.abs(shoulderRoll) > 0.005f) c++
        if (kotlin.math.abs(temperature) > 0.01f) c++
        if (kotlin.math.abs(tint) > 0.01f) c++
        if (kotlin.math.abs(saturation) > 0.01f) c++
        if (kotlin.math.abs(vibrance) > 0.01f) c++
        if (colorChrome > 0.005f) c++
        if (colorChromeBlue > 0.005f) c++
        if (kotlin.math.abs(wbRedShift) > 0.01f || kotlin.math.abs(wbBlueShift) > 0.01f) c++
        if (shadowSat > 0.005f) c++
        if (highlightSat > 0.005f) c++
        if (!hueBands.isDefault()) c++
        if (kotlin.math.abs(grainIntensity) > 0.01f) c++
        if (halation > 0.005f) c++
        return c
    }

    /** Fingerprint of only the parameters that require regenerating the 3D LUT strip. */
    fun bakedSignature(): Int {
        var r = temperature.hashCode()
        r = 31 * r + tint.hashCode()
        r = 31 * r + vibrance.hashCode()
        r = 31 * r + colorChromeBlue.hashCode()
        r = 31 * r + shoulderRoll.hashCode()
        r = 31 * r + shadowHue.hashCode()
        r = 31 * r + shadowSat.hashCode()
        r = 31 * r + highlightHue.hashCode()
        r = 31 * r + highlightSat.hashCode()
        r = 31 * r + hueBands.hashCode()
        return r
    }
}

/**
 * Converts a split-tone (hue 0..360, sat 0..1) into a luma-neutral RGB offset triple.
 */
fun splitToneToRgbOffsets(hueDeg: Float, sat: Float, maxStrength: Float = 0.085f): FloatArray {
    if (sat <= 0.001f) return floatArrayOf(0f, 0f, 0f)
    val h = ((hueDeg % 360f) + 360f) % 360f
    val x = 1f - kotlin.math.abs(((h / 60f) % 2f) - 1f)
    val r: Float
    val g: Float
    val b: Float
    when {
        h < 60f -> { r = 1f; g = x; b = 0f }
        h < 120f -> { r = x; g = 1f; b = 0f }
        h < 180f -> { r = 0f; g = 1f; b = x }
        h < 240f -> { r = 0f; g = x; b = 1f }
        h < 300f -> { r = x; g = 0f; b = 1f }
        else -> { r = 1f; g = 0f; b = x }
    }
    val luma = 0.299f * r + 0.587f * g + 0.114f * b
    val k = sat.coerceIn(0f, 1f) * maxStrength
    return floatArrayOf((r - luma) * k, (g - luma) * k, (b - luma) * k)
}
