package com.handover.buildlogic

import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.GradleException
import org.gradle.api.Project
import java.io.StringReader
import java.util.Properties

/**
 * Release signing and CI version overrides for the application module.
 *
 * Signing credentials come from environment variables (CI) or, failing that, from the git-ignored
 * `android/keystore.properties` (local builds):
 *
 * | Environment variable         | keystore.properties key |
 * |------------------------------|-------------------------|
 * | `HANDOVER_KEYSTORE_FILE`     | `storeFile`             |
 * | `HANDOVER_KEYSTORE_PASSWORD` | `storePassword`         |
 * | `HANDOVER_KEY_ALIAS`         | `keyAlias`              |
 * | `HANDOVER_KEY_PASSWORD`      | `keyPassword`           |
 *
 * A relative keystore path is resolved against the `android/` directory. When credentials are
 * missing or incomplete, release builds still assemble, unsigned, and a warning is logged:
 * configuration never fails because of signing.
 *
 * `HANDOVER_VERSION_CODE` and `HANDOVER_VERSION_NAME` override the version declared in
 * `app/build.gradle.kts` for every variant (used by the release workflow).
 *
 * See docs/release/RELEASING.md.
 */
internal fun Project.configureRelease(extension: ApplicationExtension) {
    val signing = releaseSigning()
    if (signing != null) {
        val config = extension.signingConfigs.create("release") {
            storeFile = signing.storeFile
            storePassword = signing.storePassword
            keyAlias = signing.keyAlias
            keyPassword = signing.keyPassword
        }
        extension.buildTypes.getByName("release").signingConfig = config
    }
    configureVersionOverrides()
}

private class ReleaseSigning(
    val storeFile: java.io.File,
    val storePassword: String,
    val keyAlias: String,
    val keyPassword: String,
)

private fun Project.releaseSigning(): ReleaseSigning? {
    fun env(name: String): String? = providers.environmentVariable(name).orNull?.takeIf { it.isNotBlank() }

    val propertiesFile = rootProject.layout.projectDirectory.file("keystore.properties")
    val fileProperties = Properties().apply {
        providers.fileContents(propertiesFile).asText.orNull?.let { load(StringReader(it)) }
    }
    fun file(key: String): String? = fileProperties.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }

    val fromEnv = env("HANDOVER_KEYSTORE_FILE") != null
    val source = if (fromEnv) "environment variables" else "android/keystore.properties"
    val values = if (fromEnv) {
        listOf(
            "HANDOVER_KEYSTORE_FILE" to env("HANDOVER_KEYSTORE_FILE"),
            "HANDOVER_KEYSTORE_PASSWORD" to env("HANDOVER_KEYSTORE_PASSWORD"),
            "HANDOVER_KEY_ALIAS" to env("HANDOVER_KEY_ALIAS"),
            "HANDOVER_KEY_PASSWORD" to env("HANDOVER_KEY_PASSWORD"),
        )
    } else {
        listOf(
            "storeFile" to file("storeFile"),
            "storePassword" to file("storePassword"),
            "keyAlias" to file("keyAlias"),
            "keyPassword" to file("keyPassword"),
        )
    }

    if (values.all { it.second == null }) {
        warnUnsigned("no signing credentials found (set HANDOVER_KEYSTORE_* or create android/keystore.properties)")
        return null
    }
    val missing = values.filter { it.second == null }.map { it.first }
    if (missing.isNotEmpty()) {
        warnUnsigned("incomplete signing credentials in $source, missing: ${missing.joinToString()}")
        return null
    }
    val (storePath, storePassword, keyAlias, keyPassword) = values.map { it.second!! }
    val storeFile = rootProject.file(storePath)
    if (!storeFile.isFile) {
        warnUnsigned("keystore file from $source does not exist: $storeFile")
        return null
    }
    return ReleaseSigning(storeFile, storePassword, keyAlias, keyPassword)
}

private fun Project.warnUnsigned(reason: String) {
    logger.warn("w: Handover release builds will be UNSIGNED: $reason. See docs/release/RELEASING.md.")
}

private fun Project.configureVersionOverrides() {
    val versionCode = providers.environmentVariable("HANDOVER_VERSION_CODE").orNull?.trim()?.takeIf { it.isNotEmpty() }
        ?.let { raw ->
            raw.toIntOrNull()?.takeIf { it in 1..2_100_000_000 }
                ?: throw GradleException("HANDOVER_VERSION_CODE must be an integer between 1 and 2100000000, was '$raw'.")
        }
    val versionName = providers.environmentVariable("HANDOVER_VERSION_NAME").orNull?.trim()?.takeIf { it.isNotEmpty() }
    if (versionCode == null && versionName == null) return

    logger.lifecycle(
        "Handover version override: versionCode=${versionCode ?: "(default)"}, versionName=${versionName ?: "(default)"}",
    )
    extensions.getByType(ApplicationAndroidComponentsExtension::class.java).onVariants { variant ->
        variant.outputs.forEach { output ->
            versionCode?.let { output.versionCode.set(it) }
            versionName?.let { output.versionName.set(it) }
        }
    }
}
