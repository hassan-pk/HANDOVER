import java.util.Properties

plugins {
    alias(libs.plugins.handover.android.library)
    alias(libs.plugins.handover.android.hilt)
    alias(libs.plugins.kotlin.serialization)
}

// Supabase settings come from local.properties (developers) or environment variables (CI).
val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}

fun config(key: String, env: String): String =
    localProperties.getProperty(key) ?: providers.environmentVariable(env).orNull ?: ""

android {
    buildFeatures.buildConfig = true
    defaultConfig {
        buildConfigField("String", "SUPABASE_URL", "\"${config("supabase.url", "SUPABASE_URL")}\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"${config("supabase.anonKey", "SUPABASE_ANON_KEY")}\"")
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"${config("google.webClientId", "GOOGLE_WEB_CLIENT_ID")}\"")
    }
}

dependencies {
    implementation(projects.core.common)

    api(platform(libs.supabase.bom))
    api(libs.supabase.auth)
    api(libs.supabase.postgrest)
    api(libs.supabase.storage)
    api(libs.supabase.functions)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.kotlinx.serialization.json)

    // The real Supabase client against scripted HTTP responses.
    testImplementation(libs.ktor.client.mock)
}
