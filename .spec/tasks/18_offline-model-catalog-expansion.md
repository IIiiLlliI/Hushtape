# 18_offline-model-catalog-expansion

## 交付目标

在「设置 → 离线模型」新增 Zipformer Small、FireRedASR2 CTC、SenseVoice Small。三款均可下载、选用和离线执行转写。同步更新现有五款 Whisper 的参数显示。默认继续使用随包内置的 Whisper Base。本任务直接实施，验收以功能跑通为准。

## 权重与引擎

| 应用内名称 | 固定权重版本与所需文件 | 语言与许可 |
| --- | --- | --- |
| Zipformer Small | `sherpa-onnx-streaming-zipformer-small-bilingual-zh-en-2023-02-16`，使用根目录的 `encoder-epoch-99-avg-1.int8.onnx`、`decoder-epoch-99-avg-1.onnx`、`joiner-epoch-99-avg-1.int8.onnx` 和 `tokens.txt`。sherpa-onnx 流式识别器在后台处理已保存音频。 | 中文、英语。原权重 Apache-2.0。[转换包与解码参数](https://k2-fsa.github.io/sherpa/onnx/pretrained_models/online-transducer/zipformer-transducer-models.html#sherpa-onnx-streaming-zipformer-small-bilingual-zh-en-2023-02-16-bilingual-chinese-english) · [原权重](https://huggingface.co/csukuangfj/k2fsa-zipformer-bilingual-zh-en-t) |
| FireRedASR2 CTC | `sherpa-onnx-fire-red-asr2-ctc-zh_en-int8-2026-02-25`，使用 `model.int8.onnx` 与 `tokens.txt`。按此版本的 CTC 示例配置音频特征和识别器。 | 中文、英语。可在详情列出普通话、粤语、四川话等上游列明的方言。原权重 Apache-2.0。[转换包与 CTC 示例](https://k2-fsa.github.io/sherpa/onnx/FireRedAsr/v2-ctc.html) · [原权重](https://huggingface.co/FireRedTeam/FireRedASR2-AED) |
| SenseVoice Small | `sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09`，使用 `model.int8.onnx` 与 `tokens.txt`。使用 sherpa-onnx 的 SenseVoice 离线识别器。 | 普通话、英语、粤语、日语、韩语。保留原模型名、来源、作者和 FunASR 模型许可链接。[转换权重](https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09/tree/main) · [原模型](https://huggingface.co/FunAudioLLM/SenseVoiceSmall) · [模型许可](https://github.com/modelscope/FunASR/blob/main/MODEL_LICENSE) |

复用项目已有的 sherpa-onnx/ONNX Runtime Android 运行库，按具体模型分派识别接口。目录配置为每款模型记录稳定 ID、权重版本、引擎、来源及所需文件的 URL、字节数和 SHA-256。如果使用源压缩包，记录并校验包与所需文件，只安装推理文件。下载到临时位置，整套校验成功再公布为可用。保留现有下载进度、取消、重试、切换和删除流程。Base 随包可用，当前下载模型被删除后回退 Base。

## 参数展示

| 位置 | 内容 |
| --- | --- |
| 模型列表 | 名称、主要语言或用途、下载大小、状态。内置 Base 明确标为「内置」，选中后另显示「当前使用」。 |
| 详情 · 使用信息 | 显示用途、支持的语言和已知方言，以及按实际文件字节数计算的模型大小。使用十进制 MB/GB。 |
| 详情 · 技术信息 | 参数量、格式与量化、运行引擎、权重版本、模型来源和权重许可。Zipformer 标为「ONNX · 部分 INT8」，FireRedASR2 CTC 与 SenseVoice Small 标为「ONNX · INT8」。资料没有可靠参数量时省略该行。无同机数据时，处理耗时与峰值内存显示「暂无实测」或省略。 |

现有 Whisper 条目改用同一套参数结构。五款均为含中文和英语的多语言权重，使用 whisper.cpp CPU 与 MIT 权重许可。下列体积用于核对，UI 仍从文件配置计算。 [模型参数与许可](https://github.com/openai/whisper#available-models-and-languages) · [GGML 权重目录](https://huggingface.co/ggerganov/whisper.cpp/tree/main)

| 模型 | 参数量 | 格式与量化 | 大小 | 用途说明 |
| --- | ---: | --- | ---: | --- |
| Whisper Tiny | 3900 万 | GGML Q5_1 | 32.2 MB | Whisper 系列中体积最小 |
| Whisper Base | 7400 万 | GGML Q5_1 | 59.7 MB | 内置模型，适合日常录音 |
| Whisper Small | 2.44 亿 | GGML Q5_1 | 190.1 MB | 适合愿意为转写质量使用更多存储的用户 |
| Whisper Medium | 7.69 亿 | GGML Q5_0 | 539.2 MB | 较大权重，适合存储和内存充足的设备 |
| Whisper Large-v3 Turbo | 8.09 亿 | GGML Q5_0 | 574.0 MB | 为加快 Large-v3 转写而优化的版本 |

## 转写兼容

- 继续走现有录音、自动转写和批量队列入口。运行中的任务沿用首次执行时的模型和设置；从录音抢占或进程重建中恢复时复用同一权重版本的检查点。跨引擎隔离缓存，兼容已有 Whisper 选择、下载文件和任务。
- 语言设置按具体识别器能力提供选项。只能自动识别的版本说明「由模型识别语言」，并保留用户原有的 Whisper 语言偏好，切回时恢复。
- 复用原音时间线、VAD、可选说话人区分、字幕回放与导出。优先把引擎返回的时间映射为现有字幕段；缺少可用时间戳时，用实际处理的语音段范围作为近似时间并在详情注明。字幕在整条录音内按原音位置排序，且区间有效。重新转写仍按现有文字发布规则保护原音和已有结果。

## AC

- [x] 全新安装显示五款 Whisper 和三款新增模型。Base 标为内置并默认选中，旧版本升级后已下载的 Whisper 和选中项仍可用。
- [x] 三款新增模型分别下载、校验、设为当前模型。在飞行模式下各用一段语音完成转写，应用实际调用所选引擎，结果能从录音详情打开。
- [x] 在一个多段样本中，开启 VAD 后仍可点击前后两处字幕跳到原音相应位置，播放时高亮可跟随，SRT 使用同一时间轴。开启说话人区分后仍可显示对应标签。
- [x] 模拟缺少一个配套文件或校验失败，模型未显示为可用，重试可安装完整套件。删除当前下载模型后回退 Base。
- [x] 转写期间开始录音可暂停推理。结束后原任务按原模型继续，新任务按队列规则处理；任务暂停期间切换所选模型，恢复结果仍使用原模型。
- [x] 五款 Whisper 的参数量、量化、体积和许可与上表及具体文件一致。新增条目显示各自语言、来源、许可和引擎，Zipformer 的详情按部分 INT8 展示。

## Out of Scope

模型准确率或速度横评、性能评级、替换内置 Base、录音中实时字幕、额外增加其他权重、重做模型页整体布局。


## 实施记录（2026-12-09）

- 目录由 `AsrModel` 统一描述。三个新条目分别为 Zipformer Small（60.1 MB）、FireRedASR2 CTC（775.9 MB）和 SenseVoice Small（237.4 MB）。Base 权重继续随包，原 Whisper 文件名和选择标识沿用。
- Zipformer 下载的是原权重仓库中四个固定提交的直链文件。四个文件的字节数和 SHA-256 已与官方 458,187,351 字节发布包的根目录逐项比对，完全一致。运行时无需下载额外权重或解包。FireRedASR2 CTC 和 SenseVoice Small 同样使用固定提交直链，权重与词表分别校验。
- 多文件模型在临时目录完成全套校验后一次公布，只有配套文件齐全且已提交的套件可选用。旧 Whisper 存储布局兼容。当前下载模型删除后回退 Base。
- 语言设置随模型能力切换。Zipformer 与 FireRedASR2 CTC 由模型识别语言，Whisper 与 SenseVoice Small 的语言偏好分别保存。新队列检查点原子记录模型 ID、权重版本和转写选项，旧检查点可读取。录音结束后只释放因录音暂停的任务，已手动暂停的任务保持原状态。
- 三款模型共用现有 VAD、字幕映射、说话人区分及导出管线。Sherpa 识别时间按输入区间映射回原音。缺少可用时间戳时，按实际处理区间估算。离线模型执行中的单次 sherpa-onnx 调用会在返回后完成取消；Zipformer 可在流式解码步之间检查取消。

## 验证记录

| 检查 | 结果 |
| --- | --- |
| 下载来源与校验 | 在电脑端下载并验证了三套固定权重。单测模拟校验失败、缺配套文件、取消和重试。应用集成测试用这些文件离线回放同一安装流程，避免在手机上重复下载约 1 GB |
| 真机原生推理 | PJC110 ARM64 使用独立探针，三款均对 10 秒测试语音返回中文和有效时间。未改动手机上的 Hushtape 数据或网络设置 |
| 飞行模式应用流程 | 模拟器强制 ARM64 中运行隔离的 `modelcheck` 包。飞行模式且 Wi‑Fi 关闭时，三款均完成安装、选择、按已锁定模型执行、VAD、两段原音时间定位、说话人标签和 SRT 生成。删除当前模型后均回退 Base。测试完毕恢复模拟器网络 |
| 抢占与恢复 | 模拟器应用测试走真实前台队列和录音保留接口，在运行期间保留麦克风，切回 Base，再释放保留。原任务以原 token 完成。单测补充验证手动暂停不被释放，以及新录音可追加队尾 |
| 页面验收范围 | 确认模型目录和参数接入现有组件。在模拟器文本页实际点按两条字幕，播放器分别跳到 00:00 和 00:12，播放中已确认高亮跟随。未在用户手机上覆盖安装，真机视觉验收由用户进行 |

最终正式包构建、54 项 JVM 单测和 Lint（0 错误）通过。签名并验证 `.gradle/install-check/hushtape-task18.apk`，包名为 `com.example.hushtape`。三套新增权重未加入源码或 APK，内置 Whisper Base 继续随包分发。
