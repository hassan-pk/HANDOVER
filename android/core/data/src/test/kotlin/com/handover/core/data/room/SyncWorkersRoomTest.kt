package com.handover.core.data.room

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.data.assetDto
import com.handover.core.data.sync.HandoverWorkerFactory
import com.handover.core.data.sync.OutboxWorker
import com.handover.core.data.sync.PullSyncWorker
import com.handover.core.data.sync.WorkManagerSyncScheduler
import com.handover.core.model.AssetDraft
import com.handover.core.model.SyncState
import java.time.Duration
import javax.inject.Provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The WorkManager side of sync under Robolectric: the workers built by [HandoverWorkerFactory] run
 * against the real Room-backed sync stack, and [WorkManagerSyncScheduler] is checked on a test
 * WorkManager (unique work, network constraint, cancellation).
 */
@RunWith(AndroidJUnit4::class)
class SyncWorkersRoomTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val h = RoomSyncHarness()
    private val factory = HandoverWorkerFactory(Provider { h.organizations }, Provider { h.pullSyncer }, Provider { h.processor })

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor(SynchronousExecutor()).setWorkerFactory(factory).build(),
        )
    }

    @After
    fun tearDown() {
        WorkManagerTestInitHelper.closeWorkDatabase()
        h.close()
    }

    private inline fun <reified W : ListenableWorker> worker(runAttemptCount: Int = 0): W =
        TestListenableWorkerBuilder<W>(context).setWorkerFactory(factory).setRunAttemptCount(runAttemptCount).build()

    private suspend fun createOffline(): String =
        (h.repository.createAsset(AssetDraft(name = "Laptop", category = "IT"), emptyList()) as Outcome.Success).value

    @Test
    fun outboxWorkerAsksForARetryWhileOfflineAndKeepsTheEntry() = runTest {
        val key = createOffline()

        val result = worker<OutboxWorker>().doWork()

        assertEquals(ListenableWorker.Result.retry(), result)
        assertEquals(1, h.outboxDao.pendingCount())
        assertEquals(SyncState.Pending, h.repository.observeAssetDetails(key).first()?.asset?.syncState)
    }

    @Test
    fun outboxWorkerSucceedsOnceSentAndThenPulls() = runTest {
        val key = createOffline()
        h.serverAcceptsCreates()
        h.server.assets = listOf(assetDto("other", updatedAt = "2026-12-11T10:00:00+00:00"))

        val result = worker<OutboxWorker>().doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(0, h.outboxDao.pendingCount())
        assertEquals(SyncState.Recorded, h.repository.observeAssetDetails(key).first()?.asset?.syncState)
        // The pull after the drain brought in the other device's asset.
        assertTrue(h.server.assetRequests.isNotEmpty())
        assertEquals("Asset other", h.assetDao.getAsset("client-other")?.name)
    }

    @Test
    fun outboxWorkerSucceedsWhenTheOnlyEntryFailedForGood() = runTest {
        createOffline()
        h.server.createResult = { Outcome.Failure(AppError.Rule(RuleCode.AssetTagTaken)) }

        // A business-rule failure waits for the user: no point in WorkManager retrying it.
        assertEquals(ListenableWorker.Result.success(), worker<OutboxWorker>().doWork())
        assertEquals(1, h.outboxDao.observeFailed().first().size)
    }

    @Test
    fun pullWorkerRetriesThenGivesUpAfterFiveAttempts() = runTest {
        h.server.failAssets = AppError.Network

        assertEquals(ListenableWorker.Result.retry(), worker<PullSyncWorker>(runAttemptCount = 0).doWork())
        assertEquals(ListenableWorker.Result.retry(), worker<PullSyncWorker>(runAttemptCount = 4).doWork())
        assertEquals(ListenableWorker.Result.failure(), worker<PullSyncWorker>(runAttemptCount = 5).doWork())
    }

    @Test
    fun pullWorkerDoesNothingWithoutAnOrganization() = runTest {
        h.organizations.memberships.value = emptyList()

        assertEquals(ListenableWorker.Result.success(), worker<PullSyncWorker>().doWork())
        assertTrue(h.server.assetRequests.isEmpty())
    }

    @Test
    fun scheduledWorkWaitsForANetworkAndRunsWhenOneIsAvailable() = runTest {
        val key = createOffline()
        h.serverAcceptsCreates()
        val workManager = WorkManager.getInstance(context)
        val scheduler = WorkManagerSyncScheduler(context)

        scheduler.requestPush()
        val queued = workManager.getWorkInfosForUniqueWork("outbox").get().single()
        assertEquals(WorkInfo.State.ENQUEUED, queued.state)
        assertEquals(NetworkType.CONNECTED, queued.constraints.requiredNetworkType)
        assertEquals(1, h.outboxDao.pendingCount())

        WorkManagerTestInitHelper.getTestDriver(context)!!.setAllConstraintsMet(queued.id)

        // CoroutineWorker runs on a background dispatcher: wait (in real time) for it to finish.
        val finished = withContext(Dispatchers.Default) {
            withTimeout(10_000) { workManager.getWorkInfoByIdFlow(queued.id).first { it?.state?.isFinished == true } }
        }
        assertEquals(WorkInfo.State.SUCCEEDED, finished?.state)
        assertEquals(0, h.outboxDao.pendingCount())
        assertEquals(SyncState.Recorded, h.repository.observeAssetDetails(key).first()?.asset?.syncState)
    }

    @Test
    fun pullRequestsAreCoalescedAndPeriodicSyncIsScheduledOnce() {
        val workManager = WorkManager.getInstance(context)
        val scheduler = WorkManagerSyncScheduler(context)

        scheduler.requestPull()
        scheduler.requestPull()
        scheduler.startPeriodicSync()
        scheduler.startPeriodicSync()

        assertEquals(1, workManager.getWorkInfosForUniqueWork("pull-sync").get().size)
        val periodic = workManager.getWorkInfosForUniqueWork("pull-sync-periodic").get().single()
        assertEquals(15 * 60 * 1000L, periodic.periodicityInfo?.repeatIntervalMillis)
        assertEquals(NetworkType.CONNECTED, periodic.constraints.requiredNetworkType)
    }

    @Test
    fun pushRequestsAreChainedSoNoneIsLost() {
        val workManager = WorkManager.getInstance(context)
        val scheduler = WorkManagerSyncScheduler(context)

        scheduler.requestPush()
        scheduler.requestPush()

        val chain = workManager.getWorkInfosForUniqueWork("outbox").get()
        assertEquals(2, chain.size)
        assertEquals(setOf(WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED), chain.map { it.state }.toSet())
    }

    @Test
    fun cancelAllStopsEverySyncJob() {
        val workManager = WorkManager.getInstance(context)
        val scheduler = WorkManagerSyncScheduler(context)
        scheduler.requestPull()
        scheduler.requestPush()
        scheduler.startPeriodicSync()

        scheduler.cancelAll()

        val all = listOf("pull-sync", "outbox", "pull-sync-periodic").flatMap { workManager.getWorkInfosForUniqueWork(it).get() }
        assertEquals(3, all.size)
        assertTrue(all.all { it.state == WorkInfo.State.CANCELLED })
    }

    @Test
    fun aNewRequestReplacesWorkThatWaitsForItsNextAttempt() = runTest {
        // One bar of signal: the drain runs, fails and waits. The answer to the user's next tap must not wait with it.
        createOffline()
        val workManager = WorkManager.getInstance(context)
        val scheduler = WorkManagerSyncScheduler(context)
        scheduler.requestPush()
        val first = workManager.getWorkInfosForUniqueWork("outbox").get().single().id
        WorkManagerTestInitHelper.getTestDriver(context)!!.setAllConstraintsMet(first)
        withContext(Dispatchers.Default) {
            withTimeout(10_000) { workManager.getWorkInfoByIdFlow(first).first { it?.state == WorkInfo.State.ENQUEUED && it.runAttemptCount > 0 } }
        }

        scheduler.requestPush()

        // The scheduler looks at the existing work before it answers.
        val now = withContext(Dispatchers.Default) {
            withTimeout(10_000) { workManager.getWorkInfosForUniqueWorkFlow("outbox").first { all -> all.isNotEmpty() && all.none { it.id == first } } }
        }.single()
        assertEquals(WorkInfo.State.ENQUEUED, now.state)
        assertEquals(0, now.runAttemptCount)
    }

    @Test
    fun thePeriodicPullSendsWhatIsQueuedFirst() = runTest {
        val key = createOffline()
        h.serverAcceptsCreates()

        assertEquals(ListenableWorker.Result.success(), worker<PullSyncWorker>().doWork())

        assertEquals(0, h.outboxDao.pendingCount())
        assertEquals(SyncState.Recorded, h.repository.observeAssetDetails(key).first()?.asset?.syncState)
    }

    @Test
    fun comingBackToTheAppPullsOnce() = runTest {
        // Home reads the data itself, and asks for a push; the app asks for a push and a pull.
        assertEquals(Outcome.Success(Unit), h.repository.refresh())
        assertEquals(ListenableWorker.Result.success(), worker<OutboxWorker>().doWork())
        assertEquals(ListenableWorker.Result.success(), worker<PullSyncWorker>().doWork())
        assertEquals(1, h.server.assetRequests.size)

        // The other way round: the background was first, and Home joins it.
        h.clock.advance(Duration.ofMinutes(5))
        worker<PullSyncWorker>().doWork()
        h.repository.refresh()
        assertEquals(2, h.server.assetRequests.size)

        h.clock.advance(Duration.ofSeconds(10))
        h.repository.refresh()
        assertEquals("the user pulled down", 3, h.server.assetRequests.size)
    }

    @Test
    fun whatWasSentIsAlwaysPulledBack() = runTest {
        h.repository.refresh()
        createOffline()
        h.serverAcceptsCreates()

        worker<OutboxWorker>().doWork()

        assertEquals(2, h.server.assetRequests.size)
    }

    @Test
    fun aPullIsNotSkippedAfterASignOut() = runTest {
        h.pullSyncer.sync("org-1")
        h.db.clearAllTables()

        h.repository.refresh()

        assertEquals(2, h.server.assetRequests.size)
    }

    @Test
    fun withoutASessionTheWorkersNeitherSendNorPullAndTryAgain() = runTest {
        val key = createOffline()
        h.sessions.result = Outcome.Failure(AppError.Unauthenticated)

        assertEquals(ListenableWorker.Result.retry(), worker<OutboxWorker>().doWork())
        assertEquals(ListenableWorker.Result.retry(), worker<PullSyncWorker>().doWork())

        assertTrue(h.server.createCalls.isEmpty())
        assertTrue(h.server.assetRequests.isEmpty())
        assertEquals(0, h.outboxDao.entriesForEntity(key).single().attempts)
    }
}
