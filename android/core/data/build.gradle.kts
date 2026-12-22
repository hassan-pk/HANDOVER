plugins {
    alias(libs.plugins.handover.android.library)
    alias(libs.plugins.handover.android.hilt)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.handover.android.robolectric)
}

dependencies {
    api(projects.core.common)
    api(projects.core.model)
    implementation(projects.core.database)
    implementation(projects.core.network)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(projects.core.testing)
    // Robolectric tests run the real Room database and WorkManager workers.
    testImplementation(libs.androidx.room.runtime)
    testImplementation(libs.androidx.work.testing)
    // The real Supabase clients against a scripted server.
    testImplementation(libs.ktor.client.mock)
}
