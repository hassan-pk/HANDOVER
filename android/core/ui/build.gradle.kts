// Shared UI: the handover UI kit (stateless, theme-aware building blocks for asset and handover
// screens) plus app-wide pieces such as form scaffolds and user-facing error messages.
// No data layer, ViewModels or Hilt.
plugins {
    alias(libs.plugins.handover.android.library)
    alias(libs.plugins.handover.android.compose)
    alias(libs.plugins.handover.android.robolectric)
}

dependencies {
    testImplementation(projects.core.testing)
    api(projects.core.designsystem)
    api(projects.core.model)

    // Navigator, shared by every NavHost.
    api(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(projects.core.common)
    implementation(libs.androidx.core.ktx)
    implementation(libs.coil.compose)
}
