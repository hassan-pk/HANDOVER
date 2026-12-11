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
import com.handover.core.data.auth.AuthRepository
import com.handover.core.data.auth.DefaultAuthRepository
import com.handover.core.data.organization.DefaultOrganizationRepository
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.data.preferences.ActiveOrganizationStore
import com.handover.core.data.preferences.DataStorePreferences
import com.handover.core.data.preferences.OnboardingStore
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
    @Singleton
    abstract fun bindOrganizationRepository(impl: DefaultOrganizationRepository): OrganizationRepository

    @Binds
    abstract fun bindActiveOrganizationStore(impl: DataStorePreferences): ActiveOrganizationStore

    @Binds
    abstract fun bindOnboardingStore(impl: DataStorePreferences): OnboardingStore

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
