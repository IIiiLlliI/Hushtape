package com.example.hushtape.recording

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
import com.example.hushtape.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun RecordingNoticeSettingsPage(iconKey: String?, onBack: () -> Unit, onIcons: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val initial = remember { loadRecordingNotice(context) }
    var title by rememberSaveable { mutableStateOf(initial.title) }
    var text by rememberSaveable { mutableStateOf(initial.text) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val state by RecordingRuntime.state.collectAsState()
    val draft = RecordingNoticeAppearance(title, text, iconKey ?: initial.iconKey)
    val previewPhase = if (state.phase == RecordingPhase.PAUSED) RecordingPhase.PAUSED else RecordingPhase.RECORDING
    val scope = rememberCoroutineScope()
    DesignPage(scrollable = true) {
        DesignHeader("定制录音常驻通知", onBack)
        Surface(shape = DesignMetrics.CardShape, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DesignHeaderAction(draft.icon.resource, "选择通知图标", onClick = onIcons)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(draft.title(context), fontWeight = FontWeight.SemiBold)
                    Text(draft.text(context, previewPhase), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Text("点击预览图标，可从 50 个 Round 图标中选择。", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(title, { title = it.take(80) }, label = { Text("通知标题") },
            placeholder = { Text(draft.title(context)) }, supportingText = { Text("留空使用应用名称") },
            singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large)
        OutlinedTextField(text, { text = it.take(200) }, label = { Text("通知文本") },
            placeholder = { Text(draft.text(context, previewPhase)) }, supportingText = { Text("留空随录音、暂停状态自动变化") },
            minLines = 2, maxLines = 4, enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large)
        if (error) DesignMessage("保存失败，请重试", error = true)
        DesignPrimaryAction(onClick = {
            busy = true
            scope.launch {
                try {
                    error = !withContext(Dispatchers.IO) { saveRecordingNotice(context, draft) }
                    if (!error) onSaved()
                } finally { busy = false }
            }
        }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "正在保存…" else "保存通知设置") }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
internal fun RecordingNoticeIconPage(selected: String?, onBack: () -> Unit, onSelect: (String) -> Unit) {
    val context = LocalContext.current
    val current = selected ?: remember { loadRecordingNotice(context).icon.key }
    DesignPage {
        DesignHeader("选择通知图标", onBack)
        Text("Material Symbols · Rounded · 50 个", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyVerticalGrid(GridCells.Fixed(5), Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(recordingNoticeIcons, key = { it.key }) { icon ->
                val interactions = remember { MutableInteractionSource() }
                val bounce = rememberElasticPressScale(interactions)
                val chosen = current == icon.key
                val shape = RoundedCornerShape(18.dp)
                Column(Modifier.fillMaxWidth().height(78.dp).graphicsLayer { scaleX = bounce.value; scaleY = bounce.value }
                    .background(if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface, shape)
                    .border(1.dp, if (chosen) MaterialTheme.colorScheme.primary else Color.Transparent, shape)
                    .immediateCardPress(interactions).clickable(interactionSource = null, indication = null, role = Role.Button,
                        onClickLabel = "选择${icon.label}") { onSelect(icon.key) }.padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(painterResource(icon.resource), null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(6.dp))
                    Text(icon.label, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
