package com.handover.core.network.di

import com.handover.core.network.remote.AuthRemoteDataSource
import com.handover.core.network.remote.OrganizationRemoteDataSource
import com.handover.core.network.remote.SupabaseAuthRemoteDataSource
import com.handover.core.network.remote.SupabaseOrganizationRemoteDataSource
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal abstract class RemoteModule {
    @Binds
    abstract fun bindAuthRemote(impl: SupabaseAuthRemoteDataSource): AuthRemoteDataSource

    @Binds
    abstract fun bindOrganizationRemote(impl: SupabaseOrganizationRemoteDataSource): OrganizationRemoteDataSource
}
