package com.handover.core.network.di

import com.handover.core.network.remote.AccountRemoteDataSource
import com.handover.core.network.remote.AssetRemoteDataSource
import com.handover.core.network.remote.AuthRemoteDataSource
import com.handover.core.network.remote.HandoverRemoteDataSource
import com.handover.core.network.remote.SupabaseHandoverRemoteDataSource
import com.handover.core.network.remote.SupabaseAccountRemoteDataSource
import com.handover.core.network.remote.SupabaseAssetRemoteDataSource
import com.handover.core.network.remote.OrganizationRemoteDataSource
import com.handover.core.network.remote.SupabaseAuthRemoteDataSource
import com.handover.core.network.remote.SupabaseOrganizationRemoteDataSource
import com.handover.core.network.session.SessionGate
import com.handover.core.network.session.SessionKeeper
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal abstract class RemoteModule {
    @Binds
    abstract fun bindSessionGate(impl: SessionKeeper): SessionGate

    @Binds
    abstract fun bindAuthRemote(impl: SupabaseAuthRemoteDataSource): AuthRemoteDataSource

    @Binds
    abstract fun bindOrganizationRemote(impl: SupabaseOrganizationRemoteDataSource): OrganizationRemoteDataSource

    @Binds
    abstract fun bindAssetRemote(impl: SupabaseAssetRemoteDataSource): AssetRemoteDataSource

    @Binds
    abstract fun bindAccountRemote(impl: SupabaseAccountRemoteDataSource): AccountRemoteDataSource

    @Binds
    abstract fun bindHandoverRemote(impl: SupabaseHandoverRemoteDataSource): HandoverRemoteDataSource
}
