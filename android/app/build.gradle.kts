import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.rnote.android"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.rnote.android"
        // Must match API in tools/engine/build-android.sh
        minSdk = 29
        targetSdk = 36
        versionCode = 3
        versionName = "0.1.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Lets builds of several branches be installed side by side: -PappSuffix=.ui
        applicationIdSuffix = providers.gradleProperty("appSuffix").orNull
    }
    buildTypes {
        release {
            // For installing it by hand: a debug build draws the interface much slower.
            // The key of this computer, so an update must be built here as well.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    // The fonts the web app has as well
    sourceSets.getByName("main").assets.directories.add("../../engine/crates/ink-text/fonts")
    // The fixtures of the engine
    sourceSets.getByName("androidTest").assets.directories.addAll(listOf("../../misc/file-tests", "../../docs/legacy-web/examples"))
}

/** The pen sounds of upstream as mono files, as in the web app. */
abstract class MakeSounds @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFile abstract val script: RegularFileProperty
    @get:InputDirectory abstract val source: DirectoryProperty
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction
    fun make() {
        exec.exec { commandLine("python3", script.get().asFile, source.get().asFile, output.get().asFile.resolve("sounds")) }
    }
}

val makeSounds = tasks.register<MakeSounds>("makeSounds") {
    script = rootProject.file("../tools/engine/make-sounds.py")
    source = rootProject.file("../crates/rnote-engine/data/sounds")
}
androidComponents.onVariants { it.sources.assets?.addGeneratedSourceDirectory(makeSounds, MakeSounds::output) }

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.core.ktx)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.graphics.core)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.junit)
    debugImplementation(libs.compose.ui.test.manifest)
}
