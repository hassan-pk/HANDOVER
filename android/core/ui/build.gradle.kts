// Handover UI kit: stateless, theme-aware building blocks for the asset and handover screens.
// Depends only on the design system, the domain enums and Coil. No data layer, ViewModels or Hilt.
plugins {
    alias(libs.plugins.handover.android.library)
    alias(libs.plugins.handover.android.compose)
}

dependencies {
    api(projects.core.designsystem)
    api(projects.core.model)

    implementation(libs.androidx.core.ktx)
    implementation(libs.coil.compose)
}
