# 噤声 Hushtape

[English](README.en.md)

Hushtape 是面向长时间课堂和会议的 Android 本地录音项目。项目计划先保存原音，再提供离线转写、说话人区分、字幕回放和导出。当前处于构建基线阶段，功能和验收进度见 [规格](.spec/SPEC.md)与[任务清单](.spec/TASKS.md)。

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

- 构建基线不需要模型。做选型时，按[任务 05](.spec/tasks/05_offline-models.md)在 ARM64 真机上使用同一中文样本对比 Whisper.cpp 多语言量化 base 和 small，并验证 sherpa-onnx 说话人区分。将候选权重留在本地，记录版本、来源、校验值和许可。默认模型选定后，由任务 05 确定随包获取和打包方式。
- 随包模型和转写接通后，在真机全新安装 APK，首次启动前开启飞行模式并确认 Wi-Fi 关闭。录制两人交替说话的中文样本，保存并回放，触发转写，检查字幕时间戳、原语言和说话人标签。
- 完整长录音验收见[任务 10](.spec/tasks/10_device-acceptance.md)。记录机型和系统版本，锁屏录制 60 分钟，从通知结束，抽查原音开头、中间和末尾，再检查离线转写的跨段时间轴。

## 协作

从 `main` 建立短期 `feat/*` 或 `fix/*` 分支，每次处理 1～2 个任务。提交采用 Conventional Commits，例如 `feat(recording): add pause and resume` 或 `fix(storage): preserve audio on index failure`。向 `main` 提 PR 时写明关联任务、改动和验证结果，检查 [Actions](https://github.com/IIiiLlliI/Hushtape/actions) 中的 `Debug build and unit tests` 后合并。任务验收完成后更新 `TASKS.md` 和「交接备忘」。
