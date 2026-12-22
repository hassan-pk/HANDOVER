package com.handover.core.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import com.handover.core.common.result.Outcome
import com.handover.core.data.organization.OrganizationRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

internal class WorkManagerSyncScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : SyncScheduler {

    private val workManager: WorkManager get() = WorkManager.getInstance(context)

    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    override fun requestPull() {
        val request = OneTimeWorkRequestBuilder<PullSyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        // A pull already waiting covers this request.
        enqueue(WORK_PULL, ExistingWorkPolicy.KEEP, request)
    }

    override fun requestPush() {
        val request = OneTimeWorkRequestBuilder<OutboxWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        // Appended, so a command queued while a drain is finishing is still sent.
        enqueue(WORK_PUSH, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /**
     * Work that failed waits before it runs again, up to hours after a spell of bad signal, and
     * would hold back everything queued behind it. A new request means that something happened
     * (a new command, a refresh, the user came back), so it replaces such work and runs at once.
     */
    private fun enqueue(name: String, policy: ExistingWorkPolicy, request: OneTimeWorkRequest) {
        val existing = workManager.getWorkInfosForUniqueWork(name)
        existing.addListener(
            {
                val infos = runCatching { existing.get() }.getOrDefault(emptyList())
                val isWaitingToRetry = infos.any { it.state == WorkInfo.State.ENQUEUED && it.runAttemptCount > 0 }
                workManager.enqueueUniqueWork(name, if (isWaitingToRetry) ExistingWorkPolicy.REPLACE else policy, request)
            },
            Runnable::run,
        )
    }

    override fun startPeriodicSync() {
        val request = PeriodicWorkRequestBuilder<PullSyncWorker>(PERIODIC_MINUTES, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .addTag(TAG)
            .build()
        workManager.enqueueUniquePeriodicWork(WORK_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    override fun cancelAll() {
        workManager.cancelAllWorkByTag(TAG)
    }

    private companion object {
        const val TAG = "handover-sync"
        const val WORK_PULL = "pull-sync"
        const val WORK_PUSH = "outbox"
        const val WORK_PERIODIC = "pull-sync-periodic"
        const val BACKOFF_SECONDS = 30L
        const val PERIODIC_MINUTES = 15L
    }
}

/**
 * Pulls the active organization's changes into Room. What is still queued goes first, so that the
 * periodic run also sends it: a drain that waits for its next attempt never waits longer than that.
 */
class PullSyncWorker(
    context: Context,
    params: WorkerParameters,
    private val organizationRepository: OrganizationRepository,
    private val outboxProcessor: OutboxProcessor,
    private val pullSyncer: PullSyncer,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val organizationId = organizationRepository.observeActiveMembership().first()?.organizationId
            ?: return Result.success() // signed out or no organization: nothing to pull
        var hasNews = false
        if (outboxProcessor.drain { hasNews = true } == DrainResult.NoSession) return tryAgain()
        return when (pullSyncer.sync(organizationId, maxAge = PullSyncer.RECENT.takeUnless { hasNews })) {
            is Outcome.Success -> Result.success()
            is Outcome.Failure -> tryAgain()
        }
    }

    private fun tryAgain(): Result = if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()

    private companion object {
        const val MAX_ATTEMPTS = 5
    }
}

/**
 * Drains the outbox, then pulls so the screens show the server's version of what was sent. When
 * nothing was sent, a pull that just ran is enough.
 */
class OutboxWorker(
    context: Context,
    params: WorkerParameters,
    private val organizationRepository: OrganizationRepository,
    private val outboxProcessor: OutboxProcessor,
    private val pullSyncer: PullSyncer,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        var hasNews = false
        val drained = outboxProcessor.drain { hasNews = true }
        if (drained == DrainResult.NoSession) return Result.retry()
        organizationRepository.observeActiveMembership().first()?.organizationId
            ?.let { pullSyncer.sync(it, maxAge = PullSyncer.RECENT.takeUnless { hasNews }) }
        return when (drained) {
            DrainResult.Drained -> Result.success()
            // Exponential backoff from the request's criteria.
            DrainResult.RetryLater, DrainResult.NoSession -> Result.retry()
        }
    }
}

/**
 * Creates the sync workers with their dependencies. Installed by the application's WorkManager
 * configuration (the default initializer is disabled in the app manifest).
 */
@Singleton
class HandoverWorkerFactory @Inject internal constructor(
    private val organizationRepository: Provider<OrganizationRepository>,
    private val pullSyncer: Provider<PullSyncer>,
    private val outboxProcessor: Provider<OutboxProcessor>,
) : WorkerFactory() {
    override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker? =
        when (workerClassName) {
            PullSyncWorker::class.java.name ->
                PullSyncWorker(appContext, workerParameters, organizationRepository.get(), outboxProcessor.get(), pullSyncer.get())
            OutboxWorker::class.java.name ->
                OutboxWorker(appContext, workerParameters, organizationRepository.get(), outboxProcessor.get(), pullSyncer.get())
            else -> null
        }
}
