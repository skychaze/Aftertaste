package com.example

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.data.AppDatabase
import com.example.data.MusicTrackerRepository
import com.example.tracker.MusicTrackerEngine
import com.example.tracker.GenreScanWorker
import com.example.update.AppUpdateManager
import com.example.update.UiBundleManager

class YTTrackerApplication : Application(), ImageLoaderFactory {

    lateinit var database: AppDatabase
        private set

    lateinit var repository: MusicTrackerRepository
        private set

    lateinit var trackerEngine: MusicTrackerEngine
        private set

    lateinit var updateManager: AppUpdateManager
        private set

    lateinit var uiBundleManager: UiBundleManager
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        database = AppDatabase.getInstance(this)
        repository = MusicTrackerRepository(database.musicTrackerDao(), database) {
            GenreScanWorker.enqueue(this)
        }
        trackerEngine = MusicTrackerEngine.getInstance(this, repository)
        updateManager = AppUpdateManager(this)
        updateManager.onAppStart()
        uiBundleManager = UiBundleManager(this)
        uiBundleManager.prepareForLaunch()
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .allowRgb565(true)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil_cache"))
                    .maxSizeBytes(32L * 1024L * 1024L)
                    .build()
            }
            .respectCacheHeaders(false)
            .build()

    companion object {
        lateinit var instance: YTTrackerApplication
            private set
    }
}
