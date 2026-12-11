// Camera, QR and image building blocks: permission handling, QR scanning (ML Kit, offline),
// photo capture and processing, QR generation and printable labels.
plugins {
    alias(libs.plugins.handover.android.library)
    alias(libs.plugins.handover.android.compose)
    alias(libs.plugins.handover.android.hilt)
    alias(libs.plugins.handover.android.robolectric)
}

dependencies {
    implementation(projects.core.common)
    implementation(projects.core.designsystem)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.compose)
    implementation(libs.androidx.exifinterface)
    implementation(libs.mlkit.barcode.scanning)
    implementation(libs.zxing.core)
}
