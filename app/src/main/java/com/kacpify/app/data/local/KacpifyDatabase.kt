package com.kacpify.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TrackEntity::class,
        TrackMatchEntity::class,
        PlaylistEntity::class,
        PlaylistTrackCrossRef::class,
        SavedCollectionEntity::class,
        SearchHistoryEntity::class,
        PendingSpotifyLikeEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class KacpifyDatabase : RoomDatabase() {
    abstract fun dao(): KacpifyDao

    companion object {
        @Volatile
        private var instance: KacpifyDatabase? = null

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_spotify_likes` (
                        `trackId` TEXT NOT NULL,
                        `spotifyId` TEXT,
                        `targetLiked` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        PRIMARY KEY(`trackId`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): KacpifyDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    KacpifyDatabase::class.java,
                    "kacpify.db"
                )
                    .addMigrations(MIGRATION_2_3)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
