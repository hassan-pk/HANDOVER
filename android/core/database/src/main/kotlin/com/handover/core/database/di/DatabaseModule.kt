package com.handover.core.database.di

import android.content.Context
import androidx.room.Room
import com.handover.core.database.HandoverDatabase
import com.handover.core.database.RoomTransactionRunner
import com.handover.core.database.TransactionRunner
import com.handover.core.database.asset.AssetDao
import com.handover.core.database.asset.LocationDao
import com.handover.core.database.handover.HandoverDao
import com.handover.core.database.organization.OrganizationDao
import com.handover.core.database.outbox.OutboxDao
import com.handover.core.database.sync.SyncCursorDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): HandoverDatabase =
        Room.databaseBuilder(context, HandoverDatabase::class.java, HandoverDatabase.NAME).build()

    @Provides
    fun provideOutboxDao(db: HandoverDatabase): OutboxDao = db.outboxDao()

    @Provides
    fun provideSyncCursorDao(db: HandoverDatabase): SyncCursorDao = db.syncCursorDao()

    @Provides
    fun provideOrganizationDao(db: HandoverDatabase): OrganizationDao = db.organizationDao()

    @Provides
    fun provideAssetDao(db: HandoverDatabase): AssetDao = db.assetDao()

    @Provides
    fun provideLocationDao(db: HandoverDatabase): LocationDao = db.locationDao()

    @Provides
    fun provideHandoverDao(db: HandoverDatabase): HandoverDao = db.handoverDao()

    @Provides
    fun provideTransactionRunner(db: HandoverDatabase): TransactionRunner = RoomTransactionRunner(db)
}
