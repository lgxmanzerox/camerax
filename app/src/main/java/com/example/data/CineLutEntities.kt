package com.example.data

import androidx.compose.ui.graphics.Color
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.lut.FilmLook
import com.example.lut.HueBandShifts
import com.example.lut.LookCategory
import com.example.lut.LutCatalog
import com.example.lut.RecipeAdjustments

@Entity(tableName = "filter_lists")
data class FilterListEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorHex: Long = 0xFFFFA01CL,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "film_recipes")
data class FilmRecipeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val baseLookId: String,
    val intensity: Float,
    val exposureEv: Float,
    val contrast: Float,
    val highlights: Float,
    val shadows: Float,
    val saturation: Float,
    val colorChrome: Float,
    val wbRedShift: Float,
    val wbBlueShift: Float,
    val fade: Float,
    val grainIntensity: Float,
    val grainSize: Float,
    val halation: Float,
    val createdAt: Long = System.currentTimeMillis(),
    // Pro grading fields added in DB v2 (all defaulted safely for existing rows)
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val vibrance: Float = 0f,
    val colorChromeBlue: Float = 0f,
    val shoulderRoll: Float = 0f,
    val shadowHue: Float = 210f,
    val shadowSat: Float = 0f,
    val highlightHue: Float = 40f,
    val highlightSat: Float = 0f,
    val hslSerialized: String = "",
    // Custom list organization added in DB v3
    val listId: Long? = null
) {
    fun toAdjustments() = RecipeAdjustments(
        intensity = intensity,
        exposureEv = exposureEv,
        contrast = contrast,
        highlights = highlights,
        shadows = shadows,
        saturation = saturation,
        colorChrome = colorChrome,
        wbRedShift = wbRedShift,
        wbBlueShift = wbBlueShift,
        fade = fade,
        grainIntensity = grainIntensity,
        grainSize = grainSize,
        halation = halation,
        temperature = temperature,
        tint = tint,
        vibrance = vibrance,
        colorChromeBlue = colorChromeBlue,
        shoulderRoll = shoulderRoll,
        shadowHue = shadowHue,
        shadowSat = shadowSat,
        highlightHue = highlightHue,
        highlightSat = highlightSat,
        hueBands = HueBandShifts.deserialize(hslSerialized)
    )

    fun toFilmLook(importedCubes: List<FilmLook>): FilmLook {
        val base = importedCubes.find { it.id == baseLookId }
            ?: LutCatalog.findById(baseLookId)
            ?: LutCatalog.neutralLook
        val short = name.trim().take(3).uppercase().ifEmpty { "REC" }
        return base.copy(
            id = "recipe_$id",
            name = name,
            shortCode = short,
            descriptionAr = if (base.isCustomCube) "وصفة مبنية على ${base.name}" else "وصفة مخصصة",
            category = LookCategory.USER_RECIPE,
            badgeColor = Color(0xFFFFA01C),
            isCustomCube = base.isCustomCube,
            cubeDbId = null,
            cubeFilePath = base.cubeFilePath,
            recipeDbId = id,
            baseLookId = base.id,
            listId = listId
        )
    }
}

@Entity(tableName = "imported_luts")
data class ImportedLutEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val shortCode: String,
    val filePath: String,
    val cubeSize: Int,
    val createdAt: Long = System.currentTimeMillis(),
    // Custom list organization added in DB v3
    val listId: Long? = null
) {
    fun toFilmLook() = FilmLook(
        id = "cube_$id",
        name = name,
        shortCode = shortCode,
        descriptionAr = "ملف 3D LUT (${cubeSize}×${cubeSize}×${cubeSize})",
        category = LookCategory.CUSTOM_CUBE,
        badgeColor = Color(0xFFA78BFA),
        isCustomCube = true,
        cubeDbId = id,
        cubeFilePath = filePath,
        listId = listId
    )
}
