import com.android.build.api.dsl.ApplicationExtension
import com.handover.buildlogic.configureKotlinAndroid
import com.handover.buildlogic.configureRelease
import com.handover.buildlogic.libs
import com.handover.buildlogic.version
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.application")
        extensions.configure<ApplicationExtension> {
            configureKotlinAndroid(this)
            defaultConfig.targetSdk = libs.version("targetSdk").toInt()
            buildFeatures.buildConfig = true
            configureRelease(this)
        }
    }
}
