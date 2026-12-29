// Android 应用、Compose 和离线资源打包。普通调试构建允许缺少本地模型包，release 与 modelCheck 变体显式检查离线制品。

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val offlineBundle = layout.projectDirectory.dir("../.gradle/offline-bundle")
val modelCheck = providers.gradleProperty("modelCheck").orNull == "true"

android {
    namespace = "com.example.hushtape"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        // 模型验收变体使用独立应用标识，设备测试的模型偏好和录音目录与普通安装隔离。
        applicationId =
            if (modelCheck) "com.example.hushtape.modelcheck" else "com.example.hushtape"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"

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
    // 目录结构由 prepare_offline_models.py 生成，测试夹具仅加入 androidTest 的资源集。
    sourceSets {
        getByName("main") {
            assets.srcDir(offlineBundle.dir("assets"))
            jniLibs.srcDir(offlineBundle.dir("jniLibs"))
        }
        getByName("androidTest").assets.srcDir(offlineBundle.dir("test-assets"))
    }
    androidResources.noCompress += listOf("bin", "onnx")
}

// 资源目录由 prepare_offline_models.py 生成，权重与原生库分别进入 assets 和 jniLibs。
val bundledModels = offlineBundle.dir("assets/offline-models")
val bundledLibraries = offlineBundle.dir("jniLibs/arm64-v8a")
val requiredOfflineFiles =
    listOf("base.bin", "segmentation.onnx", "embedding.onnx", "silero_vad.onnx", "LICENSES.txt")
        .map { bundledModels.file(it).asFile } + listOf(
        "libhushtape_offline.so",
        "libsherpa-onnx-c-api.so",
        "libonnxruntime.so"
    )
        .map { bundledLibraries.file(it).asFile }

/** 校验打包所需的文件集合。文件完整性由模型准备流程负责，此任务只检查构建输入是否存在。 */
abstract class VerifyOfflineBundle : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val artifacts: ConfigurableFileCollection

    @TaskAction
    fun checkBundle() {
        check(artifacts.files.all { it.isFile }) { "Prepare the verified offline bundle before building this variant." }
    }
}

val verifyOfflineBundle =
    tasks.register<VerifyOfflineBundle>("verifyOfflineBundle") { artifacts.from(requiredOfflineFiles) }
// 正式构建和显式启用模型检查的调试构建在合并资源前执行检查。
tasks.matching { it.name == "mergeReleaseAssets" || (modelCheck && it.name == "mergeDebugAssets") }
    .configureEach { dependsOn(verifyOfflineBundle) }

dependencies {
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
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
