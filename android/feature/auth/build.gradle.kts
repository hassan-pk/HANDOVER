plugins {
    alias(libs.plugins.handover.android.feature)
    alias(libs.plugins.handover.android.robolectric)
}

dependencies {
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)
}
