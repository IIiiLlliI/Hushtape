package com.example.hushtape.offline.models

internal enum class TranscriptionLanguage(val code: String) {
    Auto("auto"), Chinese("zh"), English("en"), Japanese("ja"), Korean("ko"), Cantonese("yue"),
}

/** 任务级转写配置，缓存标识用于隔离不同选项生成的窗口结果。 */
internal data class TranscriptionOptions(
    val language: TranscriptionLanguage,
    val vad: Boolean,
    val speakers: Boolean = false
) {
    val cacheKey: String get() = if (language == TranscriptionLanguage.Auto && !vad && speakers) "" else "-${language.code}-vad${if (vad) 1 else 0}-speakers${if (speakers) 1 else 0}-v2"

    companion object {
        val Legacy = TranscriptionOptions(TranscriptionLanguage.Auto, false, true)
    }
}
