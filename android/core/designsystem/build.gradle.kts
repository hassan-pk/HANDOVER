plugins {
    alias(libs.plugins.handover.android.library)
    alias(libs.plugins.handover.android.compose)
    // Compose UI tests of the motion components (liquid FAB, press feedback) on the JVM.
    alias(libs.plugins.handover.android.robolectric)
}

dependencies {
    testImplementation(projects.core.testing)
    api(libs.androidx.compose.foundation)
    api(libs.androidx.compose.material3)
    api(libs.androidx.compose.material.icons.extended)
    api(libs.androidx.compose.ui)
}
