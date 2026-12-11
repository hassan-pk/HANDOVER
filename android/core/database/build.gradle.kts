plugins {
    alias(libs.plugins.handover.android.library)
    alias(libs.plugins.handover.android.hilt)
    alias(libs.plugins.handover.android.room)
    alias(libs.plugins.handover.android.robolectric)
}

dependencies {
    implementation(projects.core.common)

    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.turbine)
    androidTestImplementation(libs.androidx.room.testing)
}
