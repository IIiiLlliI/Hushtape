package com.example.hushtape.feature

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.hushtape.R
import com.example.hushtape.recording.session.RecordingRuntime
import com.example.hushtape.recording.storage.RecordingStore
import com.example.hushtape.recording.storage.SavedRecording
import com.example.hushtape.ui.components.AppBottomSheet
import com.example.hushtape.ui.components.ConfirmationContent
import com.example.hushtape.ui.components.MenuRow
import com.example.hushtape.ui.components.SheetTitle
import com.example.hushtape.ui.theme.HushtapeMotion
import kotlinx.coroutines.*

/** 为重命名内容提供弹窗容器，输入与校验由 RenameRecordingContent 处理。 */
@Composable
internal fun RenameRecordingSheet(
    title: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    AppBottomSheet(onDismiss, busy = busy, showHandle = false) {
        // 独立改名窗口与操作菜单内的改名面板复用同一输入组件，只有前者需要创建 AppBottomSheet。
        RenameRecordingContent(
            title,
            busy,
            onDismiss,
            onSave = onSave
        )
    }
}

@Composable
private fun RenameRecordingContent(
    title: String, busy: Boolean, onDismiss: () -> Unit, error: String? = null,
    onSave: (String) -> Unit
) {
    // 保留编辑中的原始输入，规范化后的名称只用于校验和提交，避免输入过程中移动光标。
    var input by rememberSaveable(title) { mutableStateOf(title) }
    val name = input.trim().removeSuffix(".m4a").trim()
    ConfirmationContent(
        "重命名当前文件",
        "保存后沿用此名称，文件后缀为 .m4a。",
        "保存名称",
        R.drawable.ms_edit,
        busy = busy,
        error = error,
        onDismiss = onDismiss,
        onConfirm = { onSave(name) },
        confirmEnabled = name.isNotBlank(),
        busyLabel = "正在保存名称…",
        // 输入框插入确认组件的操作区上方。提交期间禁用编辑，错误状态由存储结果驱动。
        input = {
            OutlinedTextField(
                input,
                { input = it.take(RecordingStore.MAX_TITLE_LENGTH) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !busy,
                isError = error != null,
                label = { Text("新名称") },
                shape = MaterialTheme.shapes.large
            )
        })
}

private enum class ActionPage { Menu, Rename, Delete }

/** 录音操作菜单。主菜单与重命名、确认等子页共享底部窗口和保存状态。 */
@Composable
internal fun RecordingActionsSheet(
    saved: SavedRecording, onDismiss: () -> Unit, onExport: (SavedRecording) -> Unit,
    onDeleted: () -> Unit = {}, onRenamed: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var page by rememberSaveable(saved.id) { mutableStateOf(ActionPage.Menu) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun returnToActions() {
        if (!saving) {
            error = null
            page = ActionPage.Menu
        }
    }

    fun submit(failure: String, onSuccess: () -> Unit, operation: suspend () -> Boolean) {
        saving = true
        error = null
        scope.launch {
            val success = operation()
            saving = false
            if (success) {
                onDismiss()
                onSuccess()
            } else error = failure
        }
    }

    AppBottomSheet(onDismiss = onDismiss, busy = saving, showHandle = false) {
        // 子页优先处理返回事件，保存期间阻止退出导致重复提交。
        BackHandler(enabled = saving || page != ActionPage.Menu) { returnToActions() }
        // 窗口保持挂载，AnimatedContent 仅替换内部面板，避免切换菜单时重复播放弹窗进场动画。
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                slideInVertically(tween(HushtapeMotion.PageMillis)) { height -> height } togetherWith
                        ExitTransition.None
            },
            label = "recording sheet panel",
        ) { current ->
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (current) {
                    ActionPage.Menu -> {
                        SheetTitle("录音操作")
                        MenuRow(stringResource(R.string.recording_rename), R.drawable.ms_edit) { page = ActionPage.Rename }
                        MenuRow(stringResource(R.string.export_title), R.drawable.ms_ios_share) {
                            onDismiss()
                            onExport(saved)
                        }
                        MenuRow("删除录音", R.drawable.ms_delete) { page = ActionPage.Delete }
                    }
                    ActionPage.Rename -> RenameRecordingContent(saved.title, saving, ::returnToActions, error) { title ->
                        submit("无法保存名称，请检查存储后重试", onRenamed) {
                            RecordingRuntime.rename(context, saved.id, title)
                        }
                    }
                    ActionPage.Delete -> ConfirmationContent(
                        "删除这条录音？", "将删除本机的录音、字幕和时间标记。",
                        "删除录音", R.drawable.ms_delete, busy = saving,
                        onDismiss = ::returnToActions, error = error,
                        onConfirm = {
                            submit("无法删除录音，请检查存储后重试", onDeleted) {
                                RecordingRuntime.delete(context, saved.id)
                            }
                        }
                    )
                }
            }
        }
    }
}
