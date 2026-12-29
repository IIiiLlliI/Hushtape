# 实施任务

每项按可独立验收的功能或交付物组织。任务内的 AC 是验收检查点。先跑构建与真机风险项，长录音、模型下载和推理等待单独计时。

- [x] [01_project-workflow](tasks/01_project-workflow.md) · 项目构建与 GitHub 协作
- [x] [02_background-recording](tasks/02_background-recording.md) · 后台录音与恢复
- [x] [03_recording-library](tasks/03_recording-library.md) · 录音页、历史与回放
- [x] [04_recording-folders](tasks/04_recording-folders.md) · 文件夹管理与拖拽归类
- [x] [05_offline-models](tasks/05_offline-models.md) · 离线模型真机选型与分发
- [x] [06_transcription-pipeline](tasks/06_transcription-pipeline.md) · 长音频转写与说话人时间线
- [x] [07_transcription-queue](tasks/07_transcription-queue.md) · 后台转写队列与录音优先
- [x] [08_transcript-playback](tasks/08_transcript-playback.md) · 字幕回放、说话人改名与重新转写
- [x] [09_batch-export](tasks/09_batch-export.md) · 录音与字幕批量导出
- [x] [10_device-acceptance](tasks/10_device-acceptance.md) · 真机长录音验收与隐私

## 转写性能优化

- [ ] [11_transcription-performance](fix/11_transcription-performance.md) · 诊断、文字优先、VAD 和 Tiny 接入已完成。仅剩 Tiny/Base 同样本真机对比，手机空闲时测量，可与功能开发分开推进。

- [x] 模型管理扩展 · 进度、失败原因、重试、删除、更多模型及详情（用户确认 05 验收完成）
- [x] 设置重复项修复 · 说话人开关只保留一处

## 下一阶段

13–15 完善检索与回听，16 独立推进，复用现有转写队列。12 已取消，保留编号。

- [x] [13_recording-search](tasks/13_recording-search.md) · 本地录音与字幕搜索
- [x] [14_playback-navigation](tasks/14_playback-navigation.md) · 长录音回放与定位
- [x] [15_recording-bookmarks](tasks/15_recording-bookmarks.md) · 课堂和会议时间标记
- [x] [16_transcription-queue-overview](tasks/16_transcription-queue-overview.md) · 独立转写任务页、拖拽排序与批量转写

- [x] [17_prototype-handoff](tasks/17_prototype-handoff.md) · 按 Figma 本地交付包重构 Android 主要页面及交互
- [x] [18_offline-model-catalog-expansion](tasks/18_offline-model-catalog-expansion.md) · 接入 Zipformer Small、FireRedASR2 CTC、SenseVoice Small，重写 Whisper 参数展示
- [x] [19_user-dialogue-ui-motion](tasks/19_user-dialogue-ui-motion.md) · 用户对话任务：2026-12-07～09 UI、动效、交互及通知迭代交付记录已归档；剩余收口单独列为 5 项 UI 任务，不代表实机帧率全部通过。

后续只接取 [5 项 UI 收尾任务](ui-tasks/README.md)，当前规范见 [UI 设计指南](UI_GUIDE.md)。原 25 项已归档，不重新逐项开发；用户负责主要视觉验收，代理做必要构建与定向逻辑核对。

## 交接备忘

- 2026-12-28 · 项目重构 · 页面按功能移入 `feature/`，导航改用 Navigation 3。批量转写和导出共用录音选择页。队列的状态计算、持久化和调度分开，修复录音抢占后多锁住一条等待任务的问题。已有字幕在重转写期间保持可读。
- 本次验证包含无模型调试构建、61 项 JVM 测试、设备测试源码编译与 Lint。独立模拟器上 10 项设备测试通过。带模型的调试包按 ARM64 安装后，可在飞行模式下完成两条样音转写、关键词定位和导出。分类拖动后的落盘结果和长时间锁屏录音仍需复核。

- 2026-12-05 · 01 · 更新 `README.md`、`README.en.md`、`.gitignore`、`.gitattributes` 和 `.github/workflows/android.yml`。本地使用 Temurin 25.0.3、Gradle 9.6.0、Android SDK Platform 37.0（修订 2）和 Build-Tools 36.0.0，调试构建成功并生成 `app/build/outputs/apk/debug/app-debug.apk`，1 项单测通过。GitHub `main` 的[调试构建与单测](https://github.com/IIiiLlliI/Hushtape/actions/runs/47526262703)通过。
- 2026-12-05 · 02 · 新增 `recording/` 内的录音服务、状态、存储和页面，更新 `MainActivity.kt`、`AndroidManifest.xml`、`strings.xml` 和 `.gitignore`，补充计时和存储单测。构建、6 项单测和 Lint 通过。真机锁屏、通知结束及回放和模拟器异常路径见[验收记录](tasks/02_background-recording.md#验收记录)。
- 2026-12-05 · 03 · 更新 `MainActivity.kt`、`recording/` 内的页面、存储、服务与状态，新增 `RecordingDetails.kt`、`RecordingPlayback.kt` 和 `SavedWaveform.kt`，更新主题和文本资源。调试构建、8 项单测及 Lint 通过，真机和模拟器结果见[验收记录](tasks/03_recording-library.md#验收记录)。
- 2026-12-06 · 04 · 新增 `RecordingFolders.kt`、`RecordingHistory.kt` 和 `RecordingFolderStoreTest.kt`，更新录音状态、详情移动菜单、文本资源与 `SPEC.md`。调试构建、11 项单测和 Lint 通过，分类位置、拖拽和原音回放见[验收记录](tasks/04_recording-folders.md#验收记录)。
- 2026-12-06 · 05 进行中 · 新增 `offline/`、`app/src/main/cpp/` 和模型准备脚本，更新 `app/build.gradle.kts`、设置入口和双语 README。已完成真机命令行对照、随包检查及本地单测，手机应用内离线推理和可选模型操作交由用户验证。[真机交接](tasks/05_offline-models.md#真机交接)
- 2026-12-06 · 06 实现已接入，真机待验收 · 更新 `offline_engine.cpp` 和 `offline/` 的分段推理、字幕时间线及结果文件，抽取 `AudioDecoder.kt` 与波形共用，并更新录音存储和详情文本读取。3 项新增单测验证重采样、有界窗口和跨窗标签匹配。[管线接口](tasks/06_transcription-pipeline.md#管线接口)
- 2026-12-06 · 07 实现已接入，真机待验收 · 新增 `TranscriptionQueue.kt`、`TranscriptionService.kt`、`TranscriptionCheckpoint.kt`、`TranscriptionControls.kt` 和队列单测。更新录音详情、设置、录音启动与保存、推理管线、JNI 和 Manifest。调试构建、18 项单测及 Lint 通过。[实现与验收交接](tasks/07_transcription-queue.md#实现与验收交接)
- 2026-12-06 · 08 实现已接入，真机待验收 · 新增 `TranscriptPage.kt`、`TranscriptDocument.kt` 和 `TranscriptPlaybackTest.kt`，更新录音详情、转写 JSON、录音存储及文本资源。新增单测覆盖字幕边界、高亮和新结果清除旧姓名。[实现与验收交接](tasks/08_transcript-playback.md#实现与验收交接)
- 2026-12-06 · 09 · 新增 `export/`、`export_paths.xml` 和 `RecordingExportTest.kt`，更新录音详情、历史多选、Manifest 和文本资源。调试构建、24 项单测与 Lint 通过，系统保存、解包和分享入口见[验收记录](tasks/09_batch-export.md#验收记录)。
- 2026-12-06 · 10 隐私配置已验证，长录音待验收 · 更新 `AndroidManifest.xml`、`backup_rules.xml` 和 `data_extraction_rules.xml`，核对 APK 内备份规则和实际存储路径。调试构建、24 项单测与 Lint 通过。新版已覆盖安装到 PJC110（Android 15）。[真机验收步骤](tasks/10_device-acceptance.md#真机长录音验收)
- 2026-12-06 · 07 进度反馈 · 更新 `TranscriptionService.kt`、`TranscriptionControls.kt`、`TranscriptionQueue.kt` 和文本资源，通知与页面同步显示当前录音百分比和进度条。新增百分比边界单测，构建、25 项单测及 Lint 通过。设备转写中，更新包已准备，安装待任务结束。

- [x] 性能优化 01/02：文字优先、可选说话人补充、阶段耗时与后台心跳诊断。构建、单测、Lint 通过；修改 `offline/TranscriptionPipeline.kt`、`TranscriptionDiagnostics.kt`、`TranscriptionService.kt`、设置与检查点。真机后台行为仍待新包验证。

- 2026-12-06 · 性能 03/04 · 更新 `offline/TranscriptionOptions.kt`、`TranscriptionPipeline.kt`、`OfflineModels.kt`、`OfflineModelSettings.kt`、`TranscriptionControls.kt`、`TranscriptionService.kt`、`strings.xml` 和管线单测，新增 `tools/benchmark_transcription.py`。最终调试构建、28 项单测与 Lint 通过（0 errors）；签名包 `.gradle/install-check/hushtape-performance.apk` 已验证。Tiny 32,152,673 字节及 SHA256 已核验；手机当前有活动转写服务，未覆盖安装，模型比较脚本确认拒绝并行运行。

- 2026-12-07 · 06/07/08/10 · 用户明确确认验收完毕，更新四项任务与 AC 状态。此记录为用户验收确认，不虚构新的自动化真机测试；已抓到的 Oplus 后台冻结问题仍单独保留。

- 2026-12-07 · 05 模型管理与重复设置 · 新增 `offline/ModelDownloads.kt`、`ModelCatalog.kt`，更新 `OfflineModels.kt`、`OfflineModelSettings.kt`、`VerifiedModelFiles.kt` 及其单测。模型列表包含 Tiny/Base/Small/Medium/Turbo；增加下载进度、具体错误、取消重试、删除及详情，修复说话人开关重复。最终构建、32 项单测和 Lint 通过；签名包 `.gradle/install-check/hushtape-model-manager.apk` 已在无活动服务时覆盖安装，ADB 返回 Success。新增模型与界面的真机验收由用户进行，05 总项暂不标完成。

- 2026-12-07 · 14 · 更新 `RecordingPlayback.kt`、`RecordingDetails.kt`、`MainActivity.kt`、`strings.xml`，新增 `PlaybackNavigationTest.kt`。实现五档倍速、前后 15 秒跳转和逐录音持久化播放位置，恢复保持暂停。构建、35 项单测与 Lint 通过，签名包 `.gradle/install-check/hushtape-playback-navigation.apk` 已验证。手机未连接，未安装；真机听感与恢复验证待用户进行。

- 2026-12-07 · 13 · 新增 `recording/RecordingSearch.kt`、`RecordingSearchTest.kt`，更新 `RecordingScreen.kt`、`RecordingDetails.kt`。实现标题/字幕本地搜索、分类和全库范围、命中上下文及字幕定位；后台去抖读取，数据版本变化重查并保留查询。构建、39 项单测和 Lint 通过，签名包 `.gradle/install-check/hushtape-recording-search.apk` 已验证。手机未连接，未安装，真机交互待用户核验。

- 2026-12-07 · 13 全库分组调整 · 更新 `RecordingSearch.kt`、`RecordingScreen.kt`、`RecordingSearchTest.kt` 及 SPEC/任务说明。移除分类筛选，固定全库搜索，以分类标题和分隔线分组显示命中；分组支持未分类及分类变化。构建、40 项单测与 Lint 通过，签名包 `.gradle/install-check/hushtape-global-search.apk` 已验证。手机未连接，未安装。

- 2026-12-07 · 15 · 新增 `RecordingBookmarks.kt`、`RecordingBookmarksTest.kt`，更新 `RecordingDetails.kt`、`RecordingStore.kt`。实现录音/回放时间标记、改名删除、独立原子存储及录音删除清理。构建、43 项单测与 Lint 通过，签名更新包 `.gradle/install-check/hushtape-bookmarks.apk` 已准备；手机未连接，未安装，真机交互待核验。

- 2026-12-07 · 15 用户验收 · 用户确认时间标记功能验收通过，更新 `tasks/15_recording-bookmarks.md`。本次仅更新文档，无代码变更。

- 2026-12-07 · 16 · 新增 `offline/TranscriptionTasksPage.kt`、`QueueOverviewTest.kt`；更新 `TranscriptionQueue.kt`、`TranscriptionControls.kt`、`RecordingScreen.kt`、`RecordingDetails.kt`。实现独立任务页、文本页提交/任务定位、等待项 token 校验排序、录音暂停队首保护及批量候选重核提交。构建、46 项单测与 Lint 通过，签名包 `.gradle/install-check/hushtape-transcription-tasks.apk` 已验证。手机未连接，未安装，真机交互待用户验收。

- 2026-12-07 · 全局界面调整 · 更新 Material 3 Expressive 主题、字体、录音历史与详情、搜索、转写任务页、离线模型设置及 Material Symbols 资源。底部加入转写任务，搜索移至录音页右上角，使用白灰表面与棕色重点、Graphics Shapes 录音形变和 Compose 状态过渡。构建、单测及 Lint 通过，Android Studio 模拟器完成六页截图及搜索到详情导航检查。

- 2026-12-07 · 17 · 接入本地原型。更新 `ui/PrototypeUi.kt`、主题、`RecordingScreen.kt`、录音库/详情/搜索/标记、转写任务、模型与导出页面，添加对应导出素材。移除双列入口，实现录音草稿改名、手动暂停转写及保留旧字幕的安全重转写。构建、48 项单测、Lint 通过。Pixel 10 模拟器核对主要页面和交互，并保存截图。

- 2026-12-09 · 18 · 新增 `AsrModel.kt`、`VerifiedModelBundle.kt`，更新模型设置、目录和下载、JNI 推理、转写队列及检查点。新增三款模型并统一八款模型详情。扩展 JVM 和设备用例，修正录音结束释放抢占及波形现有 Lint 阻塞。真机原生探针三款通过，模拟器飞行模式应用管线、录音抢占恢复、字幕定位、说话人标签和 SRT 验证通过。正式构建、54 项 JVM 单测和 Lint 通过，签名包 `.gradle/install-check/hushtape-task18.apk` 已验证。详见 [任务 18](tasks/18_offline-model-catalog-expansion.md#验证记录)。

- 2026-12-09 · 模型详情微调 · 更新 `ModelCatalog.kt` 和任务 18 参数说明。按参考图调整详情头卡布局与圆角，使用信息保留模型大小，移除安装占用和时间轴。调试构建和签名校验通过。

- 2026-12-09 · 转写语言弹框 · 更新 `PrototypeUi.kt`、`RecordingDetails.kt`、`OfflineModelSettings.kt`。语言和倍速直接共用单选弹框，语言项使用新增的官方 Rounded `equalizer` 矢量。调试构建和签名校验通过。

- 2026-12-09 · 模型参数对齐 · 更新 `ModelCatalog.kt`，使用信息与技术信息共用的参数行将图标、名称和值按行高居中。调试构建和签名校验通过。

- 2026-12-09 · 当前模型入口 · 更新 `ModelCatalog.kt`。点击离线模型页顶部的当前模型卡片，复用列表项的详情导航。调试构建和签名校验通过。
