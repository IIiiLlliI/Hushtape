// 离线语音识别目录。每项同时定义用户可见参数、推理引擎与精确下载文件；三种 ONNX 模型的文件 URL 固定到具体提交。
// ID 继续兼容旧偏好和检查点，版本、格式以及量化标签描述当前分发制品。

package com.example.hushtape.offline.models

/** 识别后端类型，OfflineInference 据此选择原生入口与对应模型参数。 */
internal enum class AsrEngine(val nativeId: String, val label: String) {
    Whisper("whisper", "whisper.cpp · CPU"),
    Zipformer("zipformer", "sherpa-onnx 流式识别器 · CPU"),
    FireRedCtc("fire_red_ctc", "sherpa-onnx 离线 CTC · CPU"),
    SenseVoice("sense_voice", "sherpa-onnx 离线识别器 · CPU"),
}

/** 绑定单个模型文件的来源与校验信息，多文件模型按套件安装。 */
internal data class ModelFileSource(val artifact: ModelArtifact, val url: String)

private fun hf(
    repo: String,
    revision: String,
    path: String,
    size: Long,
    sha: String,
    name: String = path.substringAfterLast('/')
) =
    ModelFileSource(
        ModelArtifact(name, size, sha),
        "https://huggingface.co/$repo/resolve/$revision/$path?download=true"
    )

private fun ggml(name: String, file: String, size: Long, sha: String) =
    hf("ggerganov/whisper.cpp", "main", "ggml-$file.bin", size, sha, name)

private const val ZIP_REPO = "csukuangfj/k2fsa-zipformer-bilingual-zh-en-t"
private const val ZIP_REVISION = "e2382758de9a0219b4efe682b95af30b399db3b8"
private const val FIRE_REPO = "csukuangfj2/sherpa-onnx-fire-red-asr2-ctc-zh_en-int8-2026-02-25"
private const val FIRE_REVISION = "423be1acfdc5d8aaa5a485fb6263fe4ea8570b06"
private const val SENSE_REPO = "csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09"
private const val SENSE_REVISION = "355f4d4884d8afd08aef04b9007a8556d7b463b2"

/** 模型目录项。ModelScreen 读取展示信息，OfflineModels 使用文件清单解析已安装版本。 */
internal enum class AsrModel(
    val displayName: String,
    val purpose: String,
    val engine: AsrEngine,
    // 版本与模型标识共同固定检查点使用的权重，展示名称不参与任务恢复。
    val version: String,
    val format: String,
    val files: List<ModelFileSource>,
    val parameters: String? = null,
) {
    // Whisper 系列使用单文件权重。目录中的文件长度与摘要同时用于下载校验和本地可用性检查。
    Tiny(
        "Whisper Tiny", "Whisper 系列中体积最小", AsrEngine.Whisper, "tiny-q5_1", "GGML · Q5_1",
        listOf(
            ggml(
                "tiny.bin",
                "tiny-q5_1",
                32_152_673,
                "818710568da3ca15689e31a743197b520007872ff9576237bda97bd1b469c3d7"
            )
        ), "3900 万"
    ),
    Base(
        "Whisper Base", "内置模型，适合日常录音", AsrEngine.Whisper, "base-q5_1", "GGML · Q5_1",
        listOf(
            ggml(
                "base.bin",
                "base-q5_1",
                59_707_625,
                "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898"
            )
        ), "7400 万"
    ),
    Small(
        "Whisper Small",
        "适合愿意为转写质量使用更多存储的用户",
        AsrEngine.Whisper,
        "small-q5_1",
        "GGML · Q5_1",
        listOf(
            ggml(
                "small.bin",
                "small-q5_1",
                190_085_487,
                "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb"
            )
        ),
        "2.44 亿"
    ),
    Medium(
        "Whisper Medium",
        "适合存储和内存充足的设备",
        AsrEngine.Whisper,
        "medium-q5_0",
        "GGML · Q5_0",
        listOf(
            ggml(
                "medium.bin",
                "medium-q5_0",
                539_212_467,
                "19fea4b380c3a618ec4723c3eef2eb785ffba0d0538cf43f8f235e7b3b34220f"
            )
        ),
        "7.69 亿"
    ),
    Turbo(
        "Whisper Large-v3 Turbo",
        "为加快 Large-v3 转写而优化",
        AsrEngine.Whisper,
        "large-v3-turbo-q5_0",
        "GGML · Q5_0",
        listOf(
            ggml(
                "turbo.bin",
                "large-v3-turbo-q5_0",
                574_041_195,
                "394221709cd5ad1f40c46e6031ca61bce88931e6e088c188294c6d5a55ffa7e2"
            )
        ),
        "8.09 亿"
    ),
    // Zipformer 的编码器、解码器、联合网络和词表按原生推理入口约定排列，必须作为同一版本发布。
    ZipformerSmall(
        "Zipformer Small",
        "中英双语转写",
        AsrEngine.Zipformer,
        "sherpa-onnx-streaming-zipformer-small-bilingual-zh-en-2023-02-16",
        "ONNX · 部分 INT8",
        listOf(
            hf(
                ZIP_REPO,
                ZIP_REVISION,
                "exp/32/encoder-epoch-99-avg-1.int8.onnx",
                42_980_793,
                "db6f51551762e40e549166fe041ea3e45464370b595e9ad23f06478ec3794fbb"
            ),
            hf(
                ZIP_REPO,
                ZIP_REVISION,
                "exp/32/decoder-epoch-99-avg-1.onnx",
                13_877_276,
                "89be509a83175261695bdef5fd1c7b9ab1129a663d1284e7ba9f8507b21e0906"
            ),
            hf(
                ZIP_REPO,
                ZIP_REVISION,
                "exp/32/joiner-epoch-99-avg-1.int8.onnx",
                3_228_485,
                "bdda356d6f9b8c2d7cee9ee0e26075fa537490f7fd06520be408d287073667b9"
            ),
            hf(
                ZIP_REPO,
                ZIP_REVISION,
                "data/lang_char_bpe/tokens.txt",
                56_317,
                "a8e0e4ec53810e433789b54a5c0134a7eaa2ffca595a6334d54c00da858841d3"
            ),
        )
    ),
    // FireRed 的 CTC 网络和词表来自同一版本，模型目录只在两者校验通过后可用。
    FireRedAsr2(
        "FireRedASR2 CTC", "中英双语和多种中文方言", AsrEngine.FireRedCtc,
        "sherpa-onnx-fire-red-asr2-ctc-zh_en-int8-2026-02-25", "ONNX · INT8", listOf(
            hf(
                FIRE_REPO,
                FIRE_REVISION,
                "model.int8.onnx",
                775_861_420,
                "ca3dbabd82170110cc0b343c2890866d449984bc9cd92b9a18371ff80a81bb99"
            ),
            hf(
                FIRE_REPO,
                FIRE_REVISION,
                "tokens.txt",
                79_172,
                "1bc613de2112d257e61a349c3e72d1b1a9cf19c33d3ca954197ad2171e5ea07b"
            ),
        )
    ),
    // SenseVoice 与 FireRed 的文件名相同，安装目录和文件摘要按各自的模型版本隔离。
    SenseVoiceSmall(
        "SenseVoice Small", "多语种及粤语转写", AsrEngine.SenseVoice,
        "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09", "ONNX · INT8", listOf(
            hf(
                SENSE_REPO,
                SENSE_REVISION,
                "model.int8.onnx",
                237_115_547,
                "12ca1a2ae7ecf3e0019ef2822307ee0b5cadc9196569e379b4c4026f8205276d"
            ),
            hf(
                SENSE_REPO,
                SENSE_REVISION,
                "tokens.txt",
                315_894,
                "f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc"
            ),
        )
    );

    // 前五项名称兼作旧版偏好与检查点的持久化标识。
    val id: String get() = name

    // 总大小按整套文件统计，供目录展示与下载进度计算。
    val size: Long get() = files.sumOf { it.artifact.size }
    val bundled: Boolean get() = this == Base
    val cacheName: String get() = if (engine == AsrEngine.Whisper) files.single().artifact.name else "${id}-$version"
    val languages: String
        get() = when (engine) {
            AsrEngine.Whisper -> "多语言，含中文和英语"
            AsrEngine.Zipformer -> "中文、英语"
            AsrEngine.FireRedCtc -> "中文、英语，支持普通话、粤语、四川话、上海话、吴语、闽南话等方言"
            AsrEngine.SenseVoice -> "普通话、英语、粤语、日语、韩语"
        }
    val languageOptions: List<TranscriptionLanguage>
        get() = when (engine) {
            AsrEngine.Whisper -> TranscriptionLanguage.entries.filterNot { it == TranscriptionLanguage.Cantonese }
            AsrEngine.SenseVoice -> TranscriptionLanguage.entries
            else -> listOf(TranscriptionLanguage.Auto)
        }
    val source: Pair<String, String>
        get() = when (engine) {
            AsrEngine.Whisper -> "OpenAI · ggerganov/whisper.cpp" to "https://huggingface.co/ggerganov/whisper.cpp"
            AsrEngine.Zipformer -> "k2-fsa · Icefall / Zipformer" to "https://huggingface.co/$ZIP_REPO"
            AsrEngine.FireRedCtc -> "FireRedTeam · FireRedASR2 CTC" to "https://huggingface.co/$FIRE_REPO"
            AsrEngine.SenseVoice -> "FunAudioLLM · SenseVoiceSmall" to "https://huggingface.co/FunAudioLLM/SenseVoiceSmall"
        }
    val license: Pair<String, String>
        get() = when (engine) {
            AsrEngine.Whisper -> "MIT" to "https://github.com/openai/whisper/blob/main/LICENSE"
            AsrEngine.Zipformer -> "Apache-2.0" to "https://huggingface.co/$ZIP_REPO"
            AsrEngine.FireRedCtc -> "Apache-2.0" to "https://huggingface.co/FireRedTeam/FireRedASR2-AED"
            AsrEngine.SenseVoice -> "FunASR Model License" to "https://github.com/modelscope/FunASR/blob/main/MODEL_LICENSE"
        }

    companion object {
        fun fromId(id: String?): AsrModel? = entries.firstOrNull { it.id == id }
    }
}
