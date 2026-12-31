package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.lut.FilmLook
import com.example.lut.LookCategory
import com.example.lut.LutCatalog
import com.example.lut.RecipeAdjustments
import androidx.compose.ui.graphics.Color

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
    val createdAt: Long = System.currentTimeMillis()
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
        halation = halation
    )

    fun toFilmLook(importedCubes: List<FilmLook>): FilmLook {
        val base = LutCatalog.findById(baseLookId)
            ?: importedCubes.find { it.id == baseLookId }
            ?: LutCatalog.defaultLook
        val short = name.trim().take(3).uppercase().ifEmpty { "REC" }
        return base.copy(
            id = "recipe_$id",
            name = name,
            shortCode = short,
            descriptionAr = "وصفة مخصصة مبنية على ${base.name}",
            category = LookCategory.USER_RECIPE,
            badgeColor = Color(0xFFFFA01C),
            recipeDbId = id,
            baseLookId = base.id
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
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toFilmLook() = FilmLook(
        id = "cube_$id",
        name = name,
        shortCode = shortCode,
        descriptionAr = "ملف 3D LUT خارجي (${cubeSize}×${cubeSize}×${cubeSize})",
        category = LookCategory.CUSTOM_CUBE,
        badgeColor = Color(0xFFA78BFA),
        isCustomCube = true,
        cubeFilePath = filePath
    )
}
