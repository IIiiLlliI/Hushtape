# Hushtape

[简体中文](README.md)

Hushtape is a local Android recorder project for long classes and meetings. It is designed to save the original audio first, then offer offline transcription, speaker diarization, transcript playback, and export. The project is at the build baseline stage. See the [specification](.spec/SPEC.md) and [task list](.spec/TASKS.md) for feature and acceptance status.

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

- The build baseline requires no models. For model evaluation, follow [task 05](.spec/tasks/05_offline-models.md) on a physical ARM64 device. Use the same Mandarin sample to compare the quantized multilingual Whisper.cpp base and small models, and evaluate sherpa-onnx speaker diarization. Keep candidate weights local and record their versions, sources, checksums, and licenses. Task 05 will define how to obtain and bundle the selected models.
- Once the bundled models and transcription are available, install the APK on a physical device. Enable airplane mode and verify Wi-Fi is off before the first launch. Record a Mandarin sample with two alternating speakers, save and play it, then transcribe it and check the timestamps, original language, and speaker labels.
- Follow [task 10](.spec/tasks/10_device-acceptance.md) for the full long-recording check. Record the device model and OS version, record for 60 minutes with the screen locked, and stop from the notification. Spot-check the start, middle, and end of the audio, then verify the offline transcript timeline across segments.

## Contributing

Create short-lived `feat/*` or `fix/*` branches from `main` and handle one or two tasks at a time. Use Conventional Commits, for example `feat(recording): add pause and resume` or `fix(storage): preserve audio on index failure`. Open a PR targeting `main` with the related tasks, changes, and verification results. Check `Debug build and unit tests` in [Actions](https://github.com/IIiiLlliI/Hushtape/actions) before merging. Update `TASKS.md` and its handoff notes after acceptance.
