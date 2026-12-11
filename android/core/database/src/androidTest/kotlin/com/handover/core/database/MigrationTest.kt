package com.handover.core.database

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    fun migrate2To3KeepsOutboxAndCursorsAndAddsAssetTables() {
        helper.createDatabase(TEST_DB, 2).use { db ->
            db.execSQL(
                "INSERT INTO outbox (client_id, type, payload, depends_on, state, attempts, error_code, error_message, created_at, updated_at) " +
                    "VALUES ('c1', 'CreateAsset', '{}', NULL, 'Pending', 0, NULL, NULL, 1, 1)",
            )
            db.execSQL("INSERT INTO sync_cursors (remote_table, organization_id, cursor, synced_at) VALUES ('assets', 'o1', 'x', 1)")
        }

        // Validates the migrated schema against schemas/…/3.json.
        helper.runMigrationsAndValidate(TEST_DB, 3, true).use { db ->
            db.query("SELECT client_id, entity_key FROM outbox").use { cursor ->
                assertEquals(1, cursor.count)
                cursor.moveToFirst()
                assertTrue(cursor.isNull(1))
            }
            // Cursors are now per table and organization.
            db.execSQL("INSERT INTO sync_cursors (remote_table, organization_id, cursor, synced_at) VALUES ('assets', 'o2', 'y', 2)")
            db.query("SELECT COUNT(*) FROM sync_cursors WHERE remote_table = 'assets'").use { cursor ->
                cursor.moveToFirst()
                assertEquals(2, cursor.getInt(0))
            }
            db.execSQL(
                "INSERT INTO assets (client_id, id, organization_id, asset_tag, name, category, brand, model, serial_number, " +
                    "description, condition, status, location_id, department_id, qr_token, created_at, updated_at, archived_at, " +
                    "sync_state, sync_error) VALUES ('a1', NULL, 'o1', NULL, 'Laptop', 'IT', NULL, NULL, NULL, NULL, 'good', " +
                    "'available', NULL, NULL, NULL, 1, 1, NULL, 'Pending', NULL)",
            )
            db.query("SELECT name FROM assets").use { cursor ->
                cursor.moveToFirst()
                assertEquals("Laptop", cursor.getString(0))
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
