package com.handover.app.di

import com.handover.app.BuildConfig
import com.handover.app.invite.InstallReferrerSource
import com.handover.app.invite.PlayInstallReferrerSource
import com.handover.core.model.InviteLinkConfig
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class AppModule {

    @Binds
    abstract fun bindInstallReferrerSource(impl: PlayInstallReferrerSource): InstallReferrerSource

    companion object {
        /** The web host of invitation links, from gradle property handover.inviteLinkHost. */
        @Provides
        fun provideInviteLinkConfig(): InviteLinkConfig = InviteLinkConfig(BuildConfig.INVITE_LINK_HOST)
    }
}
