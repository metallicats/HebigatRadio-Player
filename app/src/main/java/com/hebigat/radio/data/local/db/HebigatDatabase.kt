package com.hebigat.radio.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [TrackEntity::class, MediaServerEntity::class],
    version = 2,
    exportSchema = false
)
abstract class HebigatDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun mediaServerDao(): MediaServerDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `media_servers` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `serverType` TEXT NOT NULL,
                        `baseUrl` TEXT NOT NULL,
                        `username` TEXT NOT NULL,
                        `authSecret` TEXT NOT NULL,
                        `remoteUserId` TEXT NOT NULL,
                        `lastSyncedEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("ALTER TABLE `tracks` ADD COLUMN `serverId` TEXT")
                db.execSQL("ALTER TABLE `tracks` ADD COLUMN `remoteTrackId` TEXT")
                db.execSQL("ALTER TABLE `tracks` ADD COLUMN `streamUrl` TEXT")
                db.execSQL("ALTER TABLE `tracks` ADD COLUMN `cachedFilePath` TEXT")
                db.execSQL("ALTER TABLE `tracks` ADD COLUMN `cachePolicy` TEXT NOT NULL DEFAULT 'PRECACHE_NEXT'")
            }
        }

        fun build(context: Context): HebigatDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                HebigatDatabase::class.java,
                "hebigat_radio.db"
            )
                .addMigrations(MIGRATION_1_2)
                .build()
        }
    }
}
