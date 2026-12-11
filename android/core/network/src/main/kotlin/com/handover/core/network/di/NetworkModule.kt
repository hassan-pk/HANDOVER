package com.handover.core.network.di

import com.handover.core.network.NetworkConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.functions.Functions
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.storage.Storage
import io.github.jan.supabase.storage.storage
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.functions.functions
import javax.inject.Singleton
import kotlinx.serialization.json.Json

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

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
    fun provideSupabaseClient(config: NetworkConfig): SupabaseClient {
        check(config.isComplete) {
            "Supabase is not configured. Copy android/local.properties.example to android/local.properties " +
                "and set supabase.url and supabase.anonKey."
        }
        return createSupabaseClient(config.supabaseUrl, config.supabaseAnonKey) {
            install(Auth) {
                scheme = "handover"
                host = "auth-callback"
            }
            install(Postgrest)
            install(Storage)
            install(Functions)
        }
    }

    @Provides
    fun provideAuth(client: SupabaseClient): Auth = client.auth

    @Provides
    fun providePostgrest(client: SupabaseClient): Postgrest = client.postgrest

    @Provides
    fun provideStorage(client: SupabaseClient): Storage = client.storage

    @Provides
    fun provideFunctions(client: SupabaseClient): Functions = client.functions
}
