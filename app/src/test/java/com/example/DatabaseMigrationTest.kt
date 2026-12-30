package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DatabaseMigrationTest {
    @Test
    fun `every legacy version retains rows through version ten`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        for (version in 1..9) {
            val name = "legacy-$version.db"
            createLegacyDatabase(context, name, version)
            val migrated = Room.databaseBuilder(context, AppDatabase::class.java, name)
                .addMigrations(
                    AppDatabase.MIGRATION_1_3, AppDatabase.MIGRATION_2_3,
                    AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5,
                    AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7,
                    AppDatabase.MIGRATION_7_8, AppDatabase.MIGRATION_8_9, AppDatabase.MIGRATION_9_10, AppDatabase.MIGRATION_10_11
                ).allowMainThreadQueries().build()
            try {
                assertEquals(11, migrated.openHelper.readableDatabase.version)
                assertEquals(2220L, migrated.musicTrackerDao().getDailyStatSync("2026-09-17")?.totalPlayTimeSeconds)
                val session = migrated.musicTrackerDao().getAllSessionsSync().single()
                assertEquals(7L, session.id)
                assertEquals("Saved track", session.title)
                assertEquals("saved artist\u001fsaved track", session.trackKey)
                assertEquals(if (version == 9) "Jazz" else "Pop", session.genre)
                if (version == 9) assertEquals(42L, migrated.musicTrackerDao().getAllLikedTracksSync().single().likedAt)
                assertEquals(2220L, session.durationSeconds)
                assertEquals(if (version == 9) 1 else 0, migrated.openHelper.readableDatabase.query("SELECT COUNT(*) FROM resolved_genres").use { it.moveToFirst(); it.getInt(0) })
            } finally {
                migrated.close()
                context.deleteDatabase(name)
            }
        }
    }

    @Test fun upgradeRepairsSplitPlaysWithoutMergingDifferentArtists() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "split-history.db"
        createLegacyDatabase(context, name, 9)
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("INSERT INTO resolved_genres VALUES ('band - topic\u001fsingle','Rock',0.9,'v3_itunes',42)")
            db.execSQL("INSERT INTO resolved_genres VALUES ('band\u001fsingle','Pop',0.4,'v3_local',99)")
            db.execSQL("INSERT INTO resolved_genres VALUES ('saved artist - topic\u001fsaved track','Soul',1.0,'manual',43)")
            db.execSQL("INSERT INTO resolved_genres VALUES ('__artist__\u001fband','Folk',0.5,'v3_artist_cache',44)")
            for ((index, artist) in listOf("Band", "Band - Topic", "Other band").withIndex()) {
                db.execSQL(
                    """INSERT INTO playback_sessions
                        (date,year,month,startTime,endTime,durationSeconds,title,artist,genre,sourcePackage,playCount,artworkUrl)
                        VALUES ('2026-09-17',2026,9,1000,61000,60,'Single',?,?,'player',2,'/cover.jpg')""",
                    arrayOf(artist, if (index == 0) "Rock" else "Pop")
                )
            }
        }
        val db = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(AppDatabase.MIGRATION_9_10, AppDatabase.MIGRATION_10_11).allowMainThreadQueries().build()
        try {
            val rows = db.musicTrackerDao().getAllSessionsSync().sortedBy { it.id }
            assertEquals(listOf("Soul", "Rock", "Rock", "Pop"), rows.map { it.genre })
            val dao = db.musicTrackerDao()
            assertEquals("Soul", dao.getResolvedGenre("saved artist\u001fsaved track")?.genre)
            assertEquals("v3_itunes", dao.getResolvedGenre("band\u001fsingle")?.source)
            assertEquals("Folk", dao.getResolvedGenre("__artist__\u001fband")?.genre)
            assertEquals(3, dao.getAllResolvedGenresSync().size)
            assertTrue(rows.drop(1).all { it.playCount == 2 && it.durationSeconds == 60L && it.artworkUrl == "/cover.jpg" })
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    private fun createLegacyDatabase(context: Context, name: String, version: Int) {
        context.deleteDatabase(name)
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { database ->
            database.execSQL("CREATE TABLE daily_stats (date TEXT NOT NULL PRIMARY KEY, year INTEGER NOT NULL, month INTEGER NOT NULL, day INTEGER NOT NULL, dayOfWeek INTEGER NOT NULL, totalPlayTimeSeconds INTEGER NOT NULL, sessionCount INTEGER NOT NULL, lastUpdatedTimestamp INTEGER NOT NULL)")
            val base = "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, date TEXT NOT NULL, year INTEGER NOT NULL, month INTEGER NOT NULL, startTime INTEGER NOT NULL, endTime INTEGER NOT NULL, durationSeconds INTEGER NOT NULL, title TEXT, artist TEXT, album TEXT, genre TEXT, artworkUrl TEXT, sourcePackage TEXT NOT NULL"
            val extra = (if (version >= 4) ", playCount INTEGER NOT NULL DEFAULT 1" else "") +
                (if (version >= 5) ", dailyDurations TEXT, isOpen INTEGER NOT NULL DEFAULT 0" else "")
            database.execSQL("CREATE TABLE playback_sessions ($base$extra)")
            if (version >= 6) {
                database.execSQL("CREATE INDEX index_daily_stats_year_month_date ON daily_stats(year, month, date)")
                database.execSQL("CREATE INDEX index_playback_sessions_date_startTime ON playback_sessions(date, startTime)")
                database.execSQL("CREATE INDEX index_playback_sessions_year_month_startTime ON playback_sessions(year, month, startTime)")
                database.execSQL("CREATE INDEX index_playback_sessions_genre_date ON playback_sessions(genre, date)")
            }
            if (version >= 7) database.execSQL("CREATE INDEX index_playback_sessions_endTime ON playback_sessions(endTime)")
            database.execSQL("INSERT INTO daily_stats VALUES ('2026-09-17', 2026, 9, 17, 5, 2220, 13, 12345)")
            database.execSQL("INSERT INTO playback_sessions (id,date,year,month,startTime,endTime,durationSeconds,title,artist,genre,sourcePackage) VALUES (7,'2026-09-17',2026,9,1000,3220,2220,'Saved track','Saved artist','Pop','com.google.android.apps.youtube.music')")
            if (version >= 8) database.execSQL("CREATE TABLE resolved_genres (trackKey TEXT NOT NULL PRIMARY KEY, genre TEXT NOT NULL, confidence REAL NOT NULL, source TEXT NOT NULL, resolvedAt INTEGER NOT NULL)")
            if (version == 9) {
                database.execSQL("CREATE TABLE liked_tracks (trackKey TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, artist TEXT NOT NULL, artworkUrl TEXT, likedAt INTEGER NOT NULL)")
                database.execSQL("INSERT INTO liked_tracks VALUES ('saved artist\u001fsaved track','Saved track','Saved artist',NULL,42)")
                database.execSQL("INSERT INTO resolved_genres VALUES ('saved artist\u001fsaved track','Jazz',1.0,'manual',42)")
            }
            database.version = version
        }
    }
    @Test
    fun `migration from release schema preserves listening history`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-v5.db"
        createDatabase(context, name, 5)

        val migrated = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7, AppDatabase.MIGRATION_7_8, AppDatabase.MIGRATION_8_9, AppDatabase.MIGRATION_9_10, AppDatabase.MIGRATION_10_11)
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals(11, migrated.openHelper.readableDatabase.version)
            val daily = migrated.musicTrackerDao().getDailyStatSync("2026-09-17")
            assertEquals(2220L, daily?.totalPlayTimeSeconds)
            assertEquals(13, daily?.sessionCount)

            val indexes = migrated.openHelper.readableDatabase
                .query("PRAGMA index_list(playback_sessions)")
                .use { cursor ->
                    buildSet {
                        while (cursor.moveToNext()) add(cursor.getString(1))
                    }
                }
            assertTrue(indexes.contains("index_playback_sessions_endTime"))

            val session = migrated.musicTrackerDao().getAllSessionsSync().single()
            assertEquals(7L, session.id)
            assertEquals("Saved track", session.title)
            assertEquals(2220L, session.durationSeconds)
            assertEquals(2, session.playCount)
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun `migration from v6 preserves listening history`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-v6.db"
        createDatabase(context, name, 6)

        val migrated = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(AppDatabase.MIGRATION_6_7, AppDatabase.MIGRATION_7_8, AppDatabase.MIGRATION_8_9, AppDatabase.MIGRATION_9_10, AppDatabase.MIGRATION_10_11)
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals(11, migrated.openHelper.readableDatabase.version)
            val daily = migrated.musicTrackerDao().getDailyStatSync("2026-09-17")
            assertEquals(2220L, daily?.totalPlayTimeSeconds)
            val session = migrated.musicTrackerDao().getAllSessionsSync().single()
            assertEquals(7L, session.id)
            assertEquals("Saved track", session.title)
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    private fun createDatabase(context: Context, name: String, version: Int) {
        context.deleteDatabase(name)
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()

        SQLiteDatabase.openOrCreateDatabase(path, null).use { database ->
            database.execSQL("CREATE TABLE daily_stats (date TEXT NOT NULL PRIMARY KEY, year INTEGER NOT NULL, month INTEGER NOT NULL, day INTEGER NOT NULL, dayOfWeek INTEGER NOT NULL, totalPlayTimeSeconds INTEGER NOT NULL, sessionCount INTEGER NOT NULL, lastUpdatedTimestamp INTEGER NOT NULL)")
            database.execSQL("CREATE TABLE playback_sessions (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, date TEXT NOT NULL, year INTEGER NOT NULL, month INTEGER NOT NULL, startTime INTEGER NOT NULL, endTime INTEGER NOT NULL, durationSeconds INTEGER NOT NULL, title TEXT, artist TEXT, album TEXT, genre TEXT, artworkUrl TEXT, playCount INTEGER NOT NULL, sourcePackage TEXT NOT NULL, dailyDurations TEXT, isOpen INTEGER NOT NULL)")
            if (version >= 6) {
                database.execSQL("CREATE INDEX index_daily_stats_year_month_date ON daily_stats(year, month, date)")
                database.execSQL("CREATE INDEX index_playback_sessions_date_startTime ON playback_sessions(date, startTime)")
                database.execSQL("CREATE INDEX index_playback_sessions_year_month_startTime ON playback_sessions(year, month, startTime)")
                database.execSQL("CREATE INDEX index_playback_sessions_genre_date ON playback_sessions(genre, date)")
            }
            database.execSQL("INSERT INTO daily_stats VALUES ('2026-09-17', 2026, 9, 17, 5, 2220, 13, 12345)")
            database.execSQL("INSERT INTO playback_sessions VALUES (7, '2026-09-17', 2026, 9, 1000, 3220, 2220, 'Saved track', 'Saved artist', NULL, 'Pop', NULL, 2, 'com.google.android.apps.youtube.music', NULL, 0)")
            database.version = version
        }
    }
}
