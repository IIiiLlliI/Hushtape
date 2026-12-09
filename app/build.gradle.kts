plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val offlineBundle = layout.projectDirectory.dir("../.gradle/offline-bundle")
val modelCheck = providers.gradleProperty("modelCheck").orNull == "true"

android {
    namespace = "com.example.hushtape"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = if (modelCheck) "com.example.hushtape.modelcheck" else "com.example.hushtape"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
    sourceSets {
        getByName("main") {
            assets.srcDir(offlineBundle.dir("assets"))
            jniLibs.srcDir(offlineBundle.dir("jniLibs"))
        }
        getByName("androidTest").assets.srcDir(offlineBundle.dir("test-assets"))
    }
    androidResources.noCompress += listOf("bin", "onnx")
}

val bundledModels = offlineBundle.dir("assets/offline-models")
val bundledLibraries = offlineBundle.dir("jniLibs/arm64-v8a")
val requiredOfflineFiles = listOf("base.bin", "segmentation.onnx", "embedding.onnx", "silero_vad.onnx", "LICENSES.txt")
    .map { bundledModels.file(it).asFile } + listOf("libhushtape_offline.so", "libsherpa-onnx-c-api.so", "libonnxruntime.so")
    .map { bundledLibraries.file(it).asFile }
abstract class VerifyOfflineBundle : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val artifacts: ConfigurableFileCollection

    @TaskAction
    fun checkBundle() {
        check(artifacts.files.all { it.isFile }) { "Prepare the verified offline bundle before building this variant." }
    }
}
val verifyOfflineBundle = tasks.register<VerifyOfflineBundle>("verifyOfflineBundle") { artifacts.from(requiredOfflineFiles) }
tasks.matching { it.name == "mergeReleaseAssets" || (modelCheck && it.name == "mergeDebugAssets") }
    .configureEach { dependsOn(verifyOfflineBundle) }

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation("androidx.graphics:graphics-shapes:1.1.0")
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
