package com.handover.core.data.session;

import com.handover.core.common.time.Clock;
import com.handover.core.network.NetworkConfig;
import com.handover.core.network.di.NetworkModuleKt;
import com.handover.core.network.remote.AssetRemoteDataSource;
import com.handover.core.network.remote.AuthRemoteDataSource;
import com.handover.core.network.remote.SupabaseAssetRemoteDataSource;
import com.handover.core.network.remote.SupabaseAuthRemoteDataSource;
import com.handover.core.network.session.SessionGate;
import com.handover.core.network.session.SessionKeeper;
import com.handover.core.network.session.SessionOwner;
import io.github.jan.supabase.SupabaseClient;
import io.github.jan.supabase.SupabaseClientBuilder;
import io.github.jan.supabase.auth.AuthConfig;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;
import kotlinx.serialization.json.Json;

/**
 * The network layer as the app builds it, with the real Supabase clients. In Java, because these
 * classes are internal to :core:network and Java does not know that word: nothing has to be opened
 * up, or built a second time, for a test of both layers together.
 */
final class SupabaseApp {
    final SupabaseClient publicClient;
    final SessionGate sessions;
    final AuthRemoteDataSource auth;
    final AssetRemoteDataSource assets;

    SupabaseApp(
            NetworkConfig config,
            Json json,
            Clock clock,
            SessionOwner owner,
            Function1<SupabaseClientBuilder, Unit> configure,
            Function1<SupabaseClientBuilder, Unit> configureSignedIn,
            Function1<AuthConfig, Unit> configureAuth) {
        SupabaseClient client = NetworkModuleKt.publicClient(config, configure, configureAuth);
        SessionKeeper keeper = new SessionKeeper(() -> client, clock, owner);
        SupabaseClient signedIn = NetworkModuleKt.signedInClient(config, keeper, configureSignedIn);
        publicClient = client;
        sessions = keeper;
        auth = new SupabaseAuthRemoteDataSource(config, () -> client, keeper);
        assets = new SupabaseAssetRemoteDataSource(() -> signedIn, json);
    }
}
