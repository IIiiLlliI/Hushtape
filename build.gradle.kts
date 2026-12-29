// 项目级插件声明。具体应用和 Compose 构建设置由 app 模块使用同一个版本目录解析。

// 根项目只解析插件版本，Android 与 Compose 插件由 app 模块应用。
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
