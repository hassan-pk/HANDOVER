package com.handover.core.database

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        HandoverDatabase::class.java,
    )

    @Test
    fun migrate1To2KeepsOutboxAndAddsTenancyTables() {
        helper.createDatabase(TEST_DB, 1).use { db ->
            db.execSQL(
                "INSERT INTO outbox (client_id, type, payload, depends_on, state, attempts, error_code, error_message, created_at, updated_at) " +
                    "VALUES ('c1', 'SubmitHandover', '{}', NULL, 'Pending', 0, NULL, NULL, 1, 1)",
            )
        }

        // Validates the migrated schema against schemas/…/2.json.
        helper.runMigrationsAndValidate(TEST_DB, 2, true).use { db ->
            db.query("SELECT client_id FROM outbox").use { cursor ->
                assertEquals(1, cursor.count)
            }
            db.execSQL(
                "INSERT INTO organizations (id, name, timezone, receipt_prefix, allow_peer_transfers, require_signature, pending_expiry_hours, archived_at) " +
                    "VALUES ('o1', 'Acme', 'UTC', 'HO', 0, 0, 72, NULL)",
            )
            db.query("SELECT name FROM organizations").use { cursor ->
                cursor.moveToFirst()
                assertEquals("Acme", cursor.getString(0))
            }
        }
    }

    @Test
    fun allMigrationsOpenWithRoom() {
        helper.createDatabase(TEST_DB, 1).close()
        Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            HandoverDatabase::class.java,
            TEST_DB,
        ).build().apply {
            openHelper.writableDatabase.close()
            close()
        }
    }

    private companion object {
        const val TEST_DB = "migration-test"
    }
}
