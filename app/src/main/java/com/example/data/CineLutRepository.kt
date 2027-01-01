package com.example.data

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.camera.StabilizationMode
import com.example.lut.CubeLutParser
import com.example.lut.LutCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

private val Context.cinePrefs by preferencesDataStore(name = "cinelut_preferences")

enum class GridMode(val labelAr: String) {
    NONE("بدون"),
    RULE_OF_THIRDS("3×3"),
    GOLDEN("ذهبي"),
    CROSSHAIR("مركز")
}

enum class AspectGuide(val label: String, val ratio: Float?) {
    FULL("FULL", null),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_4_3("4:3", 4f / 3f),
    SCOPE_239("2.39:1", 2.39f),
    SQUARE("1:1", 1f)
}

enum class PeakingColor(val labelAr: String, val rgb: FloatArray) {
    AMBER("عنبر", floatArrayOf(1f, 0.63f, 0.11f)),
    GREEN("أخضر", floatArrayOf(0.20f, 0.85f, 0.55f)),
    CYAN("سماوي", floatArrayOf(0.22f, 0.74f, 0.97f)),
    RED("أحمر", floatArrayOf(0.95f, 0.25f, 0.25f))
}

enum class ProcessingEngine(val labelAr: String, val shortLabel: String) {
    GPU("GPU (سريع)", "GPU"),
    CPU("CPU (احتياطي)", "CPU")
}

data class CameraPrefs(
    val lastLookId: String = LutCatalog.ORIGINAL_ID,
    val bakeLutOnCapture: Boolean = true,
    val processingEngine: ProcessingEngine = ProcessingEngine.GPU,
    val saveRawDng: Boolean = false,
    val recordAudio: Boolean = true,
    val showHistogram: Boolean = true,
    val showLeveler: Boolean = false,
    val focusPeaking: Boolean = false,
    val peakingColor: PeakingColor = PeakingColor.AMBER,
    val showZebras: Boolean = false,
    val showFalseColor: Boolean = false,
    val gridMode: GridMode = GridMode.RULE_OF_THIRDS,
    val aspectGuide: AspectGuide = AspectGuide.FULL,
    val stabilizationMode: StabilizationMode = StabilizationMode.AUTO
)

class CineLutRepository(
    private val context: Context,
    private val database: CineLutDatabase
) {
    private val listDao = database.filterListDao()
    private val recipeDao = database.filmRecipeDao()
    private val lutDao = database.importedLutDao()

    private object Keys {
        val LAST_LOOK_ID = stringPreferencesKey("last_look_id")
        val BAKE_LUT = booleanPreferencesKey("bake_lut")
        val PROCESSING_ENGINE = stringPreferencesKey("processing_engine")
        val SAVE_RAW = booleanPreferencesKey("save_raw")
        val RECORD_AUDIO = booleanPreferencesKey("record_audio")
        val SHOW_HISTOGRAM = booleanPreferencesKey("show_histogram")
        val SHOW_LEVELER = booleanPreferencesKey("show_leveler")
        val FOCUS_PEAKING = booleanPreferencesKey("focus_peaking")
        val PEAKING_COLOR = stringPreferencesKey("peaking_color")
        val SHOW_ZEBRAS = booleanPreferencesKey("show_zebras")
        val SHOW_FALSE_COLOR = booleanPreferencesKey("show_false_color")
        val GRID_MODE = stringPreferencesKey("grid_mode")
        val ASPECT_GUIDE = stringPreferencesKey("aspect_guide")
        val STABILIZATION_MODE = stringPreferencesKey("stabilization_mode")
    }

    val allLists: Flow<List<FilterListEntity>> = listDao.getAllLists()
    val allRecipes: Flow<List<FilmRecipeEntity>> = recipeDao.getAllRecipes()
    val allImportedLuts: Flow<List<ImportedLutEntity>> = lutDao.getAllImportedLuts()

    val prefs: Flow<CameraPrefs> = context.cinePrefs.data.map { p ->
        CameraPrefs(
            lastLookId = p[Keys.LAST_LOOK_ID] ?: LutCatalog.ORIGINAL_ID,
            bakeLutOnCapture = p[Keys.BAKE_LUT] ?: true,
            processingEngine = p[Keys.PROCESSING_ENGINE]?.let { name ->
                ProcessingEngine.entries.find { it.name == name }
            } ?: ProcessingEngine.GPU,
            saveRawDng = p[Keys.SAVE_RAW] ?: false,
            recordAudio = p[Keys.RECORD_AUDIO] ?: true,
            showHistogram = p[Keys.SHOW_HISTOGRAM] ?: true,
            showLeveler = p[Keys.SHOW_LEVELER] ?: false,
            focusPeaking = p[Keys.FOCUS_PEAKING] ?: false,
            peakingColor = p[Keys.PEAKING_COLOR]?.let { name ->
                PeakingColor.entries.find { it.name == name }
            } ?: PeakingColor.AMBER,
            showZebras = p[Keys.SHOW_ZEBRAS] ?: false,
            showFalseColor = p[Keys.SHOW_FALSE_COLOR] ?: false,
            gridMode = p[Keys.GRID_MODE]?.let { name ->
                GridMode.entries.find { it.name == name }
            } ?: GridMode.RULE_OF_THIRDS,
            aspectGuide = p[Keys.ASPECT_GUIDE]?.let { name ->
                AspectGuide.entries.find { it.name == name }
            } ?: AspectGuide.FULL,
            stabilizationMode = p[Keys.STABILIZATION_MODE]?.let { name ->
                StabilizationMode.entries.find { it.name == name }
            } ?: StabilizationMode.AUTO
        )
    }

    suspend fun saveLastLook(id: String) {
        context.cinePrefs.edit { it[Keys.LAST_LOOK_ID] = id }
    }

    suspend fun updateBakeLut(enabled: Boolean) {
        context.cinePrefs.edit { it[Keys.BAKE_LUT] = enabled }
    }

    suspend fun updateProcessingEngine(engine: ProcessingEngine) {
        context.cinePrefs.edit { it[Keys.PROCESSING_ENGINE] = engine.name }
    }

    suspend fun updateSaveRaw(enabled: Boolean) {
        context.cinePrefs.edit { it[Keys.SAVE_RAW] = enabled }
    }

    suspend fun updateRecordAudio(enabled: Boolean) {
        context.cinePrefs.edit { it[Keys.RECORD_AUDIO] = enabled }
    }

    suspend fun updateShowHistogram(enabled: Boolean) {
        context.cinePrefs.edit { it[Keys.SHOW_HISTOGRAM] = enabled }
    }

    suspend fun updateShowLeveler(enabled: Boolean) {
        context.cinePrefs.edit { it[Keys.SHOW_LEVELER] = enabled }
    }

    suspend fun updateFocusPeaking(enabled: Boolean) {
        context.cinePrefs.edit { it[Keys.FOCUS_PEAKING] = enabled }
    }

    suspend fun updatePeakingColor(color: PeakingColor) {
        context.cinePrefs.edit { it[Keys.PEAKING_COLOR] = color.name }
    }

    suspend fun updateShowZebras(enabled: Boolean) {
        context.cinePrefs.edit { it[Keys.SHOW_ZEBRAS] = enabled }
    }

    suspend fun updateShowFalseColor(enabled: Boolean) {
        context.cinePrefs.edit { it[Keys.SHOW_FALSE_COLOR] = enabled }
    }

    suspend fun updateGridMode(mode: GridMode) {
        context.cinePrefs.edit { it[Keys.GRID_MODE] = mode.name }
    }

    suspend fun updateAspectGuide(guide: AspectGuide) {
        context.cinePrefs.edit { it[Keys.ASPECT_GUIDE] = guide.name }
    }

    suspend fun updateStabilizationMode(mode: StabilizationMode) {
        context.cinePrefs.edit { it[Keys.STABILIZATION_MODE] = mode.name }
    }

    // ---- Lists / Collections ----
    suspend fun createFilterList(name: String, colorHex: Long): Long =
        listDao.insertList(FilterListEntity(name = name.trim(), colorHex = colorHex))

    suspend fun renameFilterList(id: Long, name: String, colorHex: Long) =
        listDao.updateList(id, name.trim(), colorHex)

    suspend fun deleteFilterList(id: Long) = withContext(Dispatchers.IO) {
        recipeDao.clearListFromRecipes(id)
        lutDao.clearListFromLuts(id)
        listDao.deleteListById(id)
    }

    suspend fun moveRecipeToList(recipeId: Long, listId: Long?) =
        recipeDao.moveRecipeToList(recipeId, listId)

    suspend fun moveLutToList(lutId: Long, listId: Long?) =
        lutDao.moveLutToList(lutId, listId)

    // ---- Recipes ----
    suspend fun saveRecipe(recipe: FilmRecipeEntity): Long = recipeDao.insertRecipe(recipe)

    suspend fun deleteRecipe(id: Long) = recipeDao.deleteRecipeById(id)

    // ---- Imported .cube LUTs ----
    suspend fun importCubeLut(
        uri: Uri,
        fallbackName: String,
        targetListId: Long? = null
    ): Result<ImportedLutEntity> =
        withContext(Dispatchers.IO) {
            try {
                val lutsDir = File(context.filesDir, "luts").apply { mkdirs() }
                val destFile = File(lutsDir, "lut_${System.currentTimeMillis()}_${(Math.random() * 9999).toInt()}.cube")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output)
                    }
                } ?: return@withContext Result.failure(IllegalStateException("تعذر فتح ملف .cube"))

                // Validate via real parser
                val parsed = FileInputStream(destFile).use {
                    CubeLutParser.parse(it, fallbackName.removeSuffix(".cube"))
                }
                val cleanName = parsed.title.take(36).ifBlank { "Custom LUT" }
                val shortCode = cleanName.replace(Regex("[^A-Za-z0-9]"), "")
                    .take(3).uppercase().ifEmpty { "LUT" }

                val entity = ImportedLutEntity(
                    name = cleanName,
                    shortCode = shortCode,
                    filePath = destFile.absolutePath,
                    cubeSize = parsed.size,
                    listId = targetListId
                )
                val id = lutDao.insertImportedLut(entity)
                Result.success(entity.copy(id = id))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun deleteImportedLut(entity: ImportedLutEntity) = withContext(Dispatchers.IO) {
        try {
            File(entity.filePath).delete()
        } catch (_: Exception) {
        }
        lutDao.deleteImportedLutById(entity.id)
    }
}
