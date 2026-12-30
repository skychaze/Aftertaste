package com.example.tracker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.YTTrackerApplication
import kotlinx.coroutines.CancellationException

class GenreScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as YTTrackerApplication
        return try {
            val (checked, updated) = MusicGenreResolver.backfillUnclassifiedGenres(
                app, app.repository, id.toString(), inputData.getBoolean("manual", false)
            ) { done, total ->
                setProgress(workDataOf("processed" to done, "total" to total))
            }
            Result.success(workDataOf("updated" to updated, "checked" to checked))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            android.util.Log.w(NAME, "Genre scan interrupted", error)
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val NAME = "genre-scan"

        suspend fun onOpen(app: YTTrackerApplication) {
            WorkManager.getInstance(app).cancelUniqueWork("daily-genre-check")
            if (app.repository.hasPendingScan()) enqueue(app)
        }

        fun enqueue(context: Context, manual: Boolean = false) = WorkManager.getInstance(context).enqueueUniqueWork(
            NAME,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<GenreScanWorker>()
                .setInputData(workDataOf("manual" to manual))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
        )

    }
}
