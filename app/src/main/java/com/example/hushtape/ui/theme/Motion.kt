// 可复用动效规格集中定义，公共控件在此共享进入、退出及回弹参数。

package com.example.hushtape.ui.theme

import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/** 跨组件的过渡时长与按压动画参数。时长常量以毫秒计，缩放倍率由控件选择。 */
internal object HushtapeMotion {
    const val IconPressedScale = 0.95f
    const val RowPressedScale = 0.985f
    const val SelectionMillis = 150
    const val SameLevelMillis = 200
    const val PageMillis = 270

    // 按下与松手使用不同的时间曲线，分别供 rememberPressScale 的两个目标状态使用。
    val Press = tween<Float>(durationMillis = 75)
    val Release =
        spring<Float>(dampingRatio = 0.88f, stiffness = 650f, visibilityThreshold = 0.0005f)
}
