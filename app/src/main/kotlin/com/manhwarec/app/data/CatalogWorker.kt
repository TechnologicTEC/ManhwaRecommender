package com.manhwarec.app.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.manhwarec.app.graph
import com.manhwarec.catalog.SyncResult
import kotlinx.coroutines.flow.Flow
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.concurrent.TimeUnit

/** Checks for a new catalogue and downloads it if it changed. */
class CatalogWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = applicationContext.graph
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        val result = graph.catalog.sync(force = inputData.getBoolean(KEY_FORCE, false))
        val ok = result !is SyncResult.Failed
        // A new catalogue may now have series you kept as MangaUpdates-only.
        val upgraded = if (result is SyncResult.Installed) runCatching { graph.library.upgradeMangaUpdatesOnly(graph.catalog) }.getOrNull() else null
        val message = listOfNotNull(describe(result), upgraded).joinToString(" ")
        graph.prefs.recordCheck(System.currentTimeMillis(), message, ok)
        // Read the new catalogue now (and save its quick-start snapshot), so the next list doesn't wait for it.
        if (result is SyncResult.Installed) graph.recs.warmUp()
        // The nightly check tries again later on network trouble; "Refresh now" reports at once.
        if (!manual && result is SyncResult.Failed && result.reason != SyncResult.FailReason.NO_MANIFEST && runAttemptCount < 3) {
            return Result.retry()
        }
        return Result.success(workDataOf(KEY_MESSAGE to message))
    }

    companion object {
        const val KEY_MANUAL = "manual"
        const val KEY_FORCE = "force"
        const val KEY_MESSAGE = "message"

        fun describe(r: SyncResult): String = when (r) {
            is SyncResult.UpToDate -> "Already up to date (built ${dateTime(r.manifest.builtAt)})."
            is SyncResult.Installed -> "Downloaded the catalogue built ${dateTime(r.manifest.builtAt)}: ${r.manifest.series} series."
            is SyncResult.WrongFormat ->
                if (r.newer) "The published catalogue uses a newer format than this app reads. Update the app to get it; your current catalogue still works."
                else "The published catalogue uses an older format. The next nightly build will fix that; your current catalogue still works."
            is SyncResult.Failed -> when (r.reason) {
                SyncResult.FailReason.NO_MANIFEST -> "Couldn't reach the catalogue (no internet connection, or it hasn't been published yet)."
                SyncResult.FailReason.MISMATCH -> "The download didn't check out (it may be being updated right now). Try again in a few minutes."
                SyncResult.FailReason.DOWNLOAD -> "Download failed (${r.detail}). Your current catalogue is unchanged."
            }
        }

        fun dateTime(ms: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))
    }
}

object CatalogScheduler {
    private const val NIGHTLY = "catalog-nightly"
    const val NOW = "catalog-now"

    /** Once a night (around 4 am), only on Wi-Fi or another unmetered network and when the battery isn't low. */
    fun scheduleNightly(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .setRequiresBatteryNotLow(true)
            .build()
        val request = PeriodicWorkRequestBuilder<CatalogWorker>(24, TimeUnit.HOURS, 3, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setInitialDelay(delayUntilHour(4), TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(NIGHTLY, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** "Refresh data now": any network connection, since you asked for it. */
    fun refreshNow(context: Context, force: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<CatalogWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf(CatalogWorker.KEY_MANUAL to true, CatalogWorker.KEY_FORCE to force))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, request)
    }

    fun refreshNowInfo(context: Context): Flow<List<WorkInfo>> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(NOW)

    private fun delayUntilHour(hour: Int): Long {
        val now = Calendar.getInstance()
        val next = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (!after(now)) add(Calendar.DAY_OF_MONTH, 1)
        }
        return next.timeInMillis - now.timeInMillis
    }
}
