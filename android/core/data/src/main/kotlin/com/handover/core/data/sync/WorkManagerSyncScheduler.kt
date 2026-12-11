package com.handover.core.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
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
        workManager.enqueueUniqueWork(WORK_PULL, ExistingWorkPolicy.KEEP, request)
    }

    override fun requestPush() {
        val request = OneTimeWorkRequestBuilder<OutboxWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        // Appended, so a command queued while a drain is finishing is still sent.
        workManager.enqueueUniqueWork(WORK_PUSH, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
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

/** Pulls the active organization's changes into Room. */
class PullSyncWorker(
    context: Context,
    params: WorkerParameters,
    private val organizationRepository: OrganizationRepository,
    private val pullSyncer: PullSyncer,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val organizationId = organizationRepository.observeActiveMembership().first()?.organizationId
            ?: return Result.success() // signed out or no organization: nothing to pull
        return when (pullSyncer.sync(organizationId)) {
            is Outcome.Success -> Result.success()
            is Outcome.Failure -> if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 5
    }
}

/** Drains the outbox, then pulls so the screens show the server's version of what was sent. */
class OutboxWorker(
    context: Context,
    params: WorkerParameters,
    private val organizationRepository: OrganizationRepository,
    private val outboxProcessor: OutboxProcessor,
    private val pullSyncer: PullSyncer,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val drained = outboxProcessor.drain()
        organizationRepository.observeActiveMembership().first()?.organizationId?.let { pullSyncer.sync(it) }
        return when (drained) {
            DrainResult.Drained -> Result.success()
            // Exponential backoff from the request's criteria.
            DrainResult.RetryLater -> Result.retry()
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
            PullSyncWorker::class.java.name -> PullSyncWorker(appContext, workerParameters, organizationRepository.get(), pullSyncer.get())
            OutboxWorker::class.java.name ->
                OutboxWorker(appContext, workerParameters, organizationRepository.get(), outboxProcessor.get(), pullSyncer.get())
            else -> null
        }
}
