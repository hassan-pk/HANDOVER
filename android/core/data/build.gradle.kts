plugins {
    alias(libs.plugins.handover.android.library)
    alias(libs.plugins.handover.android.hilt)
}

dependencies {
    api(projects.core.common)
    api(projects.core.model)
    implementation(projects.core.database)
    implementation(projects.core.network)

    implementation(libs.androidx.datastore.preferences)

    testImplementation(projects.core.testing)
}
