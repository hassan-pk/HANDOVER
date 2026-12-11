package com.handover.core.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.database.outbox.OutboxDao
import com.handover.core.database.outbox.OutboxEntity
import com.handover.core.database.outbox.OutboxState
import com.handover.core.database.outbox.OutboxType
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OutboxDaoTest {

    private lateinit var db: HandoverDatabase
    private lateinit var dao: OutboxDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HandoverDatabase::class.java).build()
        dao = db.outboxDao()
    }

    @After
    fun tearDown() = db.close()

    private fun entry(id: String, createdAt: Long, dependsOn: String? = null) = OutboxEntity(
        clientId = id, type = OutboxType.SubmitHandover, payload = "{}",
        dependsOn = dependsOn, createdAt = createdAt, updatedAt = createdAt,
    )

    @Test
    fun enqueueTwiceKeepsOneEntry() = runTest {
        dao.enqueue(entry("a", 1))
        dao.enqueue(entry("a", 2))
        assertEquals(listOf("a"), dao.nextReady(10).map { it.clientId })
    }

    @Test
    fun dependentEntryWaitsUntilDependencyIsDeleted() = runTest {
        dao.enqueue(entry("photo", 1))
        dao.enqueue(entry("handover", 2, dependsOn = "photo"))
        assertEquals(listOf("photo"), dao.nextReady(10).map { it.clientId })

        dao.delete("photo")
        assertEquals(listOf("handover"), dao.nextReady(10).map { it.clientId })
    }

    @Test
    fun failedDependencyBlocksDependents() = runTest {
        dao.enqueue(entry("photo", 1))
        dao.enqueue(entry("handover", 2, dependsOn = "photo"))
        dao.markFailed("photo", "UNKNOWN", null, 3)
        assertTrue(dao.nextReady(10).isEmpty())
    }

    @Test
    fun interruptedEntriesAreResetToPending() = runTest {
        dao.enqueue(entry("a", 1))
        dao.markInFlight("a", 2)
        assertTrue(dao.nextReady(10).isEmpty())

        assertEquals(1, dao.resetInFlight())
        val reset = dao.get("a")!!
        assertEquals(OutboxState.Pending, reset.state)
        assertEquals(1, reset.attempts)
    }
}
