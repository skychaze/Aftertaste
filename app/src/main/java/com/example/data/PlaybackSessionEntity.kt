package com.example.data

import com.example.tracker.GenreTags
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "playback_sessions",
    indices = [
        Index(value = ["date", "startTime"]),
        Index(value = ["year", "month", "startTime"]),
        Index(value = ["genre", "date"]),
        Index(value = ["endTime"]),
        Index(value = ["trackKey"])
    ]
)
data class PlaybackSessionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val date: String, // Format: YYYY-MM-DD
    val year: Int,
    val month: Int,
    val startTime: Long,
    val endTime: Long = startTime,
    val durationSeconds: Long = 0L,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val genre: String? = null,
    val artworkUrl: String? = null,
    // Number of times the track was played within this session (loops absorbed
    // into the session increment this instead of creating duplicate rows)
    val playCount: Int = 1,
    val sourcePackage: String = "com.google.android.apps.youtube.music",
    val dailyDurations: String? = null,
    val isOpen: Boolean = true,
    val trackKey: String? = GenreTags.trackKey(artist, title)
)
