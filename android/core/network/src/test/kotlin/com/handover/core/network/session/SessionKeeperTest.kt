package com.handover.core.network.session

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.time.Clock
import com.handover.core.network.NetworkConfig
import com.handover.core.network.di.publicClient
import com.handover.core.network.di.signedInClient
import com.handover.core.network.remote.RemoteSession
import com.handover.core.network.remote.SupabaseAccountRemoteDataSource
import com.handover.core.network.remote.SupabaseAssetRemoteDataSource
import com.handover.core.network.remote.SupabaseAuthRemoteDataSource
import com.handover.core.network.remote.SupabaseHandoverRemoteDataSource
import com.handover.core.network.remote.SupabaseOrganizationRemoteDataSource
import io.github.jan.supabase.annotations.SupabaseInternal
import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.MemorySessionManager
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
import java.io.IOException
import java.time.Instant
import java.util.Collections
import kotlin.time.Clock as KotlinClock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SessionKeeper] and both Supabase clients as the app builds them, with the real supabase-kt Auth
 * plugin. Only the HTTP engine and the place where the session is stored are replaced.
 */
class SessionKeeperTest {

    private val config = NetworkConfig("https://project.supabase.co", "anon-key", "")
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    private val requests: MutableList<HttpRequestData> = Collections.synchronizedList(mutableListOf())
    private val refreshes get() = requests.filter { it.isRefresh }
    private val others get() = requests.filterNot { it.isRefresh }
    private val HttpRequestData.isRefresh get() = url.parameters["grant_type"] == "refresh_token"
    private val HttpRequestData.token get() = headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")

    @Volatile
    private var refreshAnswer: suspend MockRequestHandleScope.() -> HttpResponseData = { throw IOException("offline") }

    @Volatile
    private var answer: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = { request ->
        json(HttpStatusCode.OK, if ("/storage/" in request.url.encodedPath) """{"Key":"x","Id":"1"}""" else "[]")
    }

    private val engine = MockEngine { request ->
        requests += request
        if (request.isRefresh) refreshAnswer() else answer(request)
    }

    private val user = UserInfo(aud = "authenticated", id = "user-1", email = "mia@example.com")
    private lateinit var store: MemorySessionManager

    private fun MockRequestHandleScope.json(status: HttpStatusCode, body: String) =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private val online: suspend MockRequestHandleScope.() -> HttpResponseData = {
        val n = refreshes.size
        json(
            HttpStatusCode.OK,
            """{"access_token":"new-$n","refresh_token":"refresh-new-$n","expires_in":3600,"token_type":"bearer",
               "user":{"id":"user-1","aud":"authenticated","email":"mia@example.com"}}""",
        )
    }
    private val refused: suspend MockRequestHandleScope.() -> HttpResponseData = {
        json(HttpStatusCode.BadRequest, """{"code":400,"error_code":"refresh_token_not_found","msg":"Invalid Refresh Token: Refresh Token Not Found"}""")
    }

    /** What the phone stored: a session whose access token expires [expiresIn] from now (or has expired). */
    private fun storedSession(expiresIn: Duration) = UserSession(
        accessToken = "stored", refreshToken = "refresh-stored", expiresIn = 3600, tokenType = "bearer", user = user,
        expiresAt = KotlinClock.System.now() + expiresIn,
    )

    private inner class App(session: UserSession?, retryDelay: Duration = 50.milliseconds) {
        val public = run {
            store = MemorySessionManager(session)
            publicClient(config, configure = { httpEngine = engine }) {
                sessionManager = store
                codeVerifierCache = MemoryCodeVerifierCache()
                // The lifecycle needs Android; goToBackground() does what it does.
                enableLifecycleCallbacks = false
                this.retryDelay = retryDelay
            }
        }
        val auth = public.auth
        val keeper = SessionKeeper({ public }, Clock { Instant.now() }, { it == owner })
        val signedIn = signedInClient(config, keeper) {
            httpEngine = engine
            install(Storage) { resumable { cache = MemoryResumableCache() } }
        }
        val remote = SupabaseAuthRemoteDataSource(config, { public }, keeper)
        val assets = SupabaseAssetRemoteDataSource({ signedIn }, json)
        val organizations = SupabaseOrganizationRemoteDataSource({ signedIn }, { public }, json)
        val handovers = SupabaseHandoverRemoteDataSource({ signedIn }, json, Dispatchers.IO)
        val account = SupabaseAccountRemoteDataSource({ signedIn }, json)

        suspend fun awaitStatus(matches: (SessionStatus) -> Boolean) = withTimeout(5.seconds) { auth.sessionStatus.first(matches) }

        suspend fun session() = withTimeout(5.seconds) { keeper.session.first { it != RemoteSession.Initializing } }

        /** `SetupPlatform.onStop` of supabase-kt. */
        @OptIn(SupabaseInternal::class)
        fun goToBackground() {
            auth.stopAutoRefreshForCurrentSession()
            auth.setSessionStatus(SessionStatus.Initializing)
        }
    }

    private var app: App? = null

    /** Whose data the phone holds. */
    private var owner = "user-1"

    private fun start(session: UserSession?, retryDelay: Duration = 50.milliseconds) = App(session, retryDelay).also { app = it }

    @After
    fun tearDown(): Unit = runBlocking { app?.run { public.close(); signedIn.close() } }

    private val signedIn = RemoteSession.SignedIn("user-1", "mia@example.com")

    @Test
    fun anExpiredTokenWithoutANetworkKeepsTheUserSignedInAtAColdStart(): Unit = runBlocking {
        val app = start(storedSession(expiresIn = (-1).hours))

        assertEquals("at once, without waiting for the refresh", signedIn, app.keeper.session.first())
        app.awaitStatus { it is SessionStatus.RefreshFailure }
        // What the library itself says then: this is why its answer must not be used.
        assertNull(app.auth.currentUserOrNull())
        assertEquals(signedIn, app.session())
        assertNotNull(store.loadSessionOrNull())
    }

    @Test
    fun aTokenThatIsAboutToExpireDoesNotHoldUpAColdStartWithoutANetwork(): Unit = runBlocking {
        // The library refreshes in the last fifth of the hour, and says nothing at all until that works.
        val app = start(storedSession(expiresIn = 5.minutes))
        withTimeout(5.seconds) { while (refreshes.size < 2) delay(10) }

        assertNull(app.auth.currentUserOrNull())
        assertEquals(signedIn, app.keeper.session.first())
    }

    @Test
    fun aTokenThatExpiresWhileTheAppRunsWithoutANetworkKeepsTheUserSignedIn(): Unit = runBlocking {
        val app = start(null)
        app.awaitStatus { it is SessionStatus.NotAuthenticated }
        app.auth.importSession(storedSession(expiresIn = 1.seconds).copy(expiresIn = 1))
        app.awaitStatus { it is SessionStatus.RefreshFailure }

        assertEquals(signedIn, app.session())
        refreshAnswer = online
        app.awaitStatus { it is SessionStatus.Authenticated }
        assertEquals(signedIn, app.session())
    }

    @Test
    fun aRefusedRefreshTokenSignsOut(): Unit = runBlocking {
        refreshAnswer = refused
        val app = start(storedSession(expiresIn = (-1).hours))

        app.awaitStatus { it is SessionStatus.NotAuthenticated }
        assertEquals(RemoteSession.SignedOut, app.session())
        assertNull(store.loadSessionOrNull())
    }

    @Test
    fun aRefusedRefreshTokenSignsOutInTheBackgroundToo(): Unit = runBlocking {
        val app = start(storedSession(expiresIn = 1.hours))
        app.awaitStatus { it is SessionStatus.Authenticated }
        app.goToBackground()
        store.saveSession(storedSession(expiresIn = (-1).hours))
        refreshAnswer = refused

        assertEquals(Outcome.Failure(AppError.Unauthenticated), app.keeper.ensureSession())

        assertEquals(RemoteSession.SignedOut, app.session())
        assertNull(store.loadSessionOrNull())
        assertEquals(1, refreshes.size)
    }

    @Test
    fun troubleOnTheWayToTheServerIsNotARefusal(): Unit = runBlocking {
        val troubles: List<suspend MockRequestHandleScope.() -> HttpResponseData> = listOf(
            { json(HttpStatusCode.TooManyRequests, """{"code":429,"error_code":"over_request_rate_limit","msg":"slow down"}""") },
            { json(HttpStatusCode.Conflict, """{"code":409,"error_code":"conflict","msg":"Too many concurrent token refresh requests on the same session or refresh token"}""") },
            { respond("<html>Welcome to our hotel</html>", HttpStatusCode.Forbidden, headersOf(HttpHeaders.ContentType, "text/html")) },
            { respond("<html>Welcome to our hotel</html>", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/html")) },
            { json(HttpStatusCode.Unauthorized, """{"message":"Invalid API key"}""") },
            { json(HttpStatusCode.ServiceUnavailable, "{}") },
        )
        for (trouble in troubles) {
            requests.clear()
            refreshAnswer = trouble
            val app = start(storedSession(expiresIn = (-1).hours))
            app.awaitStatus { it is SessionStatus.RefreshFailure }

            assertEquals(Outcome.Failure(AppError.Network), app.keeper.ensureSession())
            assertEquals(signedIn, app.session())
            app.public.close()
        }
    }

    @Test
    fun noCallIsEverSentWithThePublicKeyWithoutASession(): Unit = runBlocking {
        val states: List<Pair<String, suspend () -> App>> = listOf(
            "signed out" to suspend { start(null).also { app -> app.awaitStatus { it is SessionStatus.NotAuthenticated } } },
            "expired and offline" to suspend { start(storedSession((-1).hours)).also { app -> app.awaitStatus { it is SessionStatus.RefreshFailure } } },
            "in the background, expired and offline" to suspend {
                start(storedSession(1.hours)).also { app ->
                    app.awaitStatus { it is SessionStatus.Authenticated }
                    app.goToBackground()
                    store.saveSession(storedSession((-1).hours))
                }
            },
        )
        for ((name, state) in states) {
            requests.clear()
            val app = state()
            val expected = Outcome.Failure(if (name == "signed out") AppError.Unauthenticated else AppError.Network)
            val calls = listOf(
                app.assets.fetchAssets("org-1", null, 10),
                app.assets.createAsset(buildJsonObject { put("client_id", "c1") }),
                app.assets.updateAsset("a1", buildJsonObject { put("name", "x") }),
                app.assets.uploadPhoto("org-1/a1/x.jpg", byteArrayOf(1)),
                app.assets.downloadPhoto("org-1/a1/x.jpg"),
                app.handovers.cancelHandover("h1", null),
                app.handovers.uploadFile("signatures", "org-1/h1/sender.png", byteArrayOf(1), "image/png"),
                app.organizations.fetchMemberships("user-1"),
                app.account.deletionPreflight(),
                app.account.deleteAccount(),
            )
            calls.forEachIndexed { index, result -> assertEquals("$name, call $index", expected, result) }
            assertEquals(name, emptyList<String>(), others.map { it.url.toString() })
            app.public.close()
        }
    }

    @Test
    fun aBackgroundCallUsesTheStoredSession(): Unit = runBlocking {
        val app = start(storedSession(expiresIn = 1.hours))
        app.awaitStatus { it is SessionStatus.Authenticated }
        app.goToBackground()

        assertTrue(app.assets.fetchAssets("org-1", null, 10) is Outcome.Success)
        assertTrue(app.assets.uploadPhoto("org-1/a1/x.jpg", byteArrayOf(1)) is Outcome.Success)
        assertTrue(app.account.deleteAccount() is Outcome.Success)

        assertEquals(listOf("stored", "stored", "stored"), others.map { it.token })
        assertEquals(listOf("anon-key"), others.map { it.headers["apikey"] }.distinct())
        assertTrue(refreshes.isEmpty())
        assertEquals("still signed in while in the background", signedIn, app.keeper.session.first())
    }

    @Test
    fun anExpiredSessionIsRefreshedOnceForAllCallsInTheBackground(): Unit = runBlocking {
        val app = start(storedSession(expiresIn = 1.hours))
        app.awaitStatus { it is SessionStatus.Authenticated }
        app.goToBackground()
        store.saveSession(storedSession(expiresIn = (-1).hours))
        refreshAnswer = {
            delay(50)
            online()
        }

        val results = List(5) { async(Dispatchers.Default) { app.assets.fetchAssets("org-1", null, 10) } }.awaitAll()

        assertTrue(results.all { it is Outcome.Success })
        assertEquals(1, refreshes.size)
        assertEquals(List(5) { "new-1" }, others.map { it.token })
        assertEquals("refresh-new-1", store.loadSessionOrNull()?.refreshToken)
        assertEquals("the library does not refresh in the background", false, app.auth.isAutoRefreshRunning)
    }

    @Test
    fun aTokenTheServerDoesNotAcceptIsReplaced(): Unit = runBlocking {
        // The phone's clock was put back: the token looks valid here, and has expired there.
        val app = start(storedSession(expiresIn = 1.hours))
        app.awaitStatus { it is SessionStatus.Authenticated }
        refreshAnswer = online
        answer = { request ->
            if (request.token == "stored") json(HttpStatusCode.Unauthorized, """{"code":"PGRST303","message":"JWT expired"}""") else json(HttpStatusCode.OK, "[]")
        }

        assertEquals(Outcome.Failure(AppError.Unauthenticated), app.assets.fetchAssets("org-1", null, 10))
        assertTrue(app.assets.fetchAssets("org-1", null, 10) is Outcome.Success)

        assertEquals(listOf("stored", "new-1"), others.map { it.token })
        assertEquals(1, refreshes.size)
    }

    @Test
    fun nothingIsSentForSomeoneWhoseDataThisIsNot(): Unit = runBlocking {
        owner = "someone else"
        val app = start(storedSession(expiresIn = 1.hours))
        app.awaitStatus { it is SessionStatus.Authenticated }

        assertEquals(Outcome.Failure(AppError.Unauthenticated), app.keeper.ensureSession())
        assertEquals(Outcome.Failure(AppError.Unauthenticated), app.assets.createAsset(buildJsonObject { put("client_id", "c1") }))
        assertTrue(requests.isEmpty())
        assertEquals("that is not the end of their session", signedIn, app.session())

        owner = "user-1"
        assertTrue(app.assets.fetchAssets("org-1", null, 10) is Outcome.Success)
    }

    @Test
    fun signingOutDuringARefreshStaysSignedOut(): Unit = runBlocking {
        val app = start(storedSession(expiresIn = 1.hours))
        app.awaitStatus { it is SessionStatus.Authenticated }
        app.goToBackground()
        store.saveSession(storedSession(expiresIn = (-1).hours))
        val answered = CompletableDeferred<Unit>()
        refreshAnswer = {
            answered.await()
            online()
        }
        val call = async(Dispatchers.Default) { app.assets.fetchAssets("org-1", null, 10) }
        withTimeout(5.seconds) { while (refreshes.isEmpty()) delay(5) }

        val signOut = async(Dispatchers.Default) { app.remote.signOut() }
        delay(50)
        answered.complete(Unit)
        signOut.await()
        call.await()

        assertNull(store.loadSessionOrNull())
        assertEquals(RemoteSession.SignedOut, app.session())
        assertEquals(Outcome.Failure(AppError.Unauthenticated), app.assets.fetchAssets("org-1", null, 10))
    }

    @Test
    fun signingOutWithoutANetworkEndsTheSession(): Unit = runBlocking {
        answer = { throw IOException("offline") }
        val app = start(storedSession(expiresIn = (-1).hours))
        app.awaitStatus { it is SessionStatus.RefreshFailure }

        app.remote.signOut()

        assertEquals(RemoteSession.SignedOut, app.session())
        assertNull(store.loadSessionOrNull())
        // The library's own retry does not bring it back either.
        refreshAnswer = online
        delay(200)
        assertEquals(RemoteSession.SignedOut, app.session())
    }

    @Test
    fun peopleWithoutAnAccountCanStillSeeAnInvitationAndSignUp(): Unit = runBlocking {
        val app = start(null)
        app.awaitStatus { it is SessionStatus.NotAuthenticated }
        answer = { request ->
            when {
                request.url.encodedPath.endsWith("invitation_public_preview") -> json(HttpStatusCode.OK, """{"status":"expired"}""")
                request.url.encodedPath.endsWith("accept-invitation-signup") ->
                    json(HttpStatusCode.OK, """{"status":"joined","email":"ivy@example.com","organization_id":"org-1"}""")
                else -> json(HttpStatusCode.OK, """{"id":"user-2","aud":"authenticated","email":"ivy@example.com"}""")
            }
        }

        assertTrue(app.organizations.publicInvitationPreview("token") is Outcome.Success)
        assertTrue(app.organizations.signUpWithInvitation("token", "Ivy", "password1") is Outcome.Success)
        assertEquals(Outcome.Success(false), app.remote.signUp("Ivy", "ivy@example.com", "password1"))
        assertEquals(Outcome.Success(Unit), app.remote.sendPasswordReset("ivy@example.com"))

        assertEquals(4, others.size)
        assertEquals(listOf("anon-key"), others.map { it.headers["apikey"] }.distinct())
        assertTrue((others.first().body as OutgoingContent.ByteArrayContent).bytes().isNotEmpty())
        // An invitation for someone signed in is another call, and needs the session.
        assertEquals(Outcome.Failure(AppError.Unauthenticated), app.organizations.invitationPreview("token"))
    }

    @Test
    fun aRefusalIsWhatTheAuthServerNamesAReasonFor() {
        assertTrue(isRefusal(HttpStatusCode.BadRequest, """{"code":400,"error_code":"refresh_token_already_used"}"""))
        assertTrue(isRefusal(HttpStatusCode.BadRequest, """{"code":"refresh_token_not_found","message":"x"}"""))
        assertTrue(isRefusal(HttpStatusCode.BadRequest, """{"error":"invalid_grant","error_description":"x"}"""))
        assertTrue(!isRefusal(HttpStatusCode.BadRequest, """{"code":400,"msg":"x"}"""))
        assertTrue(!isRefusal(HttpStatusCode.TooManyRequests, """{"error_code":"over_request_rate_limit"}"""))
        assertTrue(!isRefusal(HttpStatusCode.Conflict, """{"code":"conflict","message":"x"}"""))
        assertTrue(!isRefusal(HttpStatusCode.InternalServerError, """{"error_code":"unexpected_failure"}"""))
        assertTrue(!isRefusal(HttpStatusCode.NotFound, "<html></html>"))
    }
}
