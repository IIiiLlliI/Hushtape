# 实施任务

每项按可独立验收的功能或交付物组织。任务内的 AC 是验收检查点。先跑构建与真机风险项，长录音、模型下载和推理等待单独计时。

- [x] [01_project-workflow](tasks/01_project-workflow.md) · 项目构建与 GitHub 协作
- [ ] [02_background-recording](tasks/02_background-recording.md) · 后台录音与恢复
- [ ] [03_recording-library](tasks/03_recording-library.md) · 录音页、历史与回放
- [ ] [04_recording-folders](tasks/04_recording-folders.md) · 文件夹管理与拖拽归类
- [ ] [05_offline-models](tasks/05_offline-models.md) · 离线模型真机选型与分发
- [ ] [06_transcription-pipeline](tasks/06_transcription-pipeline.md) · 长音频转写与说话人时间线
- [ ] [07_transcription-queue](tasks/07_transcription-queue.md) · 后台转写队列与录音优先
- [ ] [08_transcript-playback](tasks/08_transcript-playback.md) · 字幕回放、说话人改名与重新转写
- [ ] [09_batch-export](tasks/09_batch-export.md) · 录音与字幕批量导出
- [ ] [10_device-acceptance](tasks/10_device-acceptance.md) · 真机长录音验收与隐私

## 交接备忘

- 2026-12-05 · 01 · 更新 `README.md`、`README.en.md`、`.gitignore`、`.gitattributes` 和 `.github/workflows/android.yml`。本地使用 Temurin 25.0.3、Gradle 9.6.0、Android SDK Platform 37.0（修订 2）和 Build-Tools 36.0.0，调试构建成功并生成 `app/build/outputs/apk/debug/app-debug.apk`，1 项单测通过。GitHub `main` 的[调试构建与单测](https://github.com/IIiiLlliI/Hushtape/actions/runs/47526262703)通过。
