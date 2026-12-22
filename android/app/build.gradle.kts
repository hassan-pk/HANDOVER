plugins {
    alias(libs.plugins.handover.android.application)
    alias(libs.plugins.handover.android.compose)
    alias(libs.plugins.handover.android.robolectric)
    alias(libs.plugins.handover.android.hilt)
    alias(libs.plugins.kotlin.serialization)
}

// The web app that serves invitation links, https://<host>/invite/<token> (an Android App Link; its
// /.well-known/assetlinks.json lists this app). One setting for the manifest and the code:
// gradle.properties `handover.inviteLinkHost`, or -Phandover.inviteLinkHost=… for another deployment.
val inviteLinkHost: String = providers.gradleProperty("handover.inviteLinkHost").orNull ?: "handover-web-brown.vercel.app"
require(Regex("^[A-Za-z0-9.-]+$").matches(inviteLinkHost)) { "handover.inviteLinkHost must be a host name" }

android {
    // Change before the first Play Store upload; it can never change afterwards.
    namespace = "com.handover.app"

    defaultConfig {
        applicationId = "com.handover.app"
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["inviteLinkHost"] = inviteLinkHost
        buildConfigField("String", "INVITE_LINK_HOST", "\"$inviteLinkHost\"")
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Optimized like release (R8, not debuggable) but signed with the debug key and sharing the
        // debug application ID, so testers can install it over a debug build and judge real speed.
        // Debug builds of Compose apps run several times slower and are not representative.
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-preview"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation(libs.androidx.profileinstaller)
    implementation(projects.core.common)
    implementation(projects.core.model)
    implementation(projects.core.designsystem)
    implementation(projects.core.database)
    implementation(projects.core.network)
    implementation(projects.core.data)
    implementation(projects.core.ui)
    implementation(projects.core.camera)
    implementation(projects.feature.onboarding)
    implementation(projects.feature.auth)
    implementation(projects.feature.organization)
    implementation(projects.feature.profile)
    implementation(projects.feature.assets)
    implementation(projects.feature.scanner)
    implementation(projects.feature.handover)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.installreferrer)

    testImplementation(projects.core.testing)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
