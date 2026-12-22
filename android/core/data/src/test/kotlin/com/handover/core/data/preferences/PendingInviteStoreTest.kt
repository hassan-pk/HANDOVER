package com.handover.core.data.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pending invitation token in the real DataStore file: it survives the app being restarted
 * (a new DataStore over the same file) and is gone once cleared.
 */
class PendingInviteStoreTest {

    private val dir: File = Files.createTempDirectory("pending-invite").toFile()
    private val file = File(dir, "handover_preferences.preferences_pb")
    private val scopes = mutableListOf<CoroutineScope>()

    /** A fresh DataStore over the same file, like the app after a restart. */
    private fun store(): DataStorePreferences {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also { scopes += it }
        return DataStorePreferences(PreferenceDataStoreFactory.create(scope = scope) { file })
    }

    /** DataStore allows one active instance per file, and lets go of it only once its work has ended. */
    private suspend fun restart(): DataStorePreferences {
        closeStores()
        return store()
    }

    private suspend fun closeStores() {
        scopes.forEach { it.coroutineContext.job.cancelAndJoin() }
        scopes.clear()
    }

    @After
    fun tearDown() {
        runBlocking { closeStores() }
        dir.deleteRecursively()
    }

    @Test
    fun theOwnerOfTheLocalDataSurvivesARestart() = runBlocking {
        val first = store()
        assertNull(first.localDataOwner.first())
        first.setLocalDataOwner("user-1")

        val afterRestart = restart()
        assertEquals("user-1", afterRestart.localDataOwner.first())
        afterRestart.setLocalDataOwner(null)
        assertNull(afterRestart.localDataOwner.first())
    }

    @Test
    fun theTokenSurvivesARestartAndIsClearedAfterUse() = runBlocking {
        val first = store()
        assertNull(first.pendingInviteToken.first())
        first.setPendingInviteToken("AbCdEfGhIjKlMnOpQrStUvWxYz012345")

        val afterRestart = restart()
        assertEquals("AbCdEfGhIjKlMnOpQrStUvWxYz012345", afterRestart.pendingInviteToken.first())

        afterRestart.setPendingInviteToken(null)
        assertNull(restart().pendingInviteToken.first())
    }

    @Test
    fun theInstallReferrerIsCheckedOnce() = runBlocking {
        val first = store()
        assertFalse(first.isInstallReferrerChecked())
        first.markInstallReferrerChecked()
        assertTrue(restart().isInstallReferrerChecked())
    }

    @Test
    fun otherPreferencesAreUntouched() = runBlocking {
        val prefs = store() as DataStorePreferences
        prefs.markOnboardingCompleted()
        prefs.setPendingInviteToken("AbCdEfGhIjKlMnOpQrStUvWxYz012345")
        prefs.setPendingInviteToken(null)
        assertTrue(prefs.isOnboardingCompleted.first())
    }
}
