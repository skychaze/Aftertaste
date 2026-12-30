package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.DailyStatEntity
import com.example.data.MusicTrackerRepository
import com.example.data.PlaybackSessionDurations
import com.example.data.PlaybackSessionEntity
import com.example.data.ResolvedGenreEntity
import com.example.tracker.GenreClassifier
import com.example.tracker.GenreTag
import com.example.tracker.GenreTags
import com.example.tracker.GenreResolution
import com.example.tracker.MusicGenreResolver
import com.example.tracker.firstResolved
import com.example.tracker.resolveByPriority
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GenreResolutionTest {
    @Test fun artistShortcutRequiresFreshReliableEvidence() {
        val now = 4_000_000_000L
        val cached = ResolvedGenreEntity("artist", "Jazz", 0.72, "v3_artist_cache_itunes", now)
        assertTrue(MusicGenreResolver.isReliableArtistCache(cached, now))
        assertTrue(!MusicGenreResolver.isReliableArtistCache(cached.copy(confidence = 0.3), now))
        assertTrue(!MusicGenreResolver.isReliableArtistCache(cached.copy(resolvedAt = 0L), now))
        assertTrue(!MusicGenreResolver.isReliableArtistCache(cached.copy(genre = "Other"), now))
        assertTrue(!MusicGenreResolver.isCacheableArtist("Various Artists"))
    }

    @Test fun artistConsensusIgnoresUnrelatedSearchResults() {
        val json = JSONObject("""{"results":[
          {"artistName":"Adele","primaryGenreName":"Pop"},
          {"artistName":"Adele","primaryGenreName":"Pop"},
          {"artistName":"Miles Davis","primaryGenreName":"Jazz"}
        ]}""")
        assertEquals("Pop", MusicGenreResolver.parseItunesArtistConsensus(json, "Adele"))
        assertNull(MusicGenreResolver.parseItunesArtistConsensus(json, "Miles Davis"))
    }

    @Test fun historyRequiresDistinctSongsAndStrongAgreement() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),
            AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.musicTrackerDao()
            val repo = MusicTrackerRepository(dao, db)
            for (title in listOf("One", "One", "Two", "Target")) {
                val id = repo.startSession("2026-10-05", 2026, 10, title, "Singer", "Album", "Rock", null, "music")
                repo.updateSession(id, 10_000L, 60L, null, true)
            }
            val votes = dao.relatedGenres("Singer", "Target", "Album")
            assertEquals(2, votes.size)
            assertEquals("Rock", MusicGenreResolver.consensus(votes, 2))
            assertNull(MusicGenreResolver.consensus(votes, 3))
            assertNull(MusicGenreResolver.consensus(votes + "Pop", 2))
        } finally {
            db.close()
        }
    }

    @Test fun tagsUseWeightsAndIgnoreLabels() {
        assertEquals("Rock", GenreTags.score(listOf(GenreTag("seen live", 500), GenreTag("rock", 40), GenreTag("pop", 10)), 0.9)?.genre)
        assertNull(GenreTags.mapTag("1990s"))
        assertNull(GenreTags.mapTag("favorites"))
        assertEquals("Electronic", GenreTags.mapTag("drum-and-bass"))
        assertEquals("artist\u001fsong", GenreTags.trackKey(" ARTIST ", " Song "))
    }

    @Test fun fallbackStopsAtFirstUsableSource() {
        val calls = mutableListOf<String>()
        val result = firstResolved(
            { calls += "track"; null },
            { calls += "artist"; GenreResolution("Rock", 0.7, "lastfm_artist") },
            { calls += "musicbrainz"; GenreResolution("Pop", 0.8, "musicbrainz") }
        )
        assertEquals(listOf("track", "artist"), calls)
        assertEquals("Rock", result?.genre)
    }

    @Test fun lastFmHasPriorityOverCatalogFallback() {
        val calls = mutableListOf<String>()
        val resolved = resolveByPriority(
            lastFmTrack = { calls += "lastfm_track"; GenreResolution("Bengali-Romantic", 0.9, "lastfm_track") },
            lastFmArtist = { calls += "lastfm_artist"; null },
            itunes = { calls += "itunes"; GenreResolution("Pop", 0.9, "itunes") },
            musicBrainz = { calls += "musicbrainz"; null },
            local = { calls += "local"; null }
        )
        assertEquals("Bengali-Romantic", resolved?.genre)
        assertEquals(listOf("lastfm_track"), calls)

        calls.clear()
        val fallback = resolveByPriority(
            lastFmTrack = { calls += "lastfm_track"; null },
            lastFmArtist = { calls += "lastfm_artist"; null },
            itunes = { calls += "itunes"; GenreResolution("C-Pop", 0.9, "itunes") },
            musicBrainz = { calls += "musicbrainz"; null },
            local = { calls += "local"; null }
        )
        assertEquals("C-Pop", fallback?.genre)
        assertEquals(listOf("lastfm_track", "lastfm_artist", "itunes"), calls)
    }

    @Test fun lastFmTagResponseHandlesEmptyAndMalformedTags() {
        val tags = MusicGenreResolver.parseLastFmTags(JSONObject("""{"toptags":{"tag":[{"name":"1990s","count":80},{"name":"alternative rock","count":45},{"name":"pop","count":10}]}}"""))
        assertEquals("Rock", GenreTags.score(tags, 0.95)?.genre)
        assertEquals(emptyList<GenreTag>(), MusicGenreResolver.parseLastFmTags(JSONObject("""{"error":6,"message":"Track not found"}""")))
        assertEquals(emptyList<GenreTag>(), MusicGenreResolver.parseLastFmTags(JSONObject("""{"toptags":{"tag":[]}}""")))
    }

    @Test fun itunesBollywoodTrackWithMultipleCreditedArtistsResolves() {
        val response = JSONObject("""{"results":[{"trackName":"Tum Hi Ho","artistName":"Mithoon & Arijit Singh","primaryGenreName":"Bollywood"}]}""")
        assertEquals("Bollywood", MusicGenreResolver.parseItunesGenre(response, "Arijit Singh", "Tum Hi Ho"))
        assertEquals("Bollywood", GenreTags.mapTag("Bollywood"))
    }

    @Test fun languageAndStyleTagsKeepRegionalGenres() {
        assertEquals("K-Pop", GenreTags.score(listOf(GenreTag("k-pop", 20), GenreTag("pop", 30)), 0.95)?.genre)
        assertEquals("C-Pop", GenreTags.score(listOf(GenreTag("mandopop", 20), GenreTag("pop", 30)), 0.95)?.genre)
        assertEquals("Bengali-Romantic", GenreTags.score(listOf(GenreTag("bengali", 10), GenreTag("romantic", 20)), 0.95)?.genre)
        assertEquals("Bollywood", GenreTags.score(listOf(GenreTag("hindi", 10), GenreTag("bollywood", 20)), 0.95)?.genre)
        assertEquals("Rock", GenreTags.score(listOf(GenreTag("english", 10), GenreTag("rock", 20)), 0.95)?.genre)
        assertEquals("Bengali", GenreTags.score(listOf(GenreTag("bengali", 10)), 0.95)?.genre)
        assertEquals("Portuguese-Rock", GenreTags.score(listOf(GenreTag("portuguese", 10), GenreTag("rock", 20)), 0.95)?.genre)
        assertEquals("Heavy Metal", GenreTags.mapTag("heavy metal"))
    }

    @Test fun catalogGenresKeepLanguage() {
        fun genre(raw: String) = MusicGenreResolver.parseItunesGenre(
            JSONObject("""{"results":[{"trackName":"Song","artistName":"Artist","primaryGenreName":"$raw"}]}"""),
            "Artist", "Song"
        )
        assertEquals("K-Pop", genre("K-Pop"))
        assertEquals("C-Pop", genre("Mandopop"))
        assertEquals("Bollywood", genre("Bollywood"))
        assertEquals("Bengali-Pop", MusicGenreResolver.parseItunesGenre(
            JSONObject("""{"results":[{"trackName":"ভালোবাসা","artistName":"Artist","primaryGenreName":"Pop"}]}"""),
            "Artist", "ভালোবাসা"
        ))
        assertEquals("K-Pop", GenreTags.score(listOf(GenreTag("pop", 20)), 0.95, "사랑")?.genre)
    }

    @Test fun manualOverrideUpdatesPastSessionsAndPersists() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.musicTrackerDao()
            val repository = MusicTrackerRepository(dao, db)
            repository.startSession("2026-09-25", 2026, 9, "Song", "Artist", "Album", "Pop", sourcePackage = "com.google.android.apps.youtube.music")
            repository.startSession("2026-09-25", 2026, 9, " Song ", "ARTIST", "Album", "Rock", sourcePackage = "com.google.android.apps.youtube.music")
            repository.startSession("2026-09-25", 2026, 9, "Another", "Artist", "Album", "Pop", sourcePackage = "com.google.android.apps.youtube.music")
            repository.setManualGenre("Artist", "Song", "Bhajan")
            assertEquals(listOf("Bhajan", "Bhajan", "Pop"), dao.getAllSessionsSync().sortedBy { it.id }.map { it.genre })
            assertEquals("manual", dao.getResolvedGenre("artist\u001fsong")?.source)
            assertEquals("Bhajan", dao.getResolvedGenre("artist\u001fsong")?.genre)
            val future = repository.startSession("2026-09-26", 2026, 9, "Song", "Artist", "Album", "Pop", sourcePackage = "com.google.android.apps.youtube.music")
            assertEquals("Bhajan", dao.getSessionById(future)?.genre)
            assertEquals("Bhajan", repository.updateSessionGenre(future, "Rock"))
            assertEquals("Bhajan", dao.getSessionById(future)?.genre)
            assertEquals("Bhajan", repository.updateSessionDetails(future, "Song", "Artist", "Album", "Electronic"))
            assertEquals("Bhajan", dao.getSessionById(future)?.genre)
        } finally { db.close() }
    }

    @Test fun cachedResultAndUnknownMetadataSkipNetwork() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dao = AppDatabase.getInstance(context).musicTrackerDao()
        val key = "cache test artist\u001fcache test song"
        dao.putResolvedGenre(ResolvedGenreEntity(key, "Bhajan", 1.0, "manual", System.currentTimeMillis()))
        assertEquals("Bhajan", MusicGenreResolver.resolveGenre("Cache Test Artist", "Cache Test Song", null, context))
        assertEquals("manual", dao.getResolvedGenre(key)?.source)
        assertEquals("Other", MusicGenreResolver.resolveGenre(null, "Unknown Track", null, context))
    }

    @Test fun normalizeHandlesAsciiHyphenAndLanguageScoringKeepsRegionalTags() {
        assertEquals(GenreTags.normalize("Anti-Hero"), GenreTags.normalize("Anti–Hero"))
        assertEquals("anti hero", GenreTags.normalize("Anti-Hero"))

        val kpopWithEnglish = GenreTags.score(
            listOf(GenreTag("english", 80), GenreTag("k-pop", 20), GenreTag("pop", 30)),
            0.95
        )
        assertEquals("K-Pop", kpopWithEnglish?.genre)

        val titleLangOverride = GenreTags.score(listOf(GenreTag("hindi", 10)), 0.95, "사랑")
        assertEquals("Korean", titleLangOverride?.genre)
        assertTrue((titleLangOverride?.confidence ?: 0.0) > 0.9)
    }

    @Test fun genreClassifierAvoidsSubstringFalsePositivesAndNormalizesEdgeCases() {
        assertEquals("Other", GenreClassifier.classify("Unknown", "Bohemian Rhapsody", null))
        assertEquals("Other", GenreClassifier.classify("Prince", "Purple Rain", "Purple Rain"))
        assertEquals("Pop", GenreClassifier.classify("Dua Lipa", "Levitating", "Future Nostalgia"))
        assertEquals("Other", GenreClassifier.classify("Unknown", "Future Nostalgia", null))
        assertEquals("Hip-Hop / Rap", GenreClassifier.classify("Future", "Mask Off", null))
        assertEquals("Other", GenreClassifier.classify("Aventura", "Obsesión", "Bachata"))
        assertEquals("Classical / Instrumental", GenreClassifier.classify("Johann Sebastian Bach", "Cello Suite", null))
        assertEquals("Other", GenreClassifier.classify("Elton John", "Rocket Man", null))
        assertEquals("Other", GenreClassifier.classify("Crusher", "Heavy Beats", null))
        assertEquals("R&B / Soul", GenreClassifier.classify("Usher", "Yeah!", null))
        assertEquals("Other", GenreClassifier.classify("The Lighthouse", "Beacon", null))

        assertEquals("Other", GenreClassifier.normalizeApiGenre("/"))
        assertEquals("Synthwave", GenreClassifier.normalizeApiGenre("/Synthwave"))
        assertNotEquals(GenreClassifier.LatinColor, GenreClassifier.RnBColor)
        assertEquals(
            GenreClassifier.getColorForGenre("Synthwave"),
            GenreClassifier.getColorForGenre("  Synthwave  ")
        )
    }

    @Test fun luceneEscapingAndFallbackCacheTtlAreApplied() {
        assertEquals("""foo \"bar\" \\baz""", MusicGenreResolver.escapeLucenePhrase("""foo "bar" \baz"""))
        assertEquals(86_400_000L, MusicGenreResolver.cacheTtlMs("v3_artist_cache"))
        assertEquals(86_400_000L, MusicGenreResolver.cacheTtlMs("v2_local"))
        assertEquals(86_400_000L, MusicGenreResolver.cacheTtlMs("v2_unknown"))
        assertEquals(2_592_000_000L, MusicGenreResolver.cacheTtlMs("v2_itunes"))
    }

    @Test fun manualGenreOverrideWorksForBlankAndSuffixedArtistsAndResistsAutoOverwrite() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.musicTrackerDao()
            val repo = MusicTrackerRepository(dao, db)

            val blankId = repo.startSession("2026-10-01", 2026, 10, "Mystery Song", "", null, "Pop", sourcePackage = "com.google.android.apps.youtube.music")
            val suffixedId = repo.startSession("2026-10-01", 2026, 10, "Live Track", "The Band • YouTube Music", null, "Pop", sourcePackage = "com.google.android.apps.youtube.music")

            repo.setManualGenre("Unknown artist", "Mystery Song", "Jazz")
            repo.setManualGenre("The Band", "Live Track", "Rock")

            assertEquals("Jazz", dao.getSessionById(blankId)?.genre)
            assertEquals("Rock", dao.getSessionById(suffixedId)?.genre)

            val key = requireNotNull(GenreTags.trackKey("The Band", "Live Track"))
            val effective = dao.putResolvedGenreIfNotManual(
                ResolvedGenreEntity(key, "Pop", 0.9, "v2_itunes", System.currentTimeMillis())
            )
            assertEquals("Rock", effective)
            assertEquals("manual", dao.getResolvedGenre(key)?.source)
            assertEquals("Rock", dao.getResolvedGenre(key)?.genre)
        } finally {
            db.close()
        }
    }

    @Test fun persistenceGuardsProtectOpenSessionsMonotonicDurationsArtworkAndDailyStats() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.musicTrackerDao()
            val repo = MusicTrackerRepository(dao, db)

            // Open short and corrupt sessions must not be deleted by cleanup
            val openShort = dao.insertSession(
                PlaybackSessionEntity(
                    date = "2026-10-01", year = 2026, month = 10,
                    startTime = 1000L, endTime = 2000L, durationSeconds = 1L,
                    title = "Fresh Song", artist = "Artist", genre = "Pop",
                    sourcePackage = "com.google.android.apps.youtube.music", isOpen = true
                )
            )
            val closedCorruptTv = dao.insertSession(
                PlaybackSessionEntity(
                    date = "2026-10-01", year = 2026, month = 10,
                    startTime = 1000L, endTime = 0L, durationSeconds = 120L,
                    title = "Waiting for YouTube Music", artist = "Unknown Artist", genre = "Pop",
                    sourcePackage = "com.google.android.apps.youtube.unplugged", isOpen = false
                )
            )
            dao.insertOrUpdateDaily(
                DailyStatEntity("1970-01-01", 1970, 1, 1, 5, 100L, 2, 1L)
            )
            dao.insertOrUpdateDaily(
                DailyStatEntity("2026-10-01", 2026, 10, 1, 5, 120L, 1, 1L)
            )

            repo.cleanCorruptSessions()
            repo.deleteShortSessions()

            assertEquals("Open short session must survive cleanup", openShort, dao.getSessionById(openShort)?.id)
            assertNull("Closed corrupt/YouTube TV session must be deleted", dao.getSessionById(closedCorruptTv))
            assertEquals(2, dao.getDailyStatSync("1970-01-01")?.sessionCount)

            // updateSession must not overwrite dailyDurations with null or shrink it
            val sid = dao.insertSession(
                PlaybackSessionEntity(
                    date = "2026-10-01", year = 2026, month = 10,
                    startTime = 1000L, endTime = 60_000L, durationSeconds = 60L,
                    title = "Steady Song", artist = "Artist", genre = "Rock",
                    artworkUrl = "https://example.com/art.jpg",
                    sourcePackage = "com.google.android.apps.youtube.music",
                    dailyDurations = """{"2026-10-01":60}""", isOpen = false
                )
            )
            repo.updateSession(sid, 70_000L, 30L, null, closeSession = false)
            assertEquals("""{"2026-10-01":60}""", dao.getSessionById(sid)?.dailyDurations)
            repo.updateSession(sid, 70_000L, 30L, """{"2026-10-01":20}""", closeSession = false)
            assertEquals(60L, PlaybackSessionDurations.parse(dao.getSessionById(sid)?.dailyDurations)["2026-10-01"])

            // Local artwork path must be preferred over https URL in aggregate queries, and genres deduplicated
            dao.insertSession(
                PlaybackSessionEntity(
                    date = "2026-10-01", year = 2026, month = 10,
                    startTime = 80_000L, endTime = 140_000L, durationSeconds = 60L,
                    title = "Steady Song", artist = "Artist", genre = "Rock",
                    artworkUrl = "/data/user/0/app/files/artworks/abc.jpg",
                    sourcePackage = "com.google.android.apps.youtube.music", isOpen = false
                )
            )
            dao.insertSession(
                PlaybackSessionEntity(
                    date = "2026-10-01", year = 2026, month = 10,
                    startTime = 150_000L, endTime = 210_000L, durationSeconds = 60L,
                    title = "Lowercase Genre Song", artist = "Artist", genre = "rock",
                    sourcePackage = "com.google.android.apps.youtube.music", isOpen = false
                )
            )
            val top = dao.getTopTracksForGenre("2026-10-01", "2026-10-01", "Rock", 10).first()
            assertEquals("/data/user/0/app/files/artworks/abc.jpg", top.single().artworkUrl)
            val aggregate = dao.getTrackAggregateForGenre("2026-10-01", "2026-10-01", "Rock", "Steady Song", "Artist")
            assertEquals("/data/user/0/app/files/artworks/abc.jpg", aggregate?.artworkUrl)
            val listening = dao.getListeningTracks("2026-10-01", "2026-10-01", null, "", "TIME", 10).first()
            assertEquals("/data/user/0/app/files/artworks/abc.jpg", listening.first { it.title == "Steady Song" }.artworkUrl)

            val genres = dao.getExistingGenres().first()
            assertEquals(listOf("Rock"), genres)

            // Re-liking backfills artwork without overwriting original likedAt
            repo.setTrackLiked("Steady Song", "Artist", null, true)
            val firstLiked = repo.getLikedTracks().first().single()
            assertNull(firstLiked.artworkUrl)
            repo.setTrackLiked("Steady Song", "Artist", "/data/art.jpg", true)
            val updatedLiked = repo.getLikedTracks().first().single()
            assertEquals("/data/art.jpg", updatedLiked.artworkUrl)
            assertEquals(firstLiked.likedAt, updatedLiked.likedAt)

            // addListeningTime ignores non-positive values
            repo.addListeningTime("2026-10-02", 2026, 10, 2, 6, 0L)
            repo.addListeningTime("2026-10-02", 2026, 10, 2, 6, -10L)
            assertNull(dao.getDailyStatSync("2026-10-02"))

            // seedSampleAnalyticsForYear creates sessions whose endTime - startTime == durationSeconds * 1000L
            // and whose startTime stays on session.date
            repo.seedSampleAnalyticsForYear(2025)
            val seeded = dao.getSessionsForYear(2025).first()
            val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            assertTrue(seeded.isNotEmpty())
            assertTrue(seeded.all { it.endTime - it.startTime == it.durationSeconds * 1000L })
            assertTrue(seeded.all { fmt.format(java.util.Date(it.startTime)) == it.date })
        } finally {
            db.close()
        }
    }

    @Test fun titleSanitizationAndFuzzyMatchingHandleYouTubeNoise() {
        assertEquals("Kesariya", GenreTags.sanitizeTitle("Kesariya (From \"Brahmastra\") [Official Video]"))
        assertEquals("Blinding Lights", GenreTags.sanitizeTitle("Blinding Lights (Official Audio) - Remastered"))
        assertTrue(GenreTags.titlesMatch("Kesariya", "Kesariya (From \"Brahmastra\")"))
        assertTrue(GenreTags.titlesMatch("Blinding Lights", "Blinding Lights (Official Video)"))
        assertTrue(GenreTags.artistsMatch("Arijit Singh & Pritam", "Pritam, Arijit Singh"))
        assertTrue(GenreTags.artistsMatch("The Weeknd - Topic", "The Weeknd"))
        assertEquals("Bollywood", MusicGenreResolver.parseItunesGenre(
            JSONObject("""{"results":[{"trackName":"Kesariya","artistName":"Pritam & Arijit Singh","primaryGenreName":"Bollywood"}]}"""),
            "Arijit Singh, Pritam",
            "Kesariya (From \"Brahmastra\") [Official Video]"
        ))
        assertEquals("Pop", MusicGenreResolver.parseItunesArtistGenre(
            JSONObject("""{"results":[{"artistName":"Taylor Swift","primaryGenreName":"Pop"}]}"""),
            "Taylor Swift",
            "Unknown Track"
        ))
    }

    @Test fun deezerParsingAndMetadataHintsResolveAccurately() {
        val searchJson = JSONObject(
            """{"data":[{"title":"Tum Hi Ho","artist":{"name":"Arijit Singh"},"album":{"id":4242}}]}"""
        )
        assertEquals(4242L, com.example.tracker.DeezerSearchApi.findMatchingAlbumId(searchJson, "Arijit Singh, Mithoon", "Tum Hi Ho (Official Video)"))
        val albumJson = JSONObject("""{"genre_id":132,"genres":{"data":[{"id":81,"name":"Indian"}]}}""")
        val (genre, fallbackId) = com.example.tracker.DeezerSearchApi.extractAlbumGenre(albumJson, "Tum Hi Ho")
        assertEquals("Bollywood", genre)
        assertNull(fallbackId)

        assertEquals("Phonk", MusicGenreResolver.parseMetadataGenre("Drift Phonk", "Murder in My Mind"))
        assertNull(MusicGenreResolver.parseMetadataGenre("Other", "Song"))
        assertEquals("Bollywood", GenreClassifier.classify("Arijit Singh", "Some Song", ""))
        assertEquals("Punjabi", GenreClassifier.classify("Diljit Dosanjh", "Lover", ""))
        assertEquals("K-Pop", GenreClassifier.classify("NewJeans", "Super Shy", ""))
    }

    @Test fun genreScanUsesAllHistoryAndOnlyQueuesNewKeysAfterCompletion() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val repo = MusicTrackerRepository(db.musicTrackerDao(), db)
            repeat(81) { index ->
                val id = repo.startSession(
                    "2026-10-05", 2026, 10, "Song $index", "Artist", null, "Other",
                    null, "com.google.android.apps.youtube.music"
                )
                repo.updateSession(id, 10_000L, 60L, null, true)
            }
            val first = repo.getUnclassifiedTracksSync()
            assertEquals(81, first.size)
            assertTrue(repo.hasPendingScan())
            first.forEach { repo.recordAttempt(it.trackKey, "initial") }
            assertEquals(81, repo.scanCounts("initial").checked)
            assertTrue(!repo.hasPendingScan())
            assertTrue(repo.getUnclassifiedTracksSync().isEmpty())
            assertEquals(81, repo.getUnclassifiedTracksSync(true, "manual").size)
            assertTrue(repo.getUnclassifiedTracksSync(true, "initial").isEmpty())
            var queued = 0
            val tracker = MusicTrackerRepository(db.musicTrackerDao(), db) { queued++ }
            for (title in listOf("Song 0", "New Song")) {
                val id = tracker.startSession("2026-12-01", 2026, 12, title, "Artist", null, "Other", null, "music")
                tracker.updateSession(id, 10_000L, 6L, null)
                tracker.updateSession(id, 15_000L, 11L, null, true)
            }
            assertEquals(1, queued)
            assertEquals("New Song", repo.getUnclassifiedTracksSync().single().title)
            val history = repo.getTopTracksForGenre("0001-01-01", "9999-12-31", "Other", Int.MAX_VALUE)
            assertEquals(82, history.first().size)
            repo.updateUnclassifiedSessionsForTrack("Artist", "New Song", "Pop")
            assertTrue(repo.getUnclassifiedTracksSync().isEmpty())
            assertEquals(81, history.first().size)
        } finally {
            db.close()
        }
    }

    @Test fun backfillUpdatesOnlyUnclassifiedAndPreservesManual() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.musicTrackerDao()
            val repo = MusicTrackerRepository(dao, db)
            val s1 = repo.startSession("2026-10-05", 2026, 10, "Song A", "Artist A", null, "Other", null, "com.google.android.apps.youtube.music")
            val s2 = repo.startSession("2026-10-05", 2026, 10, "Song B", "Artist B", null, "Other", null, "com.google.android.apps.youtube.music")
            repo.updateSession(s1, 10_000L, 60L, null, true)
            repo.updateSession(s2, 20_000L, 60L, null, true)
            repo.setManualGenre("Artist B", "Song B", "Other")

            val unclassified = repo.getUnclassifiedTracksSync()
            assertEquals("Song A", unclassified.single().title)
            assertEquals(1, repo.updateUnclassifiedSessionsForTrack("Artist A", "Song A", "Pop"))
            assertEquals(0, repo.updateUnclassifiedSessionsForTrack("Artist B", "Song B", "Pop"))
            assertEquals("Pop", dao.getSessionById(s1)?.genre)
            assertEquals("Other", dao.getSessionById(s2)?.genre)
        } finally {
            db.close()
        }
    }

    @Test fun onlineGenreUnifiesOfflinePlaysAndSurvivesReplay() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.musicTrackerDao()
            val repo = MusicTrackerRepository(dao, db)
            suspend fun play(artist: String) =
                repo.startSession("2026-10-05", 2026, 10, "Song", artist, null, "Pop", null, "player")
            val offline = play("Artist - Topic")
            repo.updateSession(offline, 100_000L, 60L, null, true)
            val before = dao.getSessionById(offline)!!
            val other = play("Someone else")
            val key = GenreTags.trackKey("Artist", "Song")!!
            dao.putResolvedGenreIfNotManual(ResolvedGenreEntity(key, "Rock", 0.9, "v3_itunes", 1L))
            assertEquals(before.copy(genre = "Rock"), dao.getSessionById(offline))
            assertEquals("Pop", dao.getSessionById(other)?.genre)
            val replay = play("Artist")
            assertEquals("Rock", dao.getSessionById(replay)?.genre)
            assertEquals("Rock", repo.updateSessionGenre(replay, "Pop"))
            assertEquals("Rock", repo.updateSessionDetails(replay, "Song", "Artist", "", "Pop"))
            val pending = play("")
            repo.updateSessionArtist(pending, "Artist")
            assertEquals(key, dao.getSessionById(pending)?.trackKey)
            assertEquals("Rock", dao.getSessionById(pending)?.genre)
            assertEquals(4, dao.getAllSessionsSync().size)
        } finally {
            db.close()
        }
    }
}
