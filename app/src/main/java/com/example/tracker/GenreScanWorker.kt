package com.example.tracker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import com.example.YTTrackerApplication
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

class GenreScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as YTTrackerApplication
        return try {
            val updated = MusicGenreResolver.backfillUnclassifiedGenres(app, app.repository) { done, total ->
                setProgress(workDataOf("processed" to done, "total" to total))
            }
            Result.success(workDataOf("updated" to updated))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            android.util.Log.w(NAME, "Genre scan interrupted", error)
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val NAME = "genre-scan"

        fun enqueue(context: Context) = WorkManager.getInstance(context).enqueueUniqueWork(
            NAME,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<GenreScanWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
        )

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "daily-genre-check",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<DailyGenreCheck>(1, TimeUnit.DAYS)
                    .setInitialDelay(1, TimeUnit.DAYS)
                    .build()
            )
        }
    }
}

// Route scheduled and interactive scans through the same unique work, even after process death.
class DailyGenreCheck(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        GenreScanWorker.enqueue(applicationContext).await()
        return Result.success()
    }
}
