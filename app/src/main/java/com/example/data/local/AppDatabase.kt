package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ManualChapterEntity::class,
        VideoRecordEntity::class,
        WatchedFolderEntity::class,
        ExcludedFolderEntity::class,
        PresentationRecordEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun manualChapterDao(): ManualChapterDao
    abstract fun videoRecordDao(): VideoRecordDao
    abstract fun watchedFolderDao(): WatchedFolderDao
    abstract fun excludedFolderDao(): ExcludedFolderDao
    abstract fun presentationRecordDao(): PresentationRecordDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE video_records ADD COLUMN fileName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE video_records ADD COLUMN dateAddedMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE video_records ADD COLUMN folderKey TEXT NOT NULL DEFAULT 'Picked Files'")
                db.execSQL("ALTER TABLE video_records ADD COLUMN relativePath TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE video_records ADD COLUMN volumeName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE video_records ADD COLUMN mediaStoreId INTEGER")
                db.execSQL("ALTER TABLE video_records ADD COLUMN isFromMediaStore INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE video_records ADD COLUMN chaptersProbed INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    UPDATE video_records
                    SET fileName = title,
                        folderKey = COALESCE(folderUri, folderName)
                    """
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS excluded_folders (
                        folderKey TEXT NOT NULL PRIMARY KEY,
                        displayName TEXT NOT NULL,
                        excludedAt INTEGER NOT NULL
                    )
                    """
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE video_records ADD COLUMN isNew INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS presentation_records (
                        uri TEXT NOT NULL PRIMARY KEY,
                        title TEXT NOT NULL,
                        fileName TEXT NOT NULL DEFAULT '',
                        format TEXT NOT NULL DEFAULT 'PPTX',
                        sizeBytes INTEGER NOT NULL DEFAULT 0,
                        lastModifiedMs INTEGER NOT NULL DEFAULT 0,
                        folderName TEXT NOT NULL DEFAULT 'Internal Storage',
                        folderKey TEXT NOT NULL DEFAULT 'Internal Storage',
                        folderUri TEXT,
                        relativePath TEXT NOT NULL DEFAULT '',
                        volumeName TEXT NOT NULL DEFAULT '',
                        mimeType TEXT,
                        slideCount INTEGER NOT NULL DEFAULT 0,
                        lastViewedSlideIndex INTEGER NOT NULL DEFAULT 0,
                        lastOpenedAt INTEGER NOT NULL DEFAULT 0,
                        isFavorite INTEGER NOT NULL DEFAULT 0,
                        thumbnailPath TEXT,
                        cachedSignature TEXT NOT NULL DEFAULT '',
                        mediaStoreId INTEGER,
                        isFromMediaStore INTEGER NOT NULL DEFAULT 0,
                        isNew INTEGER NOT NULL DEFAULT 0,
                        isPasswordProtected INTEGER NOT NULL DEFAULT 0,
                        renderWarning TEXT
                    )
                    """
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "chapter_player.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
