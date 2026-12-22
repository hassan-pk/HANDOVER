// Handover flows (M4): create wizard, receiver inspection and answer, handover details with the
// receipt, the Handovers tab, the Home dashboard and the Activity tab.
plugins {
    alias(libs.plugins.handover.android.feature)
    alias(libs.plugins.handover.android.robolectric)
}

dependencies {
    implementation(projects.core.camera)
    implementation(libs.androidx.core.ktx)
    implementation(libs.coil.compose)
}
