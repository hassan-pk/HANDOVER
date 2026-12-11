package com.handover.core.database

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.database.sync.SyncCursorDao
import com.handover.core.database.sync.SyncCursorEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SyncCursorDaoRoomTest {

    private lateinit var db: HandoverDatabase
    private lateinit var dao: SyncCursorDao

    @Before
    fun setUp() {
        db = inMemoryDatabase()
        dao = db.syncCursorDao()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun cursorsAreKeptPerTableAndOrganization() = runTest {
        dao.upsert(SyncCursorEntity("assets", "o1", "2026-12-11T10:00:00+00:00|a1", 1))
        dao.upsert(SyncCursorEntity("assets", "o2", "2026-12-11T11:00:00+00:00|b1", 1))
        dao.upsert(SyncCursorEntity("locations", "o1", "2026-12-11T12:00:00+00:00|l1", 1))

        assertEquals("2026-12-11T10:00:00+00:00|a1", dao.cursor("assets", "o1"))
        assertEquals("2026-12-11T11:00:00+00:00|b1", dao.cursor("assets", "o2"))
        assertEquals("2026-12-11T12:00:00+00:00|l1", dao.cursor("locations", "o1"))
        assertNull(dao.cursor("asset_history", "o1"))
    }

    @Test
    fun upsertMovesTheCursorWithoutAddingRows() = runTest {
        dao.upsert(SyncCursorEntity("assets", "o1", "2026-12-11T10:00:00.123456+00:00|a1", 1))
        dao.upsert(SyncCursorEntity("assets", "o1", "2026-12-11T10:00:00.123457+00:00|a2", 2))

        // Kept as the server's raw string: no precision is lost.
        assertEquals("2026-12-11T10:00:00.123457+00:00|a2", dao.cursor("assets", "o1"))
        db.query("SELECT COUNT(*) FROM sync_cursors", null).use { cursor ->
            cursor.moveToFirst()
            assertEquals(1, cursor.getInt(0))
        }
    }

    @Test
    fun clearForgetsEveryCursor() = runTest {
        dao.upsert(SyncCursorEntity("assets", "o1", "x|1", 1))
        dao.upsert(SyncCursorEntity("assets", "o2", "y|2", 1))
        dao.clear()
        assertNull(dao.cursor("assets", "o1"))
        assertNull(dao.cursor("assets", "o2"))
    }
}
