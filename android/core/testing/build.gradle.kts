plugins {
    alias(libs.plugins.handover.android.library)
}

dependencies {
    api(projects.core.common)
    api(projects.core.data)
    api(libs.junit4)
    api(libs.kotlinx.coroutines.test)
    api(libs.turbine)
}
