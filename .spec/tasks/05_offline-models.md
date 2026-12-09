# 05_offline-models

离线模型真机选型与分发

## 范围

- 在 ARM64 真机加载一个候选模型并运行固定样本。
- 在相同中文课堂样本对比量化 base 和 small。
- 真机运行离线说话人模型。
- 将选定模型及许可与安装包关联。
- 下载到临时文件、校验并启用。

## AC

- [x] 用户在真机确认断网转写完成，截图显示带时间戳的文本。
- [x] 记录错漏字、用时、峰值内存、发热和模型大小，给出默认模型选择依据。
- [x] 两人交替的中文样本返回有起止时间的两个说话人标签。
- [x] 全新安装后保持飞行模式，完成中文转写和说话人区分。
- [x] 中断或校验失败后原模型仍可用，验证通过后可选择新模型。

## 选型记录

PJC110 真机运行 Android 15（API 35），使用 ARM64 CPU 和 4 个推理线程。每种模型在独立进程中运行一次，耗时包含模型加载，峰值内存取 `/proc/self/status` 的 `VmHWM`。温度取 Android 电池传感器的运行前后读数。

固定输入为 31.4 秒普通话教育内容朗读。取 Google FLEURS `cmn_hans_cn` 开发集中的 `10149760684641961155.wav` 和 `10291819997967779677.wav`，按女声、男声、女声、男声拼接，每段后留 350 毫秒静音。样本为 16 kHz 单声道 PCM，SHA-256 为 `2e065c4dfada452b2827299a06a3733e8a8b87073beb37f73655c41085849c07`。这是受控样本，真实课堂的噪声、远距离收音和串话仍需用长录音验证。[FLEURS 数据集与 CC BY 4.0 许可](https://huggingface.co/datasets/google/fleurs)

| 模型 | 错漏增字 | 用时 | 峰值常驻内存 | 电池温度 | 权重大小 |
| --- | --- | --- | --- | --- | --- |
| Whisper `base-q5_1` | 36/122 字，29.5% | 9.17 秒 | 201.6 MiB | 33.2 → 33.2 °C | 56.94 MiB |
| Whisper `small-q5_1` | 32/122 字，26.2% | 30.60 秒 | 507.2 MiB | 33.2 → 33.3 °C | 181.28 MiB |

错漏增字为逐字符编辑距离，忽略标点、空白及大小写，并将样本中的 `6` 与「六」统一。`small` 少了 4 处编辑，但耗时约为 `base` 的 3.3 倍。以 `base` 作为默认随包模型以控制长录音耗时、内存和安装包大小，`small` 留作可选下载。两种结果在该样本上均需人工校对。[Whisper.cpp 量化权重](https://huggingface.co/ggerganov/whisper.cpp)

说话人区分耗时 10.16 秒，峰值常驻内存 181.2 MiB。自动聚类输出两类，时间轴为 A 0.689–6.713 秒、B 9.025–13.767 秒、A 16.366–22.407 秒、B 24.719–29.512 秒。[Sherpa-ONNX 说话人区分](https://k2-fsa.github.io/sherpa/onnx/speaker-diarization/index.html)

## 随包来源

- Whisper.cpp v1.8.4 与 OpenAI Whisper 权重采用 MIT。默认使用多语言 `base-q5_1`。[Whisper.cpp v1.8.4](https://github.com/ggml-org/whisper.cpp/tree/v1.8.4) · [OpenAI Whisper 许可](https://github.com/openai/whisper/blob/main/LICENSE)
- Sherpa-ONNX v1.13.2 采用 Apache-2.0。其 Android 构建包含 ONNX Runtime 1.24.3，随 APK 附带 MIT 许可和第三方声明。[Sherpa-ONNX v1.13.2](https://github.com/k2-fsa/sherpa-onnx/releases/tag/v1.13.2) · [ONNX Runtime 1.24.3](https://github.com/microsoft/onnxruntime/tree/v1.24.3)
- 说话人切分使用 Sherpa-ONNX 导出的 pyannote segmentation-3.0（MIT），声纹向量使用 Sherpa-ONNX 发布的 WeSpeaker VoxCeleb ResNet34-LM，按 WeSpeaker 声明遵循 CC BY 4.0。[pyannote 模型许可](https://huggingface.co/pyannote/segmentation-3.0) · [WeSpeaker 模型许可](https://github.com/wenet-e2e/wespeaker/blob/master/docs/pretrained.md#model-license)

## 真机交接

模型已打包到 ARM64 APK，JVM 单测验证了中途取消和哈希不符时保留默认模型。PJC110 上的命令行选型通过。第一次在飞行模式安装并运行独立测试 APK 时，默认权重已成功释放到应用目录，推理测试随后未返回。已结束该次测试并恢复飞行模式和 Wi-Fi 原状。

手机端由用户接手。开启飞行模式并关闭 Wi-Fi，在仓库根目录运行以下命令。`modelcheck` 是独立的测试包名。

```powershell
adb install -r .gradle/model-lab/modelcheck.apk
adb install -r .gradle/model-lab/modelcheck-test.apk
adb shell timeout 60 am instrument -w -e class 'com.example.hushtape.offline.OfflineModelsDeviceTest#bundledModelsResolveAndRunWithRadiosOff' com.example.hushtape.modelcheck.test/androidx.test.runner.AndroidJUnitRunner
```

通过时输出 `OK (1 test)`。还需在设置下载并选中 `Small`，重开应用检查选择是否保留。网络或校验失败后，应仍能选择 `Base`。

## 2026-12-07 模型管理扩展

- [x] 下载显示百分比与已下载/总 MB，取消与失败后重试；在应用进程内离开设置不会取消下载。
- [x] 显示超时、DNS、TLS、HTTP、空间及校验失败原因；临时文件不替换已验证模型。
- [x] 删除下载模型提供确认，选中模型删除前回退 Base；有未结束转写任务时禁止删除，内置 Base 不可删除。
- [x] 提供 Tiny/Base/Small/Medium/Large-v3 Turbo，详情说明体积、多语言、量化、来源许可、内存和适用取舍。新增两模型大小及 SHA256 来自 Hugging Face 仓库 API，选用前仍强制校验。
- [x] 用户确认 05 真机验收完成。逐模型性能与稳定性数据单独记录。

下载百分比按文件字节计算，100% 后仍需校验及落盘。重试从头下载，进程被杀后不自动续传。删除不影响录音与已发布字幕。
