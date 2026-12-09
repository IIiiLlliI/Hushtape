# Hushtape

[简体中文](README.md)

Hushtape is a local Android recorder project for long classes and meetings. It saves the original audio first and is being developed to support offline transcription, speaker diarization, transcript playback, and export. See the [specification](.spec/SPEC.md) and [task list](.spec/TASKS.md) for feature and acceptance status.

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

- For an ARM64 offline build, install Python 3.12+, CMake, Ninja, and Android NDK r28c. Run `python tools/prepare_offline_models.py --ndk <NDK-directory>` before `:app:assembleDebug` or `:app:assembleRelease`. The script verifies the inputs and generates `.gradle/offline-bundle`. Release builds require the models, license notices, and native libraries.
- The bundle includes multilingual Whisper `base-q5_1` and the sherpa-onnx speaker models. Settings can download and activate `small-q5_1`. See the [device measurements and model sources](.spec/tasks/05_offline-models.md).
- To run the offline device test, install FFmpeg and run `python tools/create_offline_test_sample.py`. Pass `--sample .gradle/model-lab/sample.pcm` to the preparation script, then build `:app:assembleDebug` and `:app:assembleDebugAndroidTest` with `-PmodelCheck=true`. Enable airplane mode and turn off Wi-Fi on a physical ARM64 device. Install both APKs and run `adb shell am instrument -w -e class 'com.example.hushtape.offline.OfflineModelsDeviceTest#bundledModelsResolveAndRunWithRadiosOff' com.example.hushtape.modelcheck.test/androidx.test.runner.AndroidJUnitRunner`.
- Follow [task 10](.spec/tasks/10_device-acceptance.md) for the full long-recording check. Record the device model and OS version, record for 60 minutes with the screen locked, and stop from the notification. Spot-check the start, middle, and end of the audio, then verify the offline transcript timeline across segments.

## Contributing

Create short-lived `feat/*` or `fix/*` branches from `main` and handle one or two tasks at a time. Use Conventional Commits, for example `feat(recording): add pause and resume` or `fix(storage): preserve audio on index failure`. Open a PR targeting `main` with the related tasks, changes, and verification results. Check `Debug build and unit tests` in [Actions](https://github.com/IIiiLlliI/Hushtape/actions) before merging. Update `TASKS.md` and its handoff notes after acceptance.
