package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface FilmRecipeDao {
    @Query("SELECT * FROM film_recipes ORDER BY createdAt DESC")
    fun getAllRecipes(): Flow<List<FilmRecipeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecipe(recipe: FilmRecipeEntity): Long

    @Query("DELETE FROM film_recipes WHERE id = :id")
    suspend fun deleteRecipeById(id: Long)
}

@Dao
interface ImportedLutDao {
    @Query("SELECT * FROM imported_luts ORDER BY createdAt DESC")
    fun getAllImportedLuts(): Flow<List<ImportedLutEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertImportedLut(lut: ImportedLutEntity): Long

    @Query("DELETE FROM imported_luts WHERE id = :id")
    suspend fun deleteImportedLutById(id: Long)
}

@Database(
    entities = [FilmRecipeEntity::class, ImportedLutEntity::class],
    version = 1,
    exportSchema = false
)
abstract class CineLutDatabase : RoomDatabase() {
    abstract fun filmRecipeDao(): FilmRecipeDao
    abstract fun importedLutDao(): ImportedLutDao

    companion object {
        @Volatile
        private var INSTANCE: CineLutDatabase? = null

        fun getInstance(context: Context): CineLutDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CineLutDatabase::class.java,
                    "cinelut_local.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
