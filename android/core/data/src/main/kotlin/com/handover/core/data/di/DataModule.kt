package com.handover.core.data.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import com.handover.core.common.dispatchers.ApplicationScope
import com.handover.core.common.dispatchers.IoDispatcher
import com.handover.core.data.DefaultLocalSessionData
import com.handover.core.data.LocalSessionData
import com.handover.core.data.account.AccountRepository
import com.handover.core.data.account.DefaultAccountRepository
import com.handover.core.data.activity.ActivityRepository
import com.handover.core.data.activity.DefaultActivityRepository
import com.handover.core.data.asset.AppPhotoFileStore
import com.handover.core.data.asset.AssetRepository
import com.handover.core.data.asset.DefaultAssetRepository
import com.handover.core.data.asset.PhotoFileStore
import com.handover.core.data.auth.AuthRepository
import com.handover.core.data.auth.DefaultAuthRepository
import com.handover.core.data.auth.DefaultOtherAccountData
import com.handover.core.data.auth.LocalDataOwner
import com.handover.core.data.auth.OtherAccountData
import com.handover.core.data.handover.AndroidDeviceInfoProvider
import com.handover.core.data.handover.AppHandoverFileStore
import com.handover.core.data.handover.DefaultHandoverRepository
import com.handover.core.data.handover.DeviceInfoProvider
import com.handover.core.data.handover.HandoverFileStore
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.data.organization.DefaultOrganizationRepository
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.data.preferences.ActiveOrganizationStore
import com.handover.core.data.preferences.AppearanceStore
import com.handover.core.data.preferences.DataStorePreferences
import com.handover.core.data.preferences.LocalOwnerStore
import com.handover.core.data.preferences.OnboardingStore
import com.handover.core.data.preferences.PendingInviteStore
import com.handover.core.data.sync.DefaultUnsentWorkRepository
import com.handover.core.data.sync.OutboxHandler
import com.handover.core.data.sync.RoutingOutboxHandler
import com.handover.core.data.sync.SyncScheduler
import com.handover.core.data.sync.UnsentWorkRepository
import com.handover.core.data.sync.WorkManagerSyncScheduler
import com.handover.core.database.RoomStoredAccounts
import com.handover.core.database.StoredAccounts
import com.handover.core.network.session.SessionOwner
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.plus

@Module
@InstallIn(SingletonComponent::class)
internal abstract class DataModule {

    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: DefaultAuthRepository): AuthRepository

    @Binds
    abstract fun bindSessionOwner(impl: LocalDataOwner): SessionOwner

    @Binds
    abstract fun bindOtherAccountData(impl: DefaultOtherAccountData): OtherAccountData

    @Binds
    abstract fun bindStoredAccounts(impl: RoomStoredAccounts): StoredAccounts

    @Binds
    abstract fun bindLocalOwnerStore(impl: DataStorePreferences): LocalOwnerStore

    @Binds
    @Singleton
    abstract fun bindOrganizationRepository(impl: DefaultOrganizationRepository): OrganizationRepository

    @Binds
    @Singleton
    abstract fun bindAssetRepository(impl: DefaultAssetRepository): AssetRepository

    @Binds
    abstract fun bindAccountRepository(impl: DefaultAccountRepository): AccountRepository

    @Binds
    abstract fun bindPhotoFileStore(impl: AppPhotoFileStore): PhotoFileStore

    @Binds
    abstract fun bindUnsentWorkRepository(impl: DefaultUnsentWorkRepository): UnsentWorkRepository

    @Binds
    abstract fun bindSyncScheduler(impl: WorkManagerSyncScheduler): SyncScheduler

    @Binds
    abstract fun bindOutboxHandler(impl: RoutingOutboxHandler): OutboxHandler

    @Binds
    @Singleton
    abstract fun bindHandoverRepository(impl: DefaultHandoverRepository): HandoverRepository

    @Binds
    @Singleton
    abstract fun bindActivityRepository(impl: DefaultActivityRepository): ActivityRepository

    @Binds
    abstract fun bindHandoverFileStore(impl: AppHandoverFileStore): HandoverFileStore

    @Binds
    abstract fun bindDeviceInfoProvider(impl: AndroidDeviceInfoProvider): DeviceInfoProvider

    @Binds
    abstract fun bindActiveOrganizationStore(impl: DataStorePreferences): ActiveOrganizationStore

    @Binds
    abstract fun bindOnboardingStore(impl: DataStorePreferences): OnboardingStore

    @Binds
    abstract fun bindPendingInviteStore(impl: DataStorePreferences): PendingInviteStore

    @Binds
    abstract fun bindAppearanceStore(impl: DataStorePreferences): AppearanceStore

    @Binds
    abstract fun bindLocalSessionData(impl: DefaultLocalSessionData): LocalSessionData

    companion object {
        @Provides
        @Singleton
        fun providePreferencesDataStore(
            @ApplicationContext context: Context,
            @IoDispatcher ioDispatcher: CoroutineDispatcher,
            @ApplicationScope scope: CoroutineScope,
        ): DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = scope + ioDispatcher) {
            context.preferencesDataStoreFile("handover_preferences")
        }
    }
}
