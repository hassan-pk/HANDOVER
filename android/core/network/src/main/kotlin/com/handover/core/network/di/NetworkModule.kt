package com.handover.core.network.di

import com.handover.core.network.NetworkConfig
import com.handover.core.network.session.KeepSessionOnTrouble
import com.handover.core.network.session.SessionKeeper
import com.handover.core.network.session.reportRefusedToken
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.SupabaseClientBuilder
import io.github.jan.supabase.annotations.SupabaseInternal
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.AuthConfig
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.functions.Functions
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.storage.Storage
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.serialization.json.Json

/**
 * Signs in and out, and makes the few calls meant for people without an account (an invitation's
 * public preview and sign-up). Without a session it uses the public key, so it is for nothing else.
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class PublicClient

/** Makes every other call, always in the user's name: without a valid session a call fails before it is sent. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class SignedInClient

@Module
@InstallIn(SingletonComponent::class)
internal object NetworkModule {

    @Provides
    @Singleton
    fun provideNetworkConfig(): NetworkConfig = NetworkConfig.fromBuildConfig()

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true // the server may add columns before the app is updated
        explicitNulls = false
        encodeDefaults = true
    }

    @Provides
    @Singleton
    @PublicClient
    fun providePublicClient(config: NetworkConfig): SupabaseClient = publicClient(config)

    @Provides
    @Singleton
    @SignedInClient
    fun provideSignedInClient(config: NetworkConfig, keeper: SessionKeeper): SupabaseClient = signedInClient(config, keeper)
}

/** [configure] and [configureAuth] let tests put in a scripted server and a session store of their own. */
@OptIn(SupabaseInternal::class) // httpConfig: the only place to see an answer before supabase-kt acts on it
internal fun publicClient(
    config: NetworkConfig,
    configure: SupabaseClientBuilder.() -> Unit = {},
    configureAuth: AuthConfig.() -> Unit = {},
): SupabaseClient {
    config.requireComplete()
    return createSupabaseClient(config.supabaseUrl, config.supabaseAnonKey) {
        install(Auth) {
            scheme = "handover"
            host = "auth-callback"
            configureAuth()
        }
        install(Postgrest)
        install(Functions)
        httpConfig { install(KeepSessionOnTrouble) }
        configure()
    }
}

/**
 * Has no Auth plugin on purpose: supabase-kt would send a request with the public key whenever it
 * knows no session. Here each request asks [keeper] for the user's token, and fails without one.
 */
@OptIn(SupabaseInternal::class) // httpConfig, as above
internal fun signedInClient(
    config: NetworkConfig,
    keeper: SessionKeeper,
    configure: SupabaseClientBuilder.() -> Unit = { install(Storage) },
): SupabaseClient {
    config.requireComplete()
    return createSupabaseClient(config.supabaseUrl, config.supabaseAnonKey) {
        accessToken = { keeper.accessToken() }
        install(Postgrest)
        install(Functions)
        httpConfig { install(reportRefusedToken(keeper::onRefused)) }
        configure()
    }
}

private fun NetworkConfig.requireComplete() = check(isComplete) {
    "Supabase is not configured. Copy android/local.properties.example to android/local.properties " +
        "and set supabase.url and supabase.anonKey."
}
