import androidx.room.gradle.RoomExtension
import com.android.build.api.variant.AndroidComponentsExtension
import com.android.build.api.variant.HasHostTests
import com.handover.buildlogic.libs
import com.handover.buildlogic.library
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

class AndroidRoomConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("androidx.room")
        pluginManager.apply("com.google.devtools.ksp")
        // Exported schemas are committed so migrations can be tested and reviewed.
        extensions.configure<RoomExtension> { schemaDirectory("$projectDir/schemas") }
        // The Room plugin adds them to instrumented-test assets; JVM (Robolectric) migration tests need them too.
        extensions.configure<AndroidComponentsExtension<*, *, *>>("androidComponents") {
            onVariants { variant ->
                (variant as? HasHostTests)?.hostTests?.values?.forEach { it.sources.assets?.addStaticSourceDirectory("$projectDir/schemas") }
            }
        }
        dependencies {
            add("implementation", libs.library("androidx-room-runtime"))
            add("implementation", libs.library("androidx-room-ktx"))
            add("ksp", libs.library("androidx-room-compiler"))
            add("testImplementation", libs.library("androidx-room-testing"))
        }
    }
}
