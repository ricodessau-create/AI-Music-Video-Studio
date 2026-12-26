package com.example.aivideostudio.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ProjectEntity::class, SceneEntity::class],
    version = 6,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun projectDao(): ProjectDao

    companion object {
        // Entfernt den Hugging-Face-Modus: Projekte auf Offline umstellen, Token löschen.
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("UPDATE projects SET renderMode = 'OFFLINE' WHERE renderMode = 'HUGGINGFACE'")
                db.execSQL("UPDATE projects SET huggingFaceApiToken = NULL, huggingFaceModelId = NULL")
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "ai_video_studio.db"
                )
                    .addMigrations(MIGRATION_5_6)
                    .fallbackToDestructiveMigrationFrom(1, 2, 3, 4)
                    .build().also { instance = it }
            }
        }
    }
}
