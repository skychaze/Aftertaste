package com.example.data

import android.content.Context
import com.example.tracker.GenreTags
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [DailyStatEntity::class, PlaybackSessionEntity::class, ResolvedGenreEntity::class, LikedTrackEntity::class, GenreAttempt::class],
    version = 11,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun musicTrackerDao(): MusicTrackerDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        internal val MIGRATION_1_3 = legacyMigration(1)
        internal val MIGRATION_2_3 = legacyMigration(2)

        private fun legacyMigration(version: Int) = object : Migration(version, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val columns = db.query("PRAGMA table_info(playback_sessions)").use { cursor ->
                    buildSet { while (cursor.moveToNext()) add(cursor.getString(1)) }
                }
                val required = mapOf(
                    "genre" to "TEXT", "artworkUrl" to "TEXT", "album" to "TEXT",
                    "sourcePackage" to "TEXT NOT NULL DEFAULT 'com.google.android.apps.youtube.music'",
                    "durationSeconds" to "INTEGER NOT NULL DEFAULT 0", "endTime" to "INTEGER NOT NULL DEFAULT 0"
                )
                required.forEach { (name, definition) ->
                    if (name !in columns) db.execSQL("ALTER TABLE playback_sessions ADD COLUMN $name $definition")
                }
            }
        }

        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playback_sessions ADD COLUMN playCount INTEGER NOT NULL DEFAULT 1")
            }
        }

        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playback_sessions ADD COLUMN dailyDurations TEXT")
                db.execSQL("ALTER TABLE playback_sessions ADD COLUMN isOpen INTEGER NOT NULL DEFAULT 0")
            }
        }

        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_daily_stats_year_month_date ON daily_stats(year, month, date)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_playback_sessions_date_startTime ON playback_sessions(date, startTime)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_playback_sessions_year_month_startTime ON playback_sessions(year, month, startTime)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_playback_sessions_genre_date ON playback_sessions(genre, date)")
            }
        }

        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_playback_sessions_endTime ON playback_sessions(endTime)")
            }
        }

        internal val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS resolved_genres (trackKey TEXT NOT NULL PRIMARY KEY, genre TEXT NOT NULL, confidence REAL NOT NULL, source TEXT NOT NULL, resolvedAt INTEGER NOT NULL)")
            }
        }

        internal val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS liked_tracks (trackKey TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, artist TEXT NOT NULL, artworkUrl TEXT, likedAt INTEGER NOT NULL)")
            }
        }

        internal val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playback_sessions ADD COLUMN trackKey TEXT")
                // Only the new key and the display genre change. Keep all playback rows intact.
                db.compileStatement("UPDATE playback_sessions SET trackKey = ? WHERE id = ?").use { update ->
                    db.query("SELECT id, artist, title FROM playback_sessions ORDER BY id").use { rows ->
                        while (rows.moveToNext()) {
                            val key = GenreTags.trackKey(rows.getString(1), rows.getString(2)) ?: continue
                            update.bindString(1, key)
                            update.bindLong(2, rows.getLong(0))
                            update.executeUpdateDelete()
                        }
                    }
                }
                db.execSQL("CREATE INDEX IF NOT EXISTS index_playback_sessions_trackKey ON playback_sessions(trackKey)")
                // Canonicalize the cache before any session can start. Group aliases
                // first so the winner never depends on SQLite cursor order.
                val winners = mutableMapOf<String, ResolvedGenreEntity>()
                val aliases = mutableListOf<String>()
                db.query("SELECT trackKey, genre, confidence, source, resolvedAt FROM resolved_genres").use { rows ->
                    while (rows.moveToNext()) {
                        val row = ResolvedGenreEntity(
                            rows.getString(0), rows.getString(1), rows.getDouble(2), rows.getString(3), rows.getLong(4)
                        )
                        val key = row.canonicalKey() ?: continue
                        if (row.trackKey != key) aliases.add(row.trackKey)
                        val current = winners[key]
                        if (current == null || genrePreference.compare(row, current) > 0) winners[key] = row
                    }
                }
                for (alias in aliases) {
                    db.execSQL("DELETE FROM resolved_genres WHERE trackKey = ?", arrayOf(alias))
                }
                for ((key, row) in winners) {
                    if (key != row.trackKey) {
                        db.execSQL(
                            "INSERT OR REPLACE INTO resolved_genres (trackKey, genre, confidence, source, resolvedAt) VALUES (?, ?, ?, ?, ?)",
                            arrayOf(key, row.genre, row.confidence, row.source, row.resolvedAt)
                        )
                    }
                    if (row.copy(trackKey = key).canApplyToHistory()) {
                        db.execSQL(
                            "UPDATE playback_sessions SET genre = ? WHERE trackKey = ? AND genre IS NOT ?",
                            arrayOf(row.genre, key, row.genre)
                        )
                    }
                }
            }
        }

        internal val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS genre_attempts (trackKey TEXT NOT NULL PRIMARY KEY, job TEXT NOT NULL, classified INTEGER NOT NULL)")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "yt_music_tracker.db"
                )
                    .addMigrations(MIGRATION_1_3, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
