package com.handover.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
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
    ],
    version = 1,
    exportSchema = true,
)
abstract class HandoverDatabase : RoomDatabase() {
    abstract fun outboxDao(): OutboxDao
    abstract fun syncCursorDao(): SyncCursorDao

    companion object {
        const val NAME = "handover.db"
    }
}
