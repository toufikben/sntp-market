package dz.sntp.market.notify

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dz.sntp.market.SntpApp
import dz.sntp.market.data.repo.PendingVotes
import dz.sntp.market.widget.StatusWidgetProvider

/**
 * Drains the offline vote queue the moment a connection exists, instead of
 * waiting for the trader to reopen the app.
 *
 * A vote typed inside the market is worth most in the next hour - the server
 * drops anything older than three - and the market has no signal by design.
 * The queue used to flush only on the next refresh or the next morning's
 * worker, so a trader who voted at 09:00 and never reopened the app lost the
 * vote to expiry. Constrained to a connected network, so WorkManager holds it
 * until the phone leaves the dead zone and then runs it on its own.
 */
class PendingFlushWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (PendingVotes.count(applicationContext) == 0) return Result.success()
        val sent = runCatching { SntpApp.instance.voteRepository.flushPending() }
            .getOrDefault(0)
        if (sent > 0) {
            // The widget shows the same cached row the screen does; a vote that
            // just landed can change today's verdict under it.
            runCatching { StatusWidgetProvider.updateAll(applicationContext) }
        }
        // Anything still queued means the connection could not carry it; retry
        // is the constraint's job, not a tight loop's.
        return if (PendingVotes.count(applicationContext) == 0) {
            Result.success()
        } else {
            Result.retry()
        }
    }

    companion object {
        const val NAME = "sntp-pending-flush"

        /**
         * Asks for a flush when connectivity returns. KEEP, not REPLACE: a vote
         * enqueued while a flush is already scheduled must not cancel the run
         * that is about to drain it.
         */
        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<PendingFlushWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                NAME,
                ExistingWorkPolicy.KEEP,
                request,
            )
        }
    }
}
