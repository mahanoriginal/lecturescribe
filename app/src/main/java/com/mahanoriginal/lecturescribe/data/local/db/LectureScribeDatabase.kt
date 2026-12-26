package com.mahanoriginal.lecturescribe.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

@Database(
    entities = [
        CourseEntity::class,
        SessionEntity::class,
        FlashcardStateEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class LectureScribeDatabase : RoomDatabase() {
    abstract fun courseDao(): CourseDao
    abstract fun sessionDao(): SessionDao
    abstract fun flashcardStateDao(): FlashcardStateDao

    companion object {
        const val DB_NAME = "lecturescribe.db"

        // Explicit migrations registry (explicit migrations only).
        val ALL_MIGRATIONS: Array<Migration> = emptyArray()

        fun build(context: Context): LectureScribeDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                LectureScribeDatabase::class.java,
                DB_NAME
            )
                .addMigrations(*ALL_MIGRATIONS)
                .build()
        }
    }
}
