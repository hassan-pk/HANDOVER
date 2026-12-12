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
    fun migrate3To4KeepsAssetsAndMembersAndAddsHandoverTables() {
        helper.createDatabase(TEST_DB, 3).use { db ->
            db.execSQL("INSERT INTO org_members (id, organization_id, full_name, status) VALUES ('m1', 'o1', 'Sam Lee', 'active')")
            db.execSQL(
                "INSERT INTO outbox (client_id, type, payload, depends_on, state, entity_key, attempts, error_code, error_message, " +
                    "created_at, updated_at) VALUES ('c1', 'CreateAsset', '{}', NULL, 'Pending', 'a1', 0, NULL, NULL, 1, 1)",
            )
        }

        // Validates the migrated schema against schemas/…/4.json.
        helper.runMigrationsAndValidate(TEST_DB, 4, true).use { db ->
            // Existing members get the default role until the next pull fills it in.
            db.query("SELECT role, department_name, job_title FROM org_members WHERE id = 'm1'").use { cursor ->
                cursor.moveToFirst()
                assertEquals("member", cursor.getString(0))
                assertTrue(cursor.isNull(1))
                assertTrue(cursor.isNull(2))
            }
            db.query("SELECT COUNT(*) FROM outbox").use { cursor ->
                cursor.moveToFirst()
                assertEquals(1, cursor.getInt(0))
            }
            db.execSQL(
                "INSERT INTO handovers (client_id, id, organization_id, receipt_number, type, status, asset_id, sender_member_id, " +
                    "receiver_member_id, location_id, notes, initiated_by, expires_at, completed_at, cancelled_at, cancel_reason, " +
                    "receipt_path, created_at, updated_at, sync_state, sync_error) VALUES ('h1', NULL, 'o1', NULL, 'issue', 'pending', " +
                    "'a1', 'm1', 'm2', NULL, NULL, 'm1', NULL, NULL, NULL, NULL, NULL, 1, 1, 'Pending', NULL)",
            )
            db.execSQL(
                "INSERT INTO handover_acknowledgements (client_id, id, handover_client_id, party, member_id, decision, condition, " +
                    "notes, signature_path, acknowledged_at) VALUES ('k1', NULL, 'h1', 'sender', 'm1', 'confirmed', 'good', NULL, NULL, NULL)",
            )
            db.execSQL(
                "INSERT INTO notifications (id, organization_id, recipient_member_id, type, title, body, handover_id, asset_id, " +
                    "receipt_number, read_at, created_at) VALUES ('n1', 'o1', 'm1', 'handover_request', 't', 'b', NULL, NULL, NULL, NULL, 1)",
            )
            db.execSQL("INSERT INTO handover_drafts (draft_id, organization_id, kind, state, updated_at) VALUES ('d1', 'o1', 'create', '{}', 1)")
            db.query("SELECT status FROM handovers WHERE client_id = 'h1'").use { cursor ->
                cursor.moveToFirst()
                assertEquals("pending", cursor.getString(0))
            }
        }
    }

    @Test
    fun migrate4To5KeepsInvitationsAndAddsEmailState() {
        helper.createDatabase(TEST_DB, 4).use { db ->
            db.execSQL(
                "INSERT INTO invitations (id, organization_id, email, role, status, department_id, expires_at, created_at) " +
                    "VALUES ('i1', 'o1', 'ivy@example.com', 'member', 'pending', NULL, 2, 1)",
            )
        }

        // Validates the migrated schema against schemas/…/5.json.
        helper.runMigrationsAndValidate(TEST_DB, 5, true).use { db ->
            db.query("SELECT email, email_status, email_error, email_queued_at FROM invitations WHERE id = 'i1'").use { cursor ->
                cursor.moveToFirst()
                assertEquals("ivy@example.com", cursor.getString(0))
                assertTrue(cursor.isNull(1))
                assertTrue(cursor.isNull(2))
                assertTrue(cursor.isNull(3))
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
