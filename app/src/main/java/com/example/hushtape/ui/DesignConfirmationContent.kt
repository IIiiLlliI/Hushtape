package com.example.hushtape.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun DesignConfirmationContent(title: String, description: String, action: String,
    @DrawableRes art: Int, busy: Boolean = false, dismiss: String = "取消", error: String? = null,
    onDismiss: () -> Unit, onConfirm: () -> Unit,
    confirmEnabled: Boolean = true, busyLabel: String = "正在处理…", input: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { DesignArt(art, 24.dp) }
        }
        Text(title, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
        Text(description, fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        error?.let { DesignMessage(it, error = true) }
        Spacer(Modifier.height(48.dp))
        input?.invoke()
        Button(onClick = onConfirm, enabled = !busy && confirmEnabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(if (busy) busyLabel else action, fontWeight = FontWeight.SemiBold)
        }
        OutlinedButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
            Text(dismiss, fontWeight = FontWeight.SemiBold)
        }
    }
}
