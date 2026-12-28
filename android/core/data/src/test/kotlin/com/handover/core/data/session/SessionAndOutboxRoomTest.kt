package com.handover.core.data.session

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.handover.core.common.result.Outcome
import com.handover.core.common.time.Clock
import com.handover.core.data.DefaultLocalSessionData
import com.handover.core.data.FakeLocalOwnerStore
import com.handover.core.data.LocalSessionData
import com.handover.core.data.auth.DefaultAuthRepository
import com.handover.core.data.auth.DefaultOtherAccountData
import com.handover.core.data.auth.LocalDataOwner
import com.handover.core.data.auth.SessionState
import com.handover.core.data.room.RoomSyncHarness
import com.handover.core.data.sync.HandoverWorkerFactory
import com.handover.core.data.sync.OutboxWorker
import com.handover.core.data.sync.PullSyncWorker
import com.handover.core.database.LocalDataCleaner
import com.handover.core.database.RoomStoredAccounts
import com.handover.core.database.organization.MembershipEntity
import com.handover.core.database.organization.OrganizationEntity
import com.handover.core.database.outbox.OutboxState
import com.handover.core.model.AssetDraft
import com.handover.core.model.HandoverDraft
import com.handover.core.model.HandoverIntent
import com.handover.core.model.SyncState
import com.handover.core.network.NetworkConfig
import com.handover.core.network.remote.AssetRemoteDataSource
import com.handover.core.network.session.SessionGate
import com.handover.core.testing.data.FakeActiveOrganizationStore
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import io.github.jan.supabase.storage.Storage
import io.github.jan.supabase.storage.resumable.MemoryResumableCache
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import java.io.File
import java.io.IOException
import java.lang.reflect.Proxy
import java.time.Instant
import java.util.Collections
import javax.inject.Provider
import kotlin.time.Clock as KotlinClock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

/**
 * Queued work, the workers and the session together: the real outbox on Room, the real Supabase
 * clients with their session in the app's preferences, and the real reaction of supabase-kt to the
 * app going to the background. Only the server is scripted. It refuses the public key as ours does.
 */
@RunWith(AndroidJUnit4::class)
class SessionAndOutboxRoomTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val config = NetworkConfig("https://project.supabase.co", "anon-key", "")
    private val mia = SessionState.SignedIn("user-1", "mia@example.com")

    // ── The server ───────────────────────────────────────────────────────────

    private val requests: MutableList<HttpRequestData> = Collections.synchronizedList(mutableListOf())
    private val creates get() = requests.filter { it.url.encodedPath.endsWith("/rpc/create_asset") }
    private val HttpRequestData.token get() = headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")

    @Volatile
    private var isOnline = true

    @Volatile
    private var isRefreshRefused = false
    private val validTokens: MutableSet<String> = Collections.synchronizedSet(mutableSetOf("stored"))

    @Volatile
    private var beforeCreate: suspend () -> Unit = {}

    /** What the server answers instead of recording the asset with this key. */
    private val troubleWith: MutableMap<String, HttpStatusCode> = Collections.synchronizedMap(mutableMapOf())

    private val engine = MockEngine { request ->
        requests += request
        if (!isOnline) throw IOException("no network")
        val path = request.url.encodedPath
        when {
            path.endsWith("/auth/v1/token") && request.url.parameters["grant_type"] != "refresh_token" -> json(HttpStatusCode.OK, sessionOfBen())
            path.endsWith("/auth/v1/token") -> refresh()
            path.endsWith("/auth/v1/logout") -> json(HttpStatusCode.OK, "{}")
            request.token == "anon-key" ->
                json(HttpStatusCode.Unauthorized, """{"code":"42501","message":"permission denied for function create_asset","details":null}""")
            request.token !in validTokens -> json(HttpStatusCode.Unauthorized, """{"code":"PGRST303","message":"JWT expired","details":null}""")
            path.endsWith("/rpc/create_asset") -> {
                beforeCreate()
                val status = troubleWith[clientIdOf(request)]
                if (status != null) json(status, "try again later") else json(HttpStatusCode.OK, createdAsset(request))
            }
            path.endsWith("/rpc/team_overview") -> json(HttpStatusCode.OK, """{"organization_id":"org-1","members":[]}""")
            else -> json(HttpStatusCode.OK, "[]")
        }
    }

    private fun MockRequestHandleScope.json(status: HttpStatusCode, body: String): HttpResponseData =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun MockRequestHandleScope.refresh(): HttpResponseData {
        if (isRefreshRefused) {
            return json(HttpStatusCode.BadRequest, """{"code":400,"error_code":"refresh_token_not_found","msg":"Invalid Refresh Token"}""")
        }
        validTokens += "refreshed"
        return json(
            HttpStatusCode.OK,
            """{"access_token":"refreshed","refresh_token":"refresh-2","expires_in":3600,"token_type":"bearer",
               "user":{"id":"user-1","aud":"authenticated","email":"mia@example.com"}}""",
        )
    }

    private fun sessionOfBen(): String {
        validTokens += "ben"
        return """{"access_token":"ben","refresh_token":"refresh-ben","expires_in":3600,"token_type":"bearer",
            "user":{"id":"user-2","aud":"authenticated","email":"ben@example.com"}}"""
    }

    private fun clientIdOf(request: HttpRequestData): String {
        val body = String((request.body as OutgoingContent.ByteArrayContent).bytes())
        return h.json.parseToJsonElement(body).jsonObject.getValue("p").jsonObject.getValue("client_id").jsonPrimitive.content
    }

    private fun createdAsset(request: HttpRequestData): String {
        val clientId = clientIdOf(request)
        return """{"id":"srv-$clientId","organization_id":"org-1","client_id":"$clientId","asset_tag":"AST-1","name":"Laptop","category":"IT",
            "condition":"good","status":"available","qr_token":"Token_0123456789abcdefgh","created_at":"2026-12-11T10:00:01+00:00",
            "updated_at":"2026-12-11T10:00:01+00:00"}"""
    }

    // ── The phone ────────────────────────────────────────────────────────────

    private lateinit var app: SupabaseApp
    private val ownerStore = FakeLocalOwnerStore("user-1")

    /** The harness outlives a restart of the process, as the database does. */
    private val assetsOfTheRunningApp = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(AssetRemoteDataSource::class.java)) { _, method, arguments ->
        method.invoke(app.assets, *arguments)
    } as AssetRemoteDataSource
    private val h = RoomSyncHarness(connection = assetsOfTheRunningApp to SessionGate { app.sessions.ensureSession() })
    private val factory = HandoverWorkerFactory(Provider { h.organizations }, Provider { h.pullSyncer }, Provider { h.processor })
    private var whatClears: LocalSessionData = realLocalData()
    private val owner = LocalDataOwner(ownerStore, RoomStoredAccounts(h.db, Dispatchers.IO), h.outboxDao, h.unfinishedHandovers, { whatClears })

    private fun realLocalData(): LocalSessionData = DefaultLocalSessionData(
        LocalDataCleaner(h.db, Dispatchers.IO), FakeActiveOrganizationStore(), h.scheduler, h.processor, h.pullSyncer, h.files, h.handoverFiles,
    )

    private var activity: ActivityController<Activity>? = null
    private val background = CoroutineScope(Dispatchers.Default)

    private val sessionStore get() = app.publicClient.auth.sessionManager
    private val status get() = app.publicClient.auth.sessionStatus.value

    /** The process starts and finds a session stored that expires [expiresIn] from now, or has expired. */
    private fun startApp(expiresIn: Duration) {
        // Only writes it, as an earlier process did.
        newApp(readsStoredSession = false)
        store(expiresIn)
        runBlocking { app.publicClient.close() }
        newApp()
    }

    private fun newApp(readsStoredSession: Boolean = true) {
        app = SupabaseApp(
            config, h.json, Clock { Instant.now() }, owner,
            { it.httpEngine = engine },
            {
                it.httpEngine = engine
                it.install(Storage) { resumable { cache = MemoryResumableCache() } }
            },
            {
                it.retryDelay = 100.milliseconds
                it.autoLoadFromStorage = readsStoredSession
            },
        )
    }

    private fun session(expiresIn: Duration) = UserSession(
        accessToken = "stored", refreshToken = "refresh-1", expiresIn = 3600, tokenType = "bearer",
        user = UserInfo(aud = "authenticated", id = "user-1", email = "mia@example.com"),
        expiresAt = KotlinClock.System.now() + expiresIn,
    )

    private fun store(expiresIn: Duration) {
        if (expiresIn < Duration.ZERO) validTokens -= "stored"
        run { sessionStore.saveSession(session(expiresIn)) }
    }

    /** Runs [block] while Android's main thread, which is this one, stays responsive. */
    private fun <T> run(block: suspend () -> T): T {
        val result = background.async { block() }
        waitUntil { result.isCompleted }
        return runBlocking { result.await() }
    }

    private fun waitUntil(condition: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!condition()) {
            check(System.nanoTime() < end) { "Timed out while the session is ${status.javaClass.simpleName}" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    /**
     * Signed in since the app was opened. supabase-kt follows the app into the background from then
     * on. A process that starts with a valid session does so only after its first refresh.
     */
    private fun openAppAndSignIn() {
        newApp()
        activity = Robolectric.buildActivity(Activity::class.java).setup()
        waitUntil { status is SessionStatus.NotAuthenticated }
        run { app.publicClient.auth.importSession(session(expiresIn = 1.hours)) }
        assertTrue(status is SessionStatus.Authenticated)
    }

    /** Pockets the phone. Android tells the app as a whole after a moment. */
    private fun leaveApp() {
        activity!!.pause().stop()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
        waitUntil { status == SessionStatus.Initializing }
    }

    private fun returnToApp() {
        activity!!.start().resume()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private inline fun <reified W : CoroutineWorker> runWorker(): ListenableWorker.Result {
        val worker = TestListenableWorkerBuilder<W>(context).setWorkerFactory(factory).build() as CoroutineWorker
        return run { worker.doWork() }
    }

    private fun createAsset(): String =
        run { (h.repository.createAsset(AssetDraft(name = "Laptop", category = "IT"), emptyList()) as Outcome.Success).value }

    private fun assertUntouched(key: String) {
        val entry = run { h.outboxDao.entriesForEntity(key) }.single()
        assertEquals(OutboxState.Pending, entry.state)
        assertEquals(0, entry.attempts)
        assertEquals(SyncState.Pending, syncState(key))
    }

    private fun syncState(key: String) = run { h.repository.observeAssetDetails(key).first()?.asset?.syncState }

    private fun authRepository() = DefaultAuthRepository(app.auth, owner, config)

    private fun sessionState() = run { authRepository().sessionState.first { it != SessionState.Loading } }

    @After
    fun tearDown() {
        runBlocking { app.publicClient.close() }
        activity?.close()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
        h.close()
        assertTrue("sent with the public key", requests.none { it.token == "anon-key" && "/auth/" !in it.url.encodedPath })
    }

    /**
     * What androidx.startup does before the app starts: tells the libraries where to keep the session
     * and how to follow the app's lifecycle. It does so once for good, but each test has an Android of its own.
     */
    @Before
    fun startLibraries() {
        val initializer = Class.forName("androidx.startup.AppInitializer")
        initializer.getDeclaredField("sInstance").apply { isAccessible = true }.set(null, null)
        val libraries = Bundle().apply {
            putString("com.russhwolf.settings.SettingsInitializer", "androidx.startup")
            putString("androidx.lifecycle.ProcessLifecycleInitializer", "androidx.startup")
        }
        initializer.getDeclaredMethod("discoverAndInitialize", Bundle::class.java).apply { isAccessible = true }
            .invoke(initializer.getMethod("getInstance", Context::class.java).invoke(null, context), libraries)
        context.getSharedPreferences("${context.packageName}_preferences", Context.MODE_PRIVATE).edit().clear().commit()
    }

    // ── What happens ─────────────────────────────────────────────────────────

    @Test
    fun workSavedBeforeThePhoneGoesIntoThePocketIsSentInTheUsersName() {
        openAppAndSignIn()
        val key = createAsset()
        leaveApp()

        assertEquals(ListenableWorker.Result.success(), runWorker<OutboxWorker>())

        assertEquals("stored", creates.single().token)
        assertEquals(SyncState.Recorded, syncState(key))
    }

    @Test
    fun hoursWithoutANetworkInTheBackgroundLoseNothing() {
        openAppAndSignIn()
        val first = createAsset()
        val second = createAsset()
        leaveApp()
        store(expiresIn = (-10).hours)
        isOnline = false

        // WorkManager may start although the network is not really there.
        repeat(7) { assertEquals(ListenableWorker.Result.retry(), runWorker<OutboxWorker>()) }
        assertEquals(ListenableWorker.Result.retry(), runWorker<PullSyncWorker>())
        assertUntouched(first)
        assertUntouched(second)
        assertTrue(creates.isEmpty())

        isOnline = true
        assertEquals(ListenableWorker.Result.success(), runWorker<OutboxWorker>())

        assertEquals(listOf("refreshed", "refreshed"), creates.map { it.token })
        assertEquals(SyncState.Recorded, syncState(first))
        assertEquals(SyncState.Recorded, syncState(second))
        // Nothing is sent a second time.
        assertEquals(ListenableWorker.Result.success(), runWorker<PullSyncWorker>())
        assertEquals(2, creates.size)
    }

    @Test
    fun aProcessStartedWithAnExpiredTokenKeepsTheUserAndSendsAfterTheRefresh() {
        isOnline = false
        startApp(expiresIn = (-2).hours)
        val key = createAsset()

        assertEquals(mia, sessionState())
        assertEquals(ListenableWorker.Result.retry(), runWorker<OutboxWorker>())
        waitUntil { status is SessionStatus.RefreshFailure }
        assertEquals(mia, sessionState())
        assertUntouched(key)

        // The worker runs while the library may still wait for its own next try.
        isOnline = true
        assertEquals(ListenableWorker.Result.success(), runWorker<OutboxWorker>())
        assertEquals(1, creates.size)
        assertEquals(SyncState.Recorded, syncState(key))
    }

    @Test
    fun comingBackToTheAppWithoutANetworkShowsNeitherASplashNorTheSignInPage() {
        openAppAndSignIn()
        val seen = Collections.synchronizedList(mutableListOf<SessionState>())
        val watching = background.launch { authRepository().sessionState.collect { seen += it } }
        waitUntil { seen.isNotEmpty() }
        leaveApp()
        store(expiresIn = (-1).hours)
        isOnline = false
        returnToApp()
        waitUntil { status is SessionStatus.RefreshFailure }

        isOnline = true
        waitUntil { status is SessionStatus.Authenticated }
        run { watching.cancelAndJoin() }
        assertEquals(listOf<SessionState>(mia), seen)
    }

    @Test
    fun aRefusedRefreshTokenSignsOutAndLeavesTheQueueAsItIs() {
        isRefreshRefused = true
        startApp(expiresIn = (-2).hours)
        val key = createAsset()

        assertEquals(ListenableWorker.Result.retry(), runWorker<OutboxWorker>())

        waitUntil { status is SessionStatus.NotAuthenticated }
        assertEquals(SessionState.SignedOut, sessionState())
        assertUntouched(key)
        assertTrue(creates.isEmpty())
    }

    @Test
    fun aSessionThatEndsBetweenTwoEntriesLeavesTheSecondUntouched() {
        startApp(expiresIn = 1.hours)
        val first = createAsset()
        val second = createAsset()
        beforeCreate = {
            // Ended from another device.
            validTokens -= "stored"
            isRefreshRefused = true
        }

        assertEquals(ListenableWorker.Result.retry(), runWorker<OutboxWorker>())

        assertEquals(SyncState.Recorded, syncState(first))
        assertUntouched(second)
        // The next run asks for a new session, is refused, and signs out.
        assertEquals(ListenableWorker.Result.retry(), runWorker<OutboxWorker>())
        assertUntouched(second)
        assertEquals(SessionState.SignedOut, sessionState())
    }

    @Test
    fun signingOutDuringASendLeavesNothingBehindAndSendsNothingMore() {
        startApp(expiresIn = 1.hours)
        createAsset()
        createAsset()
        val isSending = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<Unit>()
        beforeCreate = {
            isSending.complete(Unit)
            answer.await()
        }
        val sending = background.launch { h.processor.drain() }
        waitUntil { isSending.isCompleted }
        whatClears = object : LocalSessionData {
            override suspend fun clear() {
                sending.cancel() // what SyncScheduler.cancelAll() does to a running worker
                h.db.clearAllTables()
            }
        }

        run { authRepository().signOut() }
        answer.complete(Unit)
        run { sending.join() }

        assertEquals(1, creates.size)
        assertEquals(0, run { h.outboxDao.pendingCount() })
        assertNull(run { sessionStore.loadSessionOrNull() })
        assertEquals(SessionState.SignedOut, sessionState())

        createAsset()
        assertEquals(ListenableWorker.Result.retry(), runWorker<OutboxWorker>())
        assertEquals(1, creates.size)
    }

    @Test
    fun aRecordTheServerNeverAnswersForDoesNotHoldUpTheOthers() {
        startApp(expiresIn = 1.hours)
        for (status in listOf(408, 429, 503, 522)) {
            requests.clear()
            val stuck = createAsset()
            val other = createAsset()
            troubleWith[stuck] = HttpStatusCode.fromValue(status)

            // It could as well be the server: nothing else is asked of it in this run.
            assertEquals("$status", ListenableWorker.Result.retry(), runWorker<OutboxWorker>())
            assertEquals("$status", listOf(stuck), creates.map(::clientIdOf))
            assertUntouched(other)

            assertEquals("$status", ListenableWorker.Result.retry(), runWorker<OutboxWorker>())
            assertEquals("$status", SyncState.Recorded, syncState(other))
            repeat(6) { runWorker<OutboxWorker>() }
            assertEquals("$status", SyncState.Pending, syncState(stuck))
            assertEquals("$status", 1, creates.count { clientIdOf(it) == other })

            troubleWith.clear()
            assertEquals("$status", ListenableWorker.Result.success(), runWorker<OutboxWorker>())
            assertEquals("$status", SyncState.Recorded, syncState(stuck))
        }
    }

    // ── Someone else signs in ────────────────────────────────────────────────

    private val ben = SessionState.SignedIn("user-2", "ben@example.com")
    private fun otherAccountData() = DefaultOtherAccountData(app.auth, owner)

    private fun benSignsIn() {
        assertEquals(Outcome.Success(Unit), run { app.auth.signIn("ben@example.com", "password1") })
    }

    /** The server ended Mia's session. She did not sign out, so what she saved is still here. */
    private fun sessionOfMiaEnds() {
        isRefreshRefused = true
        startApp(expiresIn = (-2).hours)
        waitUntil { status is SessionStatus.NotAuthenticated }
        isRefreshRefused = false
    }

    private fun miaSignsIn() {
        validTokens += "stored"
        run { app.publicClient.auth.importSession(session(expiresIn = 1.hours)) }
    }

    @Test
    fun whoeverSignsInByWhateverWayNeverSendsTheWorkOfAnother() {
        val ways = mapOf<String, suspend () -> Unit>(
            // Also the way in after a sign-up through an invitation.
            "email" to { app.auth.signIn("ben@example.com", "password1") },
            "google" to { app.auth.signInWithGoogle("id-token", "nonce") },
            // A password reset or confirmation link brings a session, also while Mia is still signed in.
            "link" to {
                validTokens += "ben"
                app.publicClient.auth.importSession(session(1.hours).copy(accessToken = "ben", refreshToken = "refresh-ben", user = UserInfo(aud = "authenticated", id = "user-2", email = "ben@example.com")))
            },
        )
        startApp(expiresIn = 1.hours)
        waitUntil { status is SessionStatus.Authenticated }
        val key = createAsset()
        for ((way, signIn) in ways) {
            run { signIn() }
            // The workers are first: nobody has looked at the session yet.
            assertEquals(way, ListenableWorker.Result.retry(), runWorker<OutboxWorker>())
            assertEquals(way, ListenableWorker.Result.retry(), runWorker<PullSyncWorker>())
            assertEquals(way, SessionState.OtherAccount(unsentRecords = 1), sessionState())
            assertUntouched(key)
            assertTrue(way, requests.none { it.token == "ben" && "/rest/" in it.url.encodedPath })
            assertEquals(way, "user-1", ownerStore.localDataOwner.value)
        }
    }

    @Test
    fun theOtherPersonComesBackAndEverythingGoesOutOnce() {
        sessionOfMiaEnds()
        val key = createAsset()
        benSignsIn()
        assertEquals(SessionState.OtherAccount(1), sessionState())

        run { otherAccountData().keepAndSignOut() }
        assertEquals(SessionState.SignedOut, sessionState())
        assertUntouched(key)

        miaSignsIn()
        assertEquals(mia, sessionState())
        assertEquals(ListenableWorker.Result.success(), runWorker<OutboxWorker>())
        assertEquals(listOf("stored"), creates.map { it.token })
        assertEquals(SyncState.Recorded, syncState(key))
    }

    @Test
    fun afterTheConfirmedDeletionThePhoneIsTheNewPersons() {
        sessionOfMiaEnds()
        val old = createAsset()
        benSignsIn()
        assertEquals(SessionState.OtherAccount(1), sessionState())

        run { otherAccountData().delete() }

        assertEquals(ben, sessionState())
        assertNull(syncState(old))
        val new = createAsset()
        assertEquals(ListenableWorker.Result.success(), runWorker<OutboxWorker>())
        assertEquals(listOf("ben"), creates.map { it.token })
        assertEquals(SyncState.Recorded, syncState(new))
    }

    @Test
    fun withNothingUnsentTheOldDataGoesWithoutAQuestion() {
        startApp(expiresIn = 1.hours)
        val key = createAsset()
        assertEquals(ListenableWorker.Result.success(), runWorker<OutboxWorker>())
        run { app.publicClient.auth.clearSession() }
        assertEquals(SyncState.Recorded, syncState(key))

        benSignsIn()

        assertEquals(ben, sessionState())
        assertNull(syncState(key))
        assertEquals("user-2", ownerStore.localDataOwner.value)
    }

    @Test
    fun signingOutHereNeverDeletesWhatIsSomeoneElses() {
        sessionOfMiaEnds()
        val key = createAsset()
        benSignsIn()

        run { authRepository().signOut() }

        assertUntouched(key)
        assertEquals("user-1", ownerStore.localDataOwner.value)
    }

    @Test
    fun aSwitchOfPersonNeverShowsTheFirstOnesSessionAgain() {
        startApp(expiresIn = 1.hours)
        createAsset()
        val seen = Collections.synchronizedList(mutableListOf<SessionState>())
        val watching = background.launch { authRepository().sessionState.collect { seen += it } }
        waitUntil { seen.lastOrNull() == mia }

        benSignsIn()
        waitUntil { seen.last() is SessionState.OtherAccount }
        run { otherAccountData().delete() }
        waitUntil { seen.last() == ben }
        run { watching.cancelAndJoin() }

        assertEquals(1, seen.count { it == mia })
        val afterMia = seen.drop(seen.indexOf(mia) + 1)
        assertEquals(listOf(SessionState.Loading, SessionState.OtherAccount(1)), afterMia.take(2))
        assertTrue("$afterMia", afterMia.none { it == SessionState.SignedOut })
    }

    @Test
    fun deletingWaitsForWhatIsBeingSentSoNothingComesBack() {
        startApp(expiresIn = 1.hours)
        createAsset()
        createAsset()
        val isSending = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<Unit>()
        beforeCreate = {
            isSending.complete(Unit)
            answer.await()
        }
        val sending = background.launch { h.processor.drain() }
        waitUntil { isSending.isCompleted }
        benSignsIn()
        val deleting = background.launch { otherAccountData().delete() }
        Thread.sleep(100)
        assertTrue(deleting.isActive)

        answer.complete(Unit)
        run {
            deleting.join()
            sending.join()
        }

        assertEquals("only the one that was on its way, in its owner's name", listOf("stored"), creates.map { it.token })
        assertTrue(run { h.assetDao.observeAssets("org-1").first() }.isEmpty())
        assertEquals(ben, sessionState())
    }

    /** Mia began to hand something over and took a photo. */
    private fun beginHandover(assetKey: String? = "asset-1") = run {
        val photo = h.handovers.keepPhoto("draft-1", File("/cache/1.jpg"))
        HandoverDraft(
            "draft-1", HandoverIntent.HandOver, assetKey, receiverMemberId = null, locationId = null, condition = null, accessories = emptyList(),
            accessoriesPrefilled = false, photoPaths = listOf(photo), notes = "", step = 0,
        ).also { h.handovers.saveDraft(it) }
    }

    private fun storedDraft() = run { h.db.handoverDao().getDraft("draft-1") }

    @Test
    fun anUnfinishedHandoverIsKeptUntilItsPersonIsBack() {
        sessionOfMiaEnds()
        val draft = beginHandover()
        benSignsIn()
        assertEquals(SessionState.OtherAccount(unsentRecords = 0, unfinished = 1), sessionState())

        run { otherAccountData().keepAndSignOut() }
        assertEquals(SessionState.SignedOut, sessionState())
        miaSignsIn()

        assertEquals(mia, sessionState())
        assertEquals(draft, run { h.handovers.loadDraft("draft-1") })
        assertEquals(draft.photoPaths.toSet(), h.handoverFiles.files.keys)
    }

    @Test
    fun anUnfinishedHandoverIsDeletedOnlyAfterTheAnswer() {
        sessionOfMiaEnds()
        beginHandover()
        createAsset()
        benSignsIn()
        assertEquals(SessionState.OtherAccount(unsentRecords = 1, unfinished = 1), sessionState())
        assertTrue(storedDraft() != null)

        run { otherAccountData().delete() }

        assertEquals(ben, sessionState())
        assertNull(storedDraft())
        assertTrue(h.handoverFiles.files.isEmpty())
        assertTrue(creates.isEmpty())
    }

    @Test
    fun aHandoverThatWasOnlyOpenedStopsNobody() {
        sessionOfMiaEnds()
        beginHandover(assetKey = null)

        benSignsIn()

        assertEquals(ben, sessionState())
        assertNull(storedDraft())
    }

    // ── Data from a version that did not know its owner ──────────────────────

    private fun storeMembershipOf(userId: String) = run {
        h.db.organizationDao().replaceMemberships(
            userId,
            listOf(OrganizationEntity("org-1", "Acme", "UTC", "HO", allowPeerTransfers = true, requireSignature = false, pendingExpiryHours = 72, archivedAt = null)),
            listOf(MembershipEntity("member-$userId", "org-1", userId, "manager", "active", null, null, joinedAt = 1)),
        )
    }

    @Test
    fun anUpdateKeepsTheSignedInPersonAndTheirWork() {
        ownerStore.localDataOwner.value = null
        startApp(expiresIn = 1.hours)
        storeMembershipOf("user-1")
        val key = createAsset()

        // The worker may be the first thing that runs after an update.
        assertEquals(ListenableWorker.Result.success(), runWorker<OutboxWorker>())

        assertEquals(mia, sessionState())
        assertEquals("user-1", ownerStore.localDataOwner.value)
        assertEquals(SyncState.Recorded, syncState(key))
    }

    @Test
    fun anUpdateWhileSignedOutRemembersWhoseWorkItIs() {
        ownerStore.localDataOwner.value = null
        sessionOfMiaEnds()
        storeMembershipOf("user-1")
        val key = createAsset()

        benSignsIn()

        assertEquals(SessionState.OtherAccount(1), sessionState())
        assertEquals(ListenableWorker.Result.retry(), runWorker<OutboxWorker>())
        assertUntouched(key)
    }

    @Test
    fun unsentWorkOfNobodyKnownIsNotSentEither() {
        ownerStore.localDataOwner.value = null
        sessionOfMiaEnds()
        createAsset()

        benSignsIn()

        assertEquals(SessionState.OtherAccount(1), sessionState())
        assertEquals(ListenableWorker.Result.retry(), runWorker<OutboxWorker>())
        assertTrue(creates.isEmpty())
    }

    @Test
    fun theFirstPersonOnAPhoneIsItsOwner() {
        ownerStore.localDataOwner.value = null
        newApp()
        benSignsIn()

        assertEquals(ben, sessionState())
        assertEquals("user-2", ownerStore.localDataOwner.value)
    }
}
