package com.handover.core.database

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.handover.core.database.outbox.OutboxState
import com.handover.core.database.outbox.OutboxType
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Room's auto-migrations 1 → 2 → 3, validated against the exported schemas, under Robolectric.
 * The same checks also exist as instrumented tests (src/androidTest) for a real device.
 */
@RunWith(AndroidJUnit4::class)
class MigrationRoomTest {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), HandoverDatabase::class.java)

    @Test
    fun migrate1To2To3KeepsQueuedWorkAndValidatesEachSchema() {
        helper.createDatabase(TEST_DB, 1).use { db ->
            db.execSQL(
                "INSERT INTO outbox (client_id, type, payload, depends_on, state, attempts, error_code, error_message, created_at, updated_at) " +
                    "VALUES ('c1', 'CreateAsset', '{\"a\":1}', NULL, 'Failed', 2, 'ASSET_TAG_TAKEN', 'taken', 1, 2)",
            )
        }

        // Each step is validated against schemas/…/<version>.json (tables, columns, indices).
        helper.runMigrationsAndValidate(TEST_DB, 2, true).close()
        helper.runMigrationsAndValidate(TEST_DB, 3, true).use { db ->
            db.query("SELECT client_id, state, attempts, error_code, entity_key FROM outbox").use { cursor ->
                assertEquals(1, cursor.count)
                cursor.moveToFirst()
                assertEquals("c1", cursor.getString(0))
                assertEquals("Failed", cursor.getString(1))
                assertEquals(2, cursor.getInt(2))
                assertEquals("ASSET_TAG_TAKEN", cursor.getString(3))
                assertTrue(cursor.isNull(4))
            }
        }
    }

    @Test
    fun migrate2To3KeepsCursorsAndAllowsOneCursorPerOrganization() {
        helper.createDatabase(TEST_DB, 2).use { db ->
            db.execSQL("INSERT INTO sync_cursors (remote_table, organization_id, cursor, synced_at) VALUES ('assets', 'o1', 'x', 1)")
        }
        helper.runMigrationsAndValidate(TEST_DB, 3, true).use { db ->
            db.execSQL("INSERT INTO sync_cursors (remote_table, organization_id, cursor, synced_at) VALUES ('assets', 'o2', 'y', 2)")
            db.query("SELECT organization_id, cursor FROM sync_cursors ORDER BY organization_id").use { cursor ->
                assertEquals(2, cursor.count)
                cursor.moveToFirst()
                assertEquals("x", cursor.getString(1))
            }
        }
    }

    @Test
    fun aVersion1DatabaseOpensWithTheCurrentRoomAndItsDaosWork() = runTest {
        helper.createDatabase(TEST_DB, 1).use { db ->
            db.execSQL(
                "INSERT INTO outbox (client_id, type, payload, depends_on, state, attempts, error_code, error_message, created_at, updated_at) " +
                    "VALUES ('c1', 'UploadFile', '{}', NULL, 'InFlight', 1, NULL, NULL, 1, 1)",
            )
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val room = Room.databaseBuilder(context, HandoverDatabase::class.java, TEST_DB).allowMainThreadQueries().build()
        try {
            val outbox = room.outboxDao()
            assertEquals(1, outbox.resetInFlight())
            val entry = outbox.get("c1")!!
            assertEquals(OutboxType.UploadFile, entry.type)
            assertEquals(OutboxState.Pending, entry.state)
            assertNull(entry.entityKey)
            assertNull(room.assetDao().getAsset("anything"))
        } finally {
            room.close()
            context.deleteDatabase(TEST_DB)
        }
    }

    private companion object {
        const val TEST_DB = "migration-room-test"
    }
}
