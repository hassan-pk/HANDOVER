import com.handover.buildlogic.libs
import com.handover.buildlogic.library
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

class AndroidHiltConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.google.devtools.ksp")
        pluginManager.apply("com.google.dagger.hilt.android")
        dependencies {
            add("implementation", libs.library("hilt-android"))
            add("ksp", libs.library("hilt-compiler"))
            // Hilt 2.61 brings a kotlin-metadata-jvm that cannot read classes compiled by Kotlin 2.5. Dagger
            // leaves this library unshaded so that it can follow the Kotlin version. A constraint only raises
            // it: once Hilt itself asks for the same version or a newer one, this line can go.
            constraints.add("ksp", libs.library("kotlin-metadata-jvm"))
        }
    }
}
