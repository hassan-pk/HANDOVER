package com.handover.core.database

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import com.handover.core.database.asset.AssetDao
import com.handover.core.database.asset.AssetEntity
import com.handover.core.database.asset.AssetHistoryEntity
import com.handover.core.database.asset.AssetHolderEntity
import com.handover.core.database.asset.AssetPhotoEntity
import com.handover.core.database.asset.LocationDao
import com.handover.core.database.asset.LocationEntity
import com.handover.core.database.asset.OrgMemberEntity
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
        AssetEntity::class,
        AssetPhotoEntity::class,
        AssetHistoryEntity::class,
        LocationEntity::class,
        OrgMemberEntity::class,
        AssetHolderEntity::class,
    ],
    version = 3,
    exportSchema = true,
    autoMigrations = [
        // v2: tenancy tables (organizations, memberships, profiles, departments, invitations).
        AutoMigration(from = 1, to = 2),
        // v3: assets, asset photos, asset history, locations, member names and holders;
        // outbox.entity_key; sync cursors keyed by table and organization.
        AutoMigration(from = 2, to = 3),
    ],
)
abstract class HandoverDatabase : RoomDatabase() {
    abstract fun outboxDao(): OutboxDao
    abstract fun syncCursorDao(): SyncCursorDao
    abstract fun organizationDao(): OrganizationDao
    abstract fun assetDao(): AssetDao
    abstract fun locationDao(): LocationDao

    companion object {
        const val NAME = "handover.db"
    }
}
