package com.handover.core.database

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import com.handover.core.database.organization.DepartmentEntity
import com.handover.core.database.organization.InvitationEntity
import com.handover.core.database.organization.MembershipEntity
import com.handover.core.database.organization.OrganizationDao
import com.handover.core.database.organization.OrganizationEntity
import com.handover.core.database.organization.ProfileEntity
import com.handover.core.database.outbox.OutboxDao
import com.handover.core.database.outbox.OutboxEntity
import com.handover.core.database.sync.SyncCursorDao
import com.handover.core.database.sync.SyncCursorEntity

/**
 * The local source of truth for every screen. Schema changes require a version bump and a
 * migration; exported schemas live in core/database/schemas.
 */
@Database(
    entities = [
        OutboxEntity::class,
        SyncCursorEntity::class,
        OrganizationEntity::class,
        MembershipEntity::class,
        ProfileEntity::class,
        DepartmentEntity::class,
        InvitationEntity::class,
    ],
    version = 2,
    exportSchema = true,
    autoMigrations = [
        // v2: tenancy tables (organizations, memberships, profiles, departments, invitations).
        AutoMigration(from = 1, to = 2),
    ],
)
abstract class HandoverDatabase : RoomDatabase() {
    abstract fun outboxDao(): OutboxDao
    abstract fun syncCursorDao(): SyncCursorDao
    abstract fun organizationDao(): OrganizationDao

    companion object {
        const val NAME = "handover.db"
    }
}
