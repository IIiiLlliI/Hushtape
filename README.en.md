# Hushtape

[简体中文](README.md) · [Source code guide (Chinese)](README.md#项目结构)

Hushtape records classes and meetings on Android. It saves the original audio locally and supports offline transcription, optional speaker diarization, transcript search, playback, and export. See the [specification](.spec/SPEC.md) and [task list](.spec/TASKS.md) for feature and acceptance status.

[**Download the Android APK**](https://github.com/IIiiLlliI/Hushtape/releases/latest) · For ARM64 devices running Android 7.0 or later. The APK includes Whisper Base so you can transcribe offline from the first launch.

**Switching from a debug build?** The release APK uses a different signing key. If a debug build with the same package name is installed, export your recordings and transcripts and verify the files before uninstalling it. Uninstalling clears local recordings, bookmarks, and settings. Exported files cannot currently be imported back into the app.

## Screenshots

| Library | Recording | Transcript | Playback |
| :---: | :---: | :---: | :---: |
| ![Library](docs/screenshots/library.png) | ![Recording](docs/screenshots/recording.png) | ![Transcript](docs/screenshots/transcript.png) | ![Playback](docs/screenshots/playback.png) |

<details>
<summary>More screenshots · Search, transcription, models and export</summary>

| Search | Batch selection | Queue | Retranscription |
| :---: | :---: | :---: | :---: |
| ![Search](docs/screenshots/search.png) | ![Batch selection](docs/screenshots/batch.png) | ![Queue](docs/screenshots/queue.png) | ![Retranscription](docs/screenshots/retranscribe.png) |

| Settings | Models | File selection | Export formats |
| :---: | :---: | :---: | :---: |
| ![Settings](docs/screenshots/settings.png) | ![Models](docs/screenshots/models.png) | ![File selection](docs/screenshots/selection.png) | ![Export formats](docs/screenshots/export.png) |

</details>

## Build

1. Install JDK 25, Android SDK Platform 37.0, and Build-Tools 36.0.0. Set `JAVA_HOME` to JDK 25 or select it as the Gradle JDK in Android Studio. Install the SDK packages through SDK Manager or run `sdkmanager --install 'platforms;android-37.0' 'build-tools;36.0.0'`.
2. Open the repository in Android Studio to generate `local.properties`, or set `ANDROID_HOME` to the SDK installation directory. The repository includes Gradle Wrapper 9.6.0. The first build needs internet access to download Gradle and dependencies.
3. Run the following from the repository root.

   ```powershell
   # Windows PowerShell
   .\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --console=plain
   ```

   ```sh
   # macOS / Linux
   ./gradlew :app:assembleDebug :app:testDebugUnitTest --console=plain
   ```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`. Open `app/build/reports/tests/testDebugUnitTest/index.html` for the unit test report.

## Model preparation and offline acceptance

- A plain debug build supports recording and playback. Offline transcription also requires model files and native libraries. For an ARM64 offline build, install Python 3.12+, CMake, Ninja, and Android NDK r28c. Run `python tools/prepare_offline_models.py --ndk <NDK-directory>` before `:app:assembleDebug` or `:app:assembleRelease`. The script verifies the inputs and generates `.gradle/offline-bundle`. Release builds require the models, license notices, and native libraries.
- The offline bundle uses multilingual Whisper Base (`base-q5_1`) by default. In Settings, users can download and switch to Whisper Tiny, Small, Medium, Large-v3 Turbo, Zipformer Small, FireRedASR2 CTC, or SenseVoice Small. Speaker diarization is off by default. See the [model catalog](app/src/main/java/com/example/hushtape/offline/models/AsrModel.kt) and [device measurements](.spec/tasks/05_offline-models.md).
- To run the offline device test, install FFmpeg and run `python tools/create_offline_test_sample.py`. Pass `--sample .gradle/model-lab/sample.pcm` to the preparation script, then build `:app:assembleDebug` and `:app:assembleDebugAndroidTest` with `-PmodelCheck=true`. Enable airplane mode and turn off Wi-Fi on a physical ARM64 device. Install both APKs and run `adb shell am instrument -w -e class 'com.example.hushtape.offline.OfflineModelsDeviceTest#bundledModelsResolveAndRunWithRadiosOff' com.example.hushtape.modelcheck.test/androidx.test.runner.AndroidJUnitRunner`.
- Follow [task 10](.spec/tasks/10_device-acceptance.md) for the full long-recording check. Record the device model and OS version, record for 60 minutes with the screen locked, then tap the notification to return to the app and stop the recording from the home or recording detail screen. Spot-check the start, middle, and end of the audio, then verify the offline transcript timeline across segments.

## Contributing

Create short-lived `feat/*` or `fix/*` branches from `main` and handle one or two tasks at a time. Use Conventional Commits, for example `feat(recording): add pause and resume` or `fix(storage): preserve audio on index failure`. Open a PR targeting `main` with the related tasks, changes, and verification results. Check `Debug build and unit tests` in [Actions](https://github.com/IIiiLlliI/Hushtape/actions) before merging. Update the [task list](.spec/TASKS.md) and its handoff notes after acceptance.
