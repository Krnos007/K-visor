package com.kronosempire.kvisor.trash

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TrashCleanupWorker(
    context: Context,
    parameters: WorkerParameters
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        withContext(Dispatchers.IO) {
            TrashStore.get(applicationContext).purgeExpired()
        }
        Result.success()
    } catch (_: Exception) {
        Result.retry()
    }
}
