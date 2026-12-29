// 统一确认面板的图标、说明和主次操作。提交期间的按钮禁用由调用方状态驱动。

package com.example.hushtape.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.R

/** 确认弹窗主体，包含图标、标题、说明和两项操作。窗口关闭由外层 AppBottomSheet 管理。 */
@Composable
internal fun ConfirmationContent(
    title: String,
    description: String,
    action: String,
    @DrawableRes art: Int,
    busy: Boolean = false,
    dismiss: String = stringResource(R.string.recording_cancel),
    error: String? = null,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    confirmEnabled: Boolean = true,
    busyLabel: String = "正在处理…",
    input: (@Composable () -> Unit)? = null
) {
    Column(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { AppIcon(art, 24.dp) }
        }
        Text(title, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
        Text(
            description,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        error?.let { InlineMessage(it, error = true) }
        // 输入插槽位于提示区与操作区之间。忙碌时同时禁用两个按钮，输入校验只影响确认按钮。
        Spacer(Modifier.height(48.dp))
        input?.invoke()
        Button(
            onClick = onConfirm,
            enabled = !busy && confirmEnabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) {
            Text(if (busy) busyLabel else action, fontWeight = FontWeight.SemiBold)
        }
        OutlinedButton(
            onClick = onDismiss,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
        ) {
            Text(dismiss, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun ConfirmationSheet(
    title: String,
    description: String,
    action: String,
    @DrawableRes art: Int,
    dismiss: String = stringResource(R.string.recording_cancel),
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AppBottomSheet(onDismiss, showHandle = false) {
        ConfirmationContent(
            title, description, action, art, dismiss = dismiss,
            onDismiss = onDismiss, onConfirm = onConfirm
        )
    }
}
