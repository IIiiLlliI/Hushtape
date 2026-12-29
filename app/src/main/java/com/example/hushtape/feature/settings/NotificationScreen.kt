// 录音通知文案与图标的设置页面。表单状态和图标选择属于界面，实际持久化由通知外观模块负责。

package com.example.hushtape.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hushtape.recording.notification.RecordingNoticeAppearance
import com.example.hushtape.recording.notification.loadRecordingNotice
import com.example.hushtape.recording.notification.recordingNoticeIcons
import com.example.hushtape.recording.notification.saveRecordingNotice
import com.example.hushtape.recording.session.RecordingPhase
import com.example.hushtape.recording.session.RecordingRuntime
import com.example.hushtape.ui.components.HeaderAction
import com.example.hushtape.ui.components.InlineMessage
import com.example.hushtape.ui.components.LayoutMetrics
import com.example.hushtape.ui.components.PageHeader
import com.example.hushtape.ui.components.PageLayout
import com.example.hushtape.ui.components.PrimaryButton
import com.example.hushtape.ui.motion.immediateCardPress
import com.example.hushtape.ui.motion.rememberElasticPressScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 常驻通知编辑页。预览使用编辑中的内容，保存动作将配置交给通知偏好存储。
 *
 * 标题与正文在编辑页保留为草稿，图标选择页仅回传资源键。
 * 预览和前台服务共用 RecordingNoticeAppearance，显式保存后才更新持久化配置。
 */
@Composable
internal fun NotificationScreen(
    iconKey: String?,
    onBack: () -> Unit,
    onIcons: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val initial = remember { loadRecordingNotice(context) }
    var title by rememberSaveable { mutableStateOf(initial.title) }
    var text by rememberSaveable { mutableStateOf(initial.text) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val state by RecordingRuntime.state.collectAsState()
    val draft = RecordingNoticeAppearance(title, text, iconKey ?: initial.iconKey)
    // 预览阶段与真实设备操作解耦，修改文案不发送录音控制命令。
    val previewPhase =
        if (state.phase == RecordingPhase.PAUSED) RecordingPhase.PAUSED else RecordingPhase.RECORDING
    val scope = rememberCoroutineScope()
    PageLayout(scrollable = true) {
        PageHeader("定制录音常驻通知", onBack)
        // 预览卡片复用通知的标题和正文解析规则，图标按钮打开独立选择页。
        Surface(shape = LayoutMetrics.CardShape, modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HeaderAction(draft.icon.resource, "选择通知图标", onClick = onIcons)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(draft.title(context), fontWeight = FontWeight.SemiBold)
                    Text(
                        draft.text(context, previewPhase),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Text(
            "点击预览图标，可从 50 个 Round 图标中选择。",
            style = MaterialTheme.typography.bodySmall
        )
        // 标题输入保留空值，由通知外观对象回退到应用名称，避免把默认文案写成固定标题。
        OutlinedTextField(
            title,
            { title = it.take(80) },
            label = { Text("通知标题") },
            placeholder = { Text(draft.title(context)) },
            supportingText = { Text("留空使用应用名称") },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large
        )
        // 正文留空时由录音阶段决定显示内容，自定义文本则同时用于录制和暂停状态。
        OutlinedTextField(
            text,
            { text = it.take(200) },
            label = { Text("通知文本") },
            placeholder = { Text(draft.text(context, previewPhase)) },
            supportingText = { Text("留空随录音、暂停状态自动变化") },
            minLines = 2,
            maxLines = 4,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large
        )
        if (error) InlineMessage("保存失败，请重试", error = true)
        PrimaryButton(
            onClick = {
                busy = true
                scope.launch {
                    try {
                        // 后台提交完整外观配置，成功后才通知根页面。失败时保留草稿供重试。
                        error = !withContext(Dispatchers.IO) { saveRecordingNotice(context, draft) }
                        if (!error) onSaved()
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "正在保存…" else "保存通知设置") }
        Spacer(Modifier.height(16.dp))
    }
}

/** 通知图标网格。单元格独立处理按压反馈，选中资源交回设置页。 */
@Composable
internal fun NotificationIconScreen(
    selected: String?,
    onBack: () -> Unit,
    onSelect: (String) -> Unit
) {
    val context = LocalContext.current
    // 优先使用本次编辑中选定的图标键，首次进入时才读取已保存配置。
    val current = selected ?: remember { loadRecordingNotice(context).icon.key }
    PageLayout {
        PageHeader("选择通知图标", onBack)
        Text(
            "Material Symbols · Rounded · 50 个", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        LazyVerticalGrid(
            GridCells.Fixed(5),
            Modifier.weight(1f),
            contentPadding = PaddingValues(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 按图标键保留网格项身份，按压动画由各单元格单独维护。
            items(recordingNoticeIcons, key = { it.key }) { icon ->
                val interactions = remember { MutableInteractionSource() }
                val bounce = rememberElasticPressScale(interactions)
                val chosen = current == icon.key
                val shape = RoundedCornerShape(18.dp)
                Column(
                    Modifier.fillMaxWidth().height(78.dp)
                    .graphicsLayer { scaleX = bounce.value; scaleY = bounce.value }
                    .background(
                        if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                        shape
                    )
                    .border(
                        1.dp,
                        if (chosen) MaterialTheme.colorScheme.primary else Color.Transparent,
                        shape
                    )
                    // 点击只回传资源键，写入偏好的时机由上层编辑页的保存按钮决定。
                    .immediateCardPress(interactions).clickable(
                        interactionSource = null, indication = null, role = Role.Button,
                        onClickLabel = "选择${icon.label}"
                    ) { onSelect(icon.key) }.padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        painterResource(icon.resource),
                        null,
                        Modifier.size(28.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        icon.label,
                        fontSize = 10.sp,
                        lineHeight = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
