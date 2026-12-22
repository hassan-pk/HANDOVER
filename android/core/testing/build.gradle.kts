plugins {
    alias(libs.plugins.handover.android.library)
    alias(libs.plugins.handover.android.compose)
}

dependencies {
    api(projects.core.common)
    api(projects.core.data)
    api(libs.junit4)
    api(libs.kotlinx.coroutines.test)
    api(libs.turbine)
    // ScreenTest: draws whole screens on the JVM.
    implementation(projects.core.designsystem)
    api(platform(libs.androidx.compose.bom))
    api(libs.androidx.compose.ui.test.junit4)
    api(libs.robolectric)
}
