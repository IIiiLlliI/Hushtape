# 噤声 Hushtape

[English](README.en.md) · [项目结构](#项目结构)

Hushtape 是面向长时间课堂和会议的 Android 本地录音项目。它先保存原音，再提供离线转写、说话人区分、字幕回放和导出能力。开发与验收进度见 [规格](.spec/SPEC.md)和[任务清单](.spec/TASKS.md)。

[**下载 Android 安装包**](https://github.com/IIiiLlliI/Hushtape/releases/latest) · 适用于 Android 7.0 及以上的 ARM64 设备。安装包内置 Whisper Base，首次转写无需另外下载模型。

**从调试版迁移**　正式版使用独立签名。若手机已安装同包名的调试版，请先导出录音和字幕，核对文件后再卸载。卸载会清除应用内的录音、标记和设置，导出文件目前无法导回应用。

## 应用截图

| 录音库 | 录音与标记 | 字幕回听 | 波形与书签 |
| :---: | :---: | :---: | :---: |
| ![录音库](docs/screenshots/library.png) | ![录音与标记](docs/screenshots/recording.png) | ![字幕回听](docs/screenshots/transcript.png) | ![波形与书签](docs/screenshots/playback.png) |

<details>
<summary>查看更多截图 · 搜索、转写、模型和导出</summary>

| 全文搜索 | 批量转写 | 转写队列 | 重转写时阅读 |
| :---: | :---: | :---: | :---: |
| ![全文搜索](docs/screenshots/search.png) | ![批量转写](docs/screenshots/batch.png) | ![转写队列](docs/screenshots/queue.png) | ![重转写时阅读](docs/screenshots/retranscribe.png) |

| 设置 | 离线模型 | 选择录音 | 导出格式 |
| :---: | :---: | :---: | :---: |
| ![设置](docs/screenshots/settings.png) | ![离线模型](docs/screenshots/models.png) | ![选择录音](docs/screenshots/selection.png) | ![导出格式](docs/screenshots/export.png) |

</details>

## 项目结构

改页面从 [feature/](app/src/main/java/com/example/hushtape/feature) 开始，页面入口以 `Screen.kt` 结尾。跨页面跳转由 [navigation/](app/src/main/java/com/example/hushtape/navigation) 处理。录音、转写和文件读写各自独立，公共控件放在 [ui/](app/src/main/java/com/example/hushtape/ui)。

```text
app/
├── build.gradle.kts                  应用构建配置、依赖和原生库编译配置
└── src/
    ├── main/
    │   ├── AndroidManifest.xml       权限、启动入口和后台服务声明
    │   ├── java/com/example/hushtape/
    │   │   ├── MainActivity.kt       应用入口、权限申请和录音控制
    │   │   ├── HushtapeApp.kt        根布局、系统边距和全局消息
    │   │   ├── navigation/           页面注册、主页标签、返回栈和转场
    │   │   ├── feature/              功能页面、录音操作与共用多选页
    │   │   │   ├── home/             录音卡片、分类与录音库
    │   │   │   ├── detail/           实时录音、回放、字幕和时间标记
    │   │   │   ├── search/           搜索框和结果列表
    │   │   │   ├── transcription/    任务列表和转写控制
    │   │   │   ├── settings/         设置主页、录音通知与模型管理
    │   │   │   └── export/           导出格式、预览、保存和系统分享
    │   │   ├── recording/            麦克风前台服务
    │   │   │   ├── session/          会话状态和录音工作线程
    │   │   │   ├── storage/          录音、分类、书签、字幕读取与检索
    │   │   │   ├── notification/     通知外观与偏好存储
    │   │   │   └── playback/         播放器和波形读取
    │   │   ├── audio/                回放与转写共用的音频解码
    │   │   ├── offline/              转写服务、队列、模型管理和 JNI 入口
    │   │   │   ├── models/           模型描述、参数和文件校验
    │   │   │   └── pipeline/         音频分段、检查点和字幕时间轴
    │   │   ├── export/               文件生成、缓存和保存
    │   │   └── ui/
    │   │       ├── components/       标签栏、列表、按钮和弹窗
    │   │       ├── motion/           手势、按压和滚动反馈
    │   │       └── theme/            配色、字体和动效参数
    │   ├── cpp/                      离线推理的 C++ 实现和 CMake 构建脚本
    │   ├── res/                      图形、界面文案、主题和 XML 配置
    │   └── keepRules/                R8 代码压缩与混淆的保留规则
    ├── test/                         在电脑上运行的单元测试
    └── androidTest/                  在真机或模拟器上运行的模型和界面测试
```

### 按功能找代码

| 想了解的功能 | 从哪里开始读 |
| --- | --- |
| 首页如何显示 | [MainScreen.kt](app/src/main/java/com/example/hushtape/navigation/MainScreen.kt) 选择标签，[HomeScreen.kt](app/src/main/java/com/example/hushtape/feature/home/HomeScreen.kt) 组装标题、搜索入口、录音卡片和录音库。 |
| 页面如何跳转 | [Routes.kt](app/src/main/java/com/example/hushtape/navigation/Routes.kt) 定义参数，[AppNavigation.kt](app/src/main/java/com/example/hushtape/navigation/AppNavigation.kt) 处理跳转，[Transitions.kt](app/src/main/java/com/example/hushtape/navigation/Transitions.kt) 处理手势和动画。 |
| 如何修改底部导航栏 | [NavigationBar.kt](app/src/main/java/com/example/hushtape/navigation/NavigationBar.kt) 定义三个标签，[ElasticTabBar.kt](app/src/main/java/com/example/hushtape/ui/components/ElasticTabBar.kt) 实现与音频、文本页共用的滑动效果。 |
| 录音如何保存 | [RecordingService.kt](app/src/main/java/com/example/hushtape/recording/RecordingService.kt) 负责采集，[RecordingRuntime.kt](app/src/main/java/com/example/hushtape/recording/session/RecordingRuntime.kt) 串行提交变更，[RecordingStore.kt](app/src/main/java/com/example/hushtape/recording/storage/RecordingStore.kt) 管理文件和恢复。 |
| 书签如何保存 | [BookmarkList.kt](app/src/main/java/com/example/hushtape/feature/detail/BookmarkList.kt) 处理编辑和显示，[BookmarkStore.kt](app/src/main/java/com/example/hushtape/recording/storage/BookmarkStore.kt) 读写时间标记。 |
| 搜索如何工作 | [SearchScreen.kt](app/src/main/java/com/example/hushtape/feature/search/SearchScreen.kt) 管理输入和结果，[RecordingSearch.kt](app/src/main/java/com/example/hushtape/recording/storage/RecordingSearch.kt) 匹配标题和字幕。 |
| 转写任务如何执行 | [TasksScreen.kt](app/src/main/java/com/example/hushtape/feature/transcription/TasksScreen.kt) 展示任务，[TranscriptionQueue.kt](app/src/main/java/com/example/hushtape/offline/TranscriptionQueue.kt) 管理调度，[TranscriptionQueueState.kt](app/src/main/java/com/example/hushtape/offline/TranscriptionQueueState.kt) 定义任务顺序与暂停规则，[TranscriptionQueueStore.kt](app/src/main/java/com/example/hushtape/offline/TranscriptionQueueStore.kt) 保存与恢复队列，[TranscriptionPipeline.kt](app/src/main/java/com/example/hushtape/offline/TranscriptionPipeline.kt) 处理单条录音。 |
| 如何识别语音、区分说话人 | [OfflineInference.kt](app/src/main/java/com/example/hushtape/offline/OfflineInference.kt) 声明 JNI 接口，原生实现在 [offline_engine.cpp](app/src/main/cpp/offline_engine.cpp)。 |
| 字幕如何跟随播放进度 | [TranscriptTimeline.kt](app/src/main/java/com/example/hushtape/offline/pipeline/TranscriptTimeline.kt) 合并时间片段，[TranscriptPage.kt](app/src/main/java/com/example/hushtape/feature/detail/TranscriptPage.kt) 负责高亮和滚动。 |
| 如何修改设置 | [SettingsScreen.kt](app/src/main/java/com/example/hushtape/feature/settings/SettingsScreen.kt) 提供设置入口，[ModelScreen.kt](app/src/main/java/com/example/hushtape/feature/settings/ModelScreen.kt) 和 [NotificationScreen.kt](app/src/main/java/com/example/hushtape/feature/settings/NotificationScreen.kt) 分别处理模型与通知。 |
| 如何导出 | [RecordingSelectionScreen.kt](app/src/main/java/com/example/hushtape/feature/RecordingSelectionScreen.kt) 与批量转写共用录音多选，[ExportScreen.kt](app/src/main/java/com/example/hushtape/feature/export/ExportScreen.kt) 处理交互，[RecordingExport.kt](app/src/main/java/com/example/hushtape/export/RecordingExport.kt) 生成文件，[ExportFiles.kt](app/src/main/java/com/example/hushtape/export/ExportFiles.kt) 管理临时产物和目标文档。 |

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

- 普通调试构建可直接录音和回放。离线转写需要模型文件和原生推理库，首次克隆后需单独准备。制作 ARM64 离线包时，另安装 Python 3.12+、CMake、Ninja 和 Android NDK r28c。运行 `python tools/prepare_offline_models.py --ndk <NDK目录>`，再运行 `:app:assembleDebug` 或 `:app:assembleRelease`。脚本校验下载并生成 `.gradle/offline-bundle`，发布构建会检查模型、许可和原生库是否齐备。
- 离线包默认使用多语言 Whisper Base（`base-q5_1`）。在「设置 → 离线模型」中可以下载并切换 Whisper Tiny、Small、Medium、Large-v3 Turbo、Zipformer Small、FireRedASR2 CTC 和 SenseVoice Small。说话人区分默认关闭。详见[模型目录](app/src/main/java/com/example/hushtape/offline/models/AsrModel.kt)和[真机测量](.spec/tasks/05_offline-models.md)。
- 要复现离线推理，安装 FFmpeg 后运行 `python tools/create_offline_test_sample.py`。给准备脚本加上 `--sample .gradle/model-lab/sample.pcm`，再用 `-PmodelCheck=true` 构建 `:app:assembleDebug` 和 `:app:assembleDebugAndroidTest`。在 ARM64 设备开启飞行模式并关闭 Wi‑Fi，安装两个 APK，通过 `adb shell am instrument -w -e class 'com.example.hushtape.offline.OfflineModelsDeviceTest#bundledModelsResolveAndRunWithRadiosOff' com.example.hushtape.modelcheck.test/androidx.test.runner.AndroidJUnitRunner` 运行。
- 完整长录音验收见[任务 10](.spec/tasks/10_device-acceptance.md)。记录机型和系统版本，锁屏录制 60 分钟，点通知返回应用，在首页或录音详情页点「结束并保存」，抽查原音开头、中间和末尾，再检查离线转写的跨段时间轴。

## 协作

从 `main` 建立短期 `feat/*` 或 `fix/*` 分支，每次处理 1～2 个任务。提交采用 Conventional Commits，例如 `feat(recording): add pause and resume` 或 `fix(storage): preserve audio on index failure`。向 `main` 提 PR 时写明关联任务、改动和验证结果，检查 [Actions](https://github.com/IIiiLlliI/Hushtape/actions) 中的 `Debug build and unit tests` 后合并。任务验收完成后更新 [任务清单](.spec/TASKS.md) 和「交接备忘」。
