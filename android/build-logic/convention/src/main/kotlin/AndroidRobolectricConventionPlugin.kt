import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.LibraryExtension
import com.handover.buildlogic.libs
import com.handover.buildlogic.library
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.withType

/**
 * JVM unit tests that use real Android APIs through Robolectric (Room, WorkManager, Bitmap/EXIF,
 * Compose UI). Apply after the application or library convention plugin.
 *
 * Each module pins the emulated SDK in `src/test/resources/robolectric.properties`. Robolectric
 * downloads the matching `android-all-instrumented` jar from Maven Central on first use.
 * When the module also uses Compose, the Compose UI test APIs (`createComposeRule`) are added too.
 */
class AndroidRobolectricConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        val android: CommonExtension = extensions.findByType(ApplicationExtension::class.java)
            ?: extensions.getByType(LibraryExtension::class.java)
        // Robolectric needs the merged resources, assets and manifest of the module under test.
        android.testOptions.unitTests.isIncludeAndroidResources = true

        dependencies {
            add("testImplementation", libs.library("robolectric"))
            add("testImplementation", libs.library("androidx-test-core"))
            add("testImplementation", libs.library("androidx-test-ext-junit"))
        }
        pluginManager.withPlugin("org.jetbrains.kotlin.plugin.compose") {
            dependencies {
                add("testImplementation", platform(libs.library("androidx-compose-bom")))
                add("testImplementation", libs.library("androidx-compose-ui-test-junit4"))
                // Declares the empty ComponentActivity that createComposeRule() launches.
                add("testImplementation", libs.library("androidx-compose-ui-test-manifest"))
            }
        }
        tasks.withType<Test>().configureEach {
            // An emulated Android framework per test class needs more than the default heap.
            maxHeapSize = "2g"
        }
    }
}
