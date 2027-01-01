package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface FilterListDao {
    @Query("SELECT * FROM filter_lists ORDER BY createdAt ASC")
    fun getAllLists(): Flow<List<FilterListEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertList(list: FilterListEntity): Long

    @Query("UPDATE filter_lists SET name = :name, colorHex = :colorHex WHERE id = :id")
    suspend fun updateList(id: Long, name: String, colorHex: Long)

    @Query("DELETE FROM filter_lists WHERE id = :id")
    suspend fun deleteListById(id: Long)
}

@Dao
interface FilmRecipeDao {
    @Query("SELECT * FROM film_recipes ORDER BY createdAt DESC")
    fun getAllRecipes(): Flow<List<FilmRecipeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecipe(recipe: FilmRecipeEntity): Long

    @Query("UPDATE film_recipes SET listId = :listId WHERE id = :id")
    suspend fun moveRecipeToList(id: Long, listId: Long?)

    @Query("UPDATE film_recipes SET listId = NULL WHERE listId = :listId")
    suspend fun clearListFromRecipes(listId: Long)

    @Query("DELETE FROM film_recipes WHERE id = :id")
    suspend fun deleteRecipeById(id: Long)
}

@Dao
interface ImportedLutDao {
    @Query("SELECT * FROM imported_luts ORDER BY createdAt DESC")
    fun getAllImportedLuts(): Flow<List<ImportedLutEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertImportedLut(lut: ImportedLutEntity): Long

    @Query("UPDATE imported_luts SET listId = :listId WHERE id = :id")
    suspend fun moveLutToList(id: Long, listId: Long?)

    @Query("UPDATE imported_luts SET listId = NULL WHERE listId = :listId")
    suspend fun clearListFromLuts(listId: Long)

    @Query("DELETE FROM imported_luts WHERE id = :id")
    suspend fun deleteImportedLutById(id: Long)
}

@Database(
    entities = [FilterListEntity::class, FilmRecipeEntity::class, ImportedLutEntity::class],
    version = 3,
    exportSchema = false
)
abstract class CineLutDatabase : RoomDatabase() {
    abstract fun filterListDao(): FilterListDao
    abstract fun filmRecipeDao(): FilmRecipeDao
    abstract fun importedLutDao(): ImportedLutDao

    companion object {
        @Volatile
        private var INSTANCE: CineLutDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE film_recipes ADD COLUMN temperature REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE film_recipes ADD COLUMN tint REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE film_recipes ADD COLUMN vibrance REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE film_recipes ADD COLUMN colorChromeBlue REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE film_recipes ADD COLUMN shoulderRoll REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE film_recipes ADD COLUMN shadowHue REAL NOT NULL DEFAULT 210.0")
                db.execSQL("ALTER TABLE film_recipes ADD COLUMN shadowSat REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE film_recipes ADD COLUMN highlightHue REAL NOT NULL DEFAULT 40.0")
                db.execSQL("ALTER TABLE film_recipes ADD COLUMN highlightSat REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE film_recipes ADD COLUMN hslSerialized TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS filter_lists (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        colorHex INTEGER NOT NULL DEFAULT 4294942748,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("ALTER TABLE film_recipes ADD COLUMN listId INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE imported_luts ADD COLUMN listId INTEGER DEFAULT NULL")
            }
        }

        fun getInstance(context: Context): CineLutDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CineLutDatabase::class.java,
                    "cinelut_local.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { INSTANCE = it }
            }
        }
    }
}
