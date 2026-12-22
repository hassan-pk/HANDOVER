plugins {
    alias(libs.plugins.handover.android.feature)
    alias(libs.plugins.handover.android.robolectric)
}

dependencies {
    implementation(projects.core.camera)
}
