plugins {
    alias(libs.plugins.handover.android.library)
    alias(libs.plugins.handover.android.compose)
}

dependencies {
    api(projects.core.designsystem)
    implementation(projects.core.common)
    implementation(projects.core.model)
}
