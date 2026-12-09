# 噤声 Hushtape

[English](README.en.md)

Hushtape 是面向长时间课堂和会议的 Android 本地录音项目。它先保存原音，再提供离线转写、说话人区分、字幕回放和导出能力。开发与验收进度见 [规格](.spec/SPEC.md)和[任务清单](.spec/TASKS.md)。

## 构建

1. 安装 JDK 25、Android SDK Platform 37.0 和 Build-Tools 36.0.0。将 `JAVA_HOME` 指向 JDK 25，或在 Android Studio 中将它选为 Gradle JDK。SDK 组件可用 SDK Manager 安装，也可运行 `sdkmanager --install 'platforms;android-37.0' 'build-tools;36.0.0'`。
2. 用 Android Studio 打开仓库以生成 `local.properties`，或将环境变量 `ANDROID_HOME` 指向 SDK 安装目录。项目使用自带的 Gradle Wrapper 9.6.0，首次构建需要联网下载 Gradle 和依赖。
3. 在仓库根目录运行以下命令。

   ```powershell
   # Windows PowerShell
   .\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --console=plain
   ```

   ```sh
   # macOS / Linux
   ./gradlew :app:assembleDebug :app:testDebugUnitTest --console=plain
   ```

调试 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`，单测报告入口为 `app/build/reports/tests/testDebugUnitTest/index.html`。

## 模型准备与离线验收

- 普通调试构建可直接运行。制作 ARM64 离线包时，另安装 Python 3.12+、CMake、Ninja 和 Android NDK r28c。运行 `python tools/prepare_offline_models.py --ndk <NDK目录>`，再运行 `:app:assembleDebug` 或 `:app:assembleRelease`。脚本校验下载并生成 `.gradle/offline-bundle`，发布构建会检查模型、许可和原生库是否齐备。
- 随包默认使用多语言 Whisper `base-q5_1`，设置可下载并启用 `small-q5_1`。说话人区分使用 sherpa-onnx 和随包的两份 ONNX 模型。[真机测量和模型来源](.spec/tasks/05_offline-models.md)。
- 要复现离线推理，安装 FFmpeg 后运行 `python tools/create_offline_test_sample.py`。给准备脚本加上 `--sample .gradle/model-lab/sample.pcm`，再用 `-PmodelCheck=true` 构建 `:app:assembleDebug` 和 `:app:assembleDebugAndroidTest`。在 ARM64 设备开启飞行模式并关闭 Wi‑Fi，安装两个 APK，通过 `adb shell am instrument -w -e class 'com.example.hushtape.offline.OfflineModelsDeviceTest#bundledModelsResolveAndRunWithRadiosOff' com.example.hushtape.modelcheck.test/androidx.test.runner.AndroidJUnitRunner` 运行。
- 完整长录音验收见[任务 10](.spec/tasks/10_device-acceptance.md)。记录机型和系统版本，锁屏录制 60 分钟，从通知结束，抽查原音开头、中间和末尾，再检查离线转写的跨段时间轴。

## 协作

从 `main` 建立短期 `feat/*` 或 `fix/*` 分支，每次处理 1～2 个任务。提交采用 Conventional Commits，例如 `feat(recording): add pause and resume` 或 `fix(storage): preserve audio on index failure`。向 `main` 提 PR 时写明关联任务、改动和验证结果，检查 [Actions](https://github.com/IIiiLlliI/Hushtape/actions) 中的 `Debug build and unit tests` 后合并。任务验收完成后更新 `TASKS.md` 和「交接备忘」。
