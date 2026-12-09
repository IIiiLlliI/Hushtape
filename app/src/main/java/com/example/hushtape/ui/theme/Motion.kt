package com.example.hushtape.ui.theme

import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

internal object HushtapeMotion {
    const val IconPressedScale = 0.95f
    const val RowPressedScale = 0.985f
    const val SelectionMillis = 150
    const val SameLevelMillis = 200
    const val PageMillis = 270
    const val HeroMillis = 360

    val Press = tween<Float>(durationMillis = 75)
    val Release = spring<Float>(dampingRatio = 0.88f, stiffness = 650f, visibilityThreshold = 0.0005f)
}
