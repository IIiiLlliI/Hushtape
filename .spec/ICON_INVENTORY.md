# PNG 图标替换清单

盘点日期：2026-12-08。范围为 `app/src/main/res` 的运行资源及 Kotlin/XML 直接引用，不含 `.design` 中的原型交付素材。

共 87 张 PNG：76 张图标或小型状态图，11 张大幅插画／复合画面。4 张图标当前没有直接引用；标题栏的返回、更多、搜索、全选已在公共组件中映射到本地矢量，原 PNG 尚未删除。

## 选型规则

- 功能图标统一使用 Material Symbols 矢量；建议同一风格、同一粗细。下表英文为搜索候选词，尚未逐项核对 Material 当前目录；最终以选中的图标名称或 SVG 为准。
- 一个语义对应一个图标资源，播放、暂停、编辑、删除等跨页面共用。激活状态用代码变色，不维护两套 PNG。
- 白色圆底、浅灰胶囊、选中底板由 Compose 绘制；图标资源只含图案，不能把背景一起导出。
- 图标、可见底板和点击区域分别定尺寸；保留现有按压与回弹，由公共组件统一控制。
- 11 张插画需要另行做原生矢量／Path／Canvas 重建；它们包含复合画面，不宜直接用一个标准小图标替换。
- 2026-12-08 已实施：76 个功能 PNG 身份统一映射为 42 个官方 Material Symbols Rounded 矢量；所有功能调用已改用 `ms_*`，仅 11 张插画继续使用 PNG。旧 PNG 暂留作原型参考，不再作为功能图标绘制。

## Material 选型表（同义资源合并）

| 类别 | 用途 | Material 搜索候选 | 对应 PNG（均省略 proto_ 和 .png） |
| --- | --- | --- | --- |
| 通用操作 | 返回 | `arrow_back` | back |
| 通用操作 | 更多操作 | `more_vert` | more |
| 通用操作 | 搜索 | `search` | search、search_input、search_empty_icon |
| 通用操作 | 全选 | `done_all` | check_all |
| 通用操作 | 已选中 | `check_circle` | checked |
| 通用操作 | 进入下一层 | `chevron_right` | chevron |
| 通用操作 | 编辑／重命名 | `edit` | edit、menu_edit、marker_edit、rename_prompt |
| 通用操作 | 删除 | `delete / delete_outline` | menu_delete、marker_remove、model_delete、delete_prompt、model_delete_prompt |
| 通用操作 | 导出 | `ios_share / file_upload` | export、menu_export |
| 通用操作 | 取消任务 | `cancel` | cancel_prompt |
| 通用操作 | 成功提示 | `check_circle` | toast |
| 底部导航 | 录音库 | `grid_view / library_music` | nav_record、nav_record_idle |
| 底部导航 | 转写任务 | `assignment / transcription` | nav_task、nav_task_on |
| 底部导航 | 设置 | `settings / more_horiz` | nav_settings、nav_settings_on |
| 录音与播放 | 麦克风 | `mic` | hero_mic |
| 录音与播放 | 播放／继续 | `play_arrow` | play、live_resume、task_resume |
| 录音与播放 | 暂停 | `pause` | pause、live_pause、task_pause、hero_hold |
| 录音与播放 | 停止并保存 | `stop` | live_stop |
| 录音与播放 | 后退15秒 | `replay_15` | skip_back |
| 录音与播放 | 前进15秒 | `forward_15` | skip_forward |
| 录音与播放 | 播放倍速 | `speed` | speed |
| 录音与播放 | 添加时间标记 | `bookmark_add` | add_mark、play_mark、live_mark |
| 录音与播放 | 标记已添加 | `bookmark_added / bookmark` | live_mark_on |
| 录音与播放 | 已有时间标记 | `bookmark / flag` | marker、saved_mark |
| 录音与播放 | 音频标签 | `headphones` | headphones |
| 录音与播放 | 文本／字幕标签 | `subtitles` | subtitles |
| 录音与播放 | 录音文件 | `audio_file` | file、record_row、search_row |
| 录音与播放 | 录音活跃状态 | `graphic_eq` | hero_eq |
| 导出格式 | 音频文件 | `audio_file` | export_audio |
| 导出格式 | 纯文本 | `description` | export_text |
| 导出格式 | 时间轴字幕 | `subtitles` | export_subtitles |
| 设置与模型 | 自动转写 | `autorenew / auto_awesome` | auto、auto_prompt |
| 设置与模型 | 语音活动检测 | `graphic_eq / record_voice_over` | vad |
| 设置与模型 | 说话人识别 | `record_voice_over / groups` | speaker |
| 设置与模型 | 离线模型／模型仓库 | `deployed_code / inventory_2` | model、model_box |
| 设置与模型 | 启用模型 | `check_circle / download_done` | model_use |
| 模型参数 | 适用任务 | `task_alt` | parameter_uses |
| 模型参数 | 支持语言 | `language / translate` | parameter_language |
| 模型参数 | 量化方式 | `compress / tune` | parameter_quant |
| 模型参数 | 推理引擎 | `memory` | parameter_engine |
| 模型参数 | 模型来源 | `source / link` | parameter_source |
| 模型参数 | 许可证 | `license / verified` | parameter_license |
| 模型参数 | 资源占用 | `storage / memory` | parameter_resource |
| 转写状态 | 等待中 | `schedule / hourglass_empty` | task_wait、text_status_empty |
| 转写状态 | 转写运行中 | `graphic_eq / pending` | task_run、text_status |
| 转写状态 | 已暂停／挂起 | `pause_circle` | task_held |
| 转写状态 | 已完成 | `check_circle` | task_done |
| 转写状态 | 失败 | `error_outline` | task_fail |
| 转写状态 | 重新转写 | `restart_alt / refresh` | retranscribe_prompt |

## 全部 PNG：尺寸、用途与使用位置

“未引用”指源码直接引用检查结果，不等于已经删除。标题栏四项虽仍有旧资源 ID 引用，实际绘制已走矢量映射。

| 资源 | 像素尺寸 | 类型／用途 | 使用位置 |
| --- | --- | --- | --- |
| [proto_add_mark.png](../app/src/main/res/drawable-nodpi/proto_add_mark.png) | 126 × 126 | 添加时间标记 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L166) |
| [proto_auto.png](../app/src/main/res/drawable-nodpi/proto_auto.png) | 120 × 120 | 自动转写 | [OfflineModelSettings.kt](../app/src/main/java/com/example/hushtape/offline/OfflineModelSettings.kt#L37) |
| [proto_auto_prompt.png](../app/src/main/res/drawable-nodpi/proto_auto_prompt.png) | 147 × 147 | 自动转写 | [TranscriptionControls.kt](../app/src/main/java/com/example/hushtape/offline/TranscriptionControls.kt#L81) |
| [proto_back.png](../app/src/main/res/drawable-nodpi/proto_back.png) | 132 × 132 | 返回；标题栏已使用矢量 | [DesignPage.kt](../app/src/main/java/com/example/hushtape/ui/DesignPage.kt#L125) |
| [proto_cancel_prompt.png](../app/src/main/res/drawable-nodpi/proto_cancel_prompt.png) | 132 × 132 | 取消任务 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L382) |
| [proto_check_all.png](../app/src/main/res/drawable-nodpi/proto_check_all.png) | 132 × 132 | 全选；标题栏已使用矢量 | [TranscriptionTasksPage.kt](../app/src/main/java/com/example/hushtape/offline/TranscriptionTasksPage.kt#L58)、[RecordingHistory.kt](../app/src/main/java/com/example/hushtape/recording/RecordingHistory.kt#L219)、[DesignPage.kt](../app/src/main/java/com/example/hushtape/ui/DesignPage.kt#L127) |
| [proto_checked.png](../app/src/main/res/drawable-nodpi/proto_checked.png) | 144 × 144 | 已选中 | **未引用** |
| [proto_chevron.png](../app/src/main/res/drawable-nodpi/proto_chevron.png) | 57 × 57 | 进入下一层 | [PrototypeUi.kt](../app/src/main/java/com/example/hushtape/ui/PrototypeUi.kt#L404) |
| [proto_delete_prompt.png](../app/src/main/res/drawable-nodpi/proto_delete_prompt.png) | 132 × 132 | 删除 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L360) |
| [proto_edit.png](../app/src/main/res/drawable-nodpi/proto_edit.png) | 78 × 87 | 编辑／重命名 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L306) |
| [proto_export.png](../app/src/main/res/drawable-nodpi/proto_export.png) | 135 × 135 | 导出 | [OfflineModelSettings.kt](../app/src/main/java/com/example/hushtape/offline/OfflineModelSettings.kt#L33) |
| [proto_export_audio.png](../app/src/main/res/drawable-nodpi/proto_export_audio.png) | 135 × 135 | 音频文件 | [ExportDialog.kt](../app/src/main/java/com/example/hushtape/export/ExportDialog.kt#L141) |
| [proto_export_subtitles.png](../app/src/main/res/drawable-nodpi/proto_export_subtitles.png) | 135 × 135 | 时间轴字幕 | [ExportDialog.kt](../app/src/main/java/com/example/hushtape/export/ExportDialog.kt#L143) |
| [proto_export_text.png](../app/src/main/res/drawable-nodpi/proto_export_text.png) | 135 × 135 | 纯文本 | [ExportDialog.kt](../app/src/main/java/com/example/hushtape/export/ExportDialog.kt#L142) |
| [proto_file.png](../app/src/main/res/drawable-nodpi/proto_file.png) | 135 × 135 | 录音文件 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L305) |
| [proto_headphones.png](../app/src/main/res/drawable-nodpi/proto_headphones.png) | 57 × 57 | 音频标签 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L142) |
| [proto_hero.png](../app/src/main/res/drawable-nodpi/proto_hero.png) | 1026 × 630 | 插画／复合画面，单独重建 | [RecordingScreen.kt](../app/src/main/java/com/example/hushtape/recording/RecordingScreen.kt#L265) |
| [proto_hero_eq.png](../app/src/main/res/drawable-nodpi/proto_hero_eq.png) | 114 × 114 | 录音活跃状态 | [RecordingScreen.kt](../app/src/main/java/com/example/hushtape/recording/RecordingScreen.kt#L304) |
| [proto_hero_hold.png](../app/src/main/res/drawable-nodpi/proto_hero_hold.png) | 114 × 114 | 暂停 | [RecordingScreen.kt](../app/src/main/java/com/example/hushtape/recording/RecordingScreen.kt#L304) |
| [proto_hero_live.png](../app/src/main/res/drawable-nodpi/proto_hero_live.png) | 1026 × 630 | 插画／复合画面，单独重建 | [RecordingScreen.kt](../app/src/main/java/com/example/hushtape/recording/RecordingScreen.kt#L265) |
| [proto_hero_mic.png](../app/src/main/res/drawable-nodpi/proto_hero_mic.png) | 114 × 114 | 麦克风 | [RecordingScreen.kt](../app/src/main/java/com/example/hushtape/recording/RecordingScreen.kt#L292) |
| [proto_hero_paused.png](../app/src/main/res/drawable-nodpi/proto_hero_paused.png) | 1026 × 630 | 插画／复合画面，单独重建 | [RecordingScreen.kt](../app/src/main/java/com/example/hushtape/recording/RecordingScreen.kt#L265) |
| [proto_live_art.png](../app/src/main/res/drawable-nodpi/proto_live_art.png) | 804 × 729 | 插画／复合画面，单独重建 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L296) |
| [proto_live_mark.png](../app/src/main/res/drawable-nodpi/proto_live_mark.png) | 162 × 162 | 添加时间标记 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L312) |
| [proto_live_mark_on.png](../app/src/main/res/drawable-nodpi/proto_live_mark_on.png) | 162 × 162 | 标记已添加 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L312) |
| [proto_live_marked.png](../app/src/main/res/drawable-nodpi/proto_live_marked.png) | 804 × 729 | 插画／复合画面，单独重建 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L295) |
| [proto_live_pause.png](../app/src/main/res/drawable-nodpi/proto_live_pause.png) | 252 × 252 | 暂停 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L314) |
| [proto_live_paused.png](../app/src/main/res/drawable-nodpi/proto_live_paused.png) | 804 × 729 | 插画／复合画面，单独重建 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L294) |
| [proto_live_resume.png](../app/src/main/res/drawable-nodpi/proto_live_resume.png) | 252 × 252 | 播放／继续 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L314) |
| [proto_live_stop.png](../app/src/main/res/drawable-nodpi/proto_live_stop.png) | 162 × 162 | 停止并保存 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L316) |
| [proto_marker.png](../app/src/main/res/drawable-nodpi/proto_marker.png) | 135 × 135 | 已有时间标记 | [RecordingBookmarks.kt](../app/src/main/java/com/example/hushtape/recording/RecordingBookmarks.kt#L107) |
| [proto_marker_edit.png](../app/src/main/res/drawable-nodpi/proto_marker_edit.png) | 78 × 81 | 编辑／重命名 | [RecordingBookmarks.kt](../app/src/main/java/com/example/hushtape/recording/RecordingBookmarks.kt#L109) |
| [proto_marker_remove.png](../app/src/main/res/drawable-nodpi/proto_marker_remove.png) | 132 × 132 | 删除 | [RecordingBookmarks.kt](../app/src/main/java/com/example/hushtape/recording/RecordingBookmarks.kt#L110) |
| [proto_menu_delete.png](../app/src/main/res/drawable-nodpi/proto_menu_delete.png) | 63 × 63 | 删除 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L213) |
| [proto_menu_edit.png](../app/src/main/res/drawable-nodpi/proto_menu_edit.png) | 63 × 63 | 编辑／重命名 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L211) |
| [proto_menu_export.png](../app/src/main/res/drawable-nodpi/proto_menu_export.png) | 63 × 63 | 导出 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L212) |
| [proto_model.png](../app/src/main/res/drawable-nodpi/proto_model.png) | 135 × 135 | 离线模型／模型仓库 | [ModelCatalog.kt](../app/src/main/java/com/example/hushtape/offline/ModelCatalog.kt#L61)、[OfflineModelSettings.kt](../app/src/main/java/com/example/hushtape/offline/OfflineModelSettings.kt#L45) |
| [proto_model_box.png](../app/src/main/res/drawable-nodpi/proto_model_box.png) | 96 × 96 | 离线模型／模型仓库 | [ModelCatalog.kt](../app/src/main/java/com/example/hushtape/offline/ModelCatalog.kt#L48) |
| [proto_model_delete.png](../app/src/main/res/drawable-nodpi/proto_model_delete.png) | 57 × 57 | 删除 | [ModelCatalog.kt](../app/src/main/java/com/example/hushtape/offline/ModelCatalog.kt#L90) |
| [proto_model_delete_prompt.png](../app/src/main/res/drawable-nodpi/proto_model_delete_prompt.png) | 132 × 132 | 删除 | [ModelCatalog.kt](../app/src/main/java/com/example/hushtape/offline/ModelCatalog.kt#L100) |
| [proto_model_use.png](../app/src/main/res/drawable-nodpi/proto_model_use.png) | 57 × 57 | 启用模型 | [ModelCatalog.kt](../app/src/main/java/com/example/hushtape/offline/ModelCatalog.kt#L81) |
| [proto_more.png](../app/src/main/res/drawable-nodpi/proto_more.png) | 132 × 132 | 更多操作；标题栏已使用矢量 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L138)、[DesignPage.kt](../app/src/main/java/com/example/hushtape/ui/DesignPage.kt#L124) |
| [proto_nav_record.png](../app/src/main/res/drawable-nodpi/proto_nav_record.png) | 84 × 84 | 录音库 | **未引用** |
| [proto_nav_record_idle.png](../app/src/main/res/drawable-nodpi/proto_nav_record_idle.png) | 84 × 84 | 录音库 | [PrototypeUi.kt](../app/src/main/java/com/example/hushtape/ui/PrototypeUi.kt#L235) |
| [proto_nav_settings.png](../app/src/main/res/drawable-nodpi/proto_nav_settings.png) | 90 × 84 | 设置 | [PrototypeUi.kt](../app/src/main/java/com/example/hushtape/ui/PrototypeUi.kt#L235) |
| [proto_nav_settings_on.png](../app/src/main/res/drawable-nodpi/proto_nav_settings_on.png) | 90 × 84 | 设置 | **未引用** |
| [proto_nav_task.png](../app/src/main/res/drawable-nodpi/proto_nav_task.png) | 84 × 84 | 转写任务 | [PrototypeUi.kt](../app/src/main/java/com/example/hushtape/ui/PrototypeUi.kt#L235) |
| [proto_nav_task_on.png](../app/src/main/res/drawable-nodpi/proto_nav_task_on.png) | 84 × 84 | 转写任务 | **未引用** |
| [proto_parameter_engine.png](../app/src/main/res/drawable-nodpi/proto_parameter_engine.png) | 63 × 63 | 推理引擎 | [ModelCatalog.kt](../app/src/main/java/com/example/hushtape/offline/ModelCatalog.kt#L118) |
| [proto_parameter_language.png](../app/src/main/res/drawable-nodpi/proto_parameter_language.png) | 63 × 63 | 支持语言 | [ModelCatalog.kt](../app/src/main/java/com/example/hushtape/offline/ModelCatalog.kt#L117) |
| [proto_parameter_license.png](../app/src/main/res/drawable-nodpi/proto_parameter_license.png) | 63 × 63 | 许可证 | [ModelCatalog.kt](../app/src/main/java/com/example/hushtape/offline/ModelCatalog.kt#L118) |
| [proto_parameter_quant.png](../app/src/main/res/drawable-nodpi/proto_parameter_quant.png) | 63 × 63 | 量化方式 | [ModelCatalog.kt](../app/src/main/java/com/example/hushtape/offline/ModelCatalog.kt#L117) |
| [proto_parameter_resource.png](../app/src/main/res/drawable-nodpi/proto_parameter_resource.png) | 63 × 63 | 资源占用 | [ModelCatalog.kt](../app/src/main/java/com/example/hushtape/offline/ModelCatalog.kt#L118) |
| [proto_parameter_source.png](../app/src/main/res/drawable-nodpi/proto_parameter_source.png) | 63 × 63 | 模型来源 | [ModelCatalog.kt](../app/src/main/java/com/example/hushtape/offline/ModelCatalog.kt#L118) |
| [proto_parameter_uses.png](../app/src/main/res/drawable-nodpi/proto_parameter_uses.png) | 63 × 63 | 适用任务 | [ModelCatalog.kt](../app/src/main/java/com/example/hushtape/offline/ModelCatalog.kt#L117) |
| [proto_pause.png](../app/src/main/res/drawable-nodpi/proto_pause.png) | 180 × 180 | 暂停 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L416) |
| [proto_play.png](../app/src/main/res/drawable-nodpi/proto_play.png) | 180 × 180 | 播放／继续 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L416) |
| [proto_play_mark.png](../app/src/main/res/drawable-nodpi/proto_play_mark.png) | 132 × 132 | 添加时间标记 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L419) |
| [proto_record_row.png](../app/src/main/res/drawable-nodpi/proto_record_row.png) | 135 × 135 | 录音文件 | [TranscriptionTasksPage.kt](../app/src/main/java/com/example/hushtape/offline/TranscriptionTasksPage.kt#L67)、[RecordingHistory.kt](../app/src/main/java/com/example/hushtape/recording/RecordingHistory.kt#L227) |
| [proto_rename_prompt.png](../app/src/main/res/drawable-nodpi/proto_rename_prompt.png) | 126 × 126 | 编辑／重命名 | [RecordingBookmarks.kt](../app/src/main/java/com/example/hushtape/recording/RecordingBookmarks.kt#L117)、[RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L346) |
| [proto_retranscribe_prompt.png](../app/src/main/res/drawable-nodpi/proto_retranscribe_prompt.png) | 132 × 132 | 重新转写 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L251) |
| [proto_saved_mark.png](../app/src/main/res/drawable-nodpi/proto_saved_mark.png) | 135 × 135 | 已有时间标记 | [RecordingBookmarks.kt](../app/src/main/java/com/example/hushtape/recording/RecordingBookmarks.kt#L107) |
| [proto_search.png](../app/src/main/res/drawable-nodpi/proto_search.png) | 132 × 132 | 搜索；标题栏已使用矢量 | [RecordingScreen.kt](../app/src/main/java/com/example/hushtape/recording/RecordingScreen.kt#L181)、[DesignPage.kt](../app/src/main/java/com/example/hushtape/ui/DesignPage.kt#L126) |
| [proto_search_empty.png](../app/src/main/res/drawable-nodpi/proto_search_empty.png) | 336 × 336 | 插画／复合画面，单独重建 | [RecordingSearch.kt](../app/src/main/java/com/example/hushtape/recording/RecordingSearch.kt#L80) |
| [proto_search_empty_icon.png](../app/src/main/res/drawable-nodpi/proto_search_empty_icon.png) | 168 × 168 | 搜索 | [RecordingSearch.kt](../app/src/main/java/com/example/hushtape/recording/RecordingSearch.kt#L81) |
| [proto_search_input.png](../app/src/main/res/drawable-nodpi/proto_search_input.png) | 66 × 66 | 搜索 | [RecordingSearch.kt](../app/src/main/java/com/example/hushtape/recording/RecordingSearch.kt#L58) |
| [proto_search_row.png](../app/src/main/res/drawable-nodpi/proto_search_row.png) | 135 × 135 | 录音文件 | [RecordingSearch.kt](../app/src/main/java/com/example/hushtape/recording/RecordingSearch.kt#L94) |
| [proto_skip_back.png](../app/src/main/res/drawable-nodpi/proto_skip_back.png) | 132 × 132 | 后退15秒 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L415) |
| [proto_skip_forward.png](../app/src/main/res/drawable-nodpi/proto_skip_forward.png) | 132 × 132 | 前进15秒 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L418) |
| [proto_speaker.png](../app/src/main/res/drawable-nodpi/proto_speaker.png) | 120 × 120 | 说话人识别 | [OfflineModelSettings.kt](../app/src/main/java/com/example/hushtape/offline/OfflineModelSettings.kt#L42) |
| [proto_speed.png](../app/src/main/res/drawable-nodpi/proto_speed.png) | 63 × 63 | 播放倍速 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L186) |
| [proto_subtitles.png](../app/src/main/res/drawable-nodpi/proto_subtitles.png) | 57 × 57 | 文本／字幕标签 | [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L142) |
| [proto_task_done.png](../app/src/main/res/drawable-nodpi/proto_task_done.png) | 126 × 126 | 已完成 | [TranscriptionTasksPage.kt](../app/src/main/java/com/example/hushtape/offline/TranscriptionTasksPage.kt#L103) |
| [proto_task_empty.png](../app/src/main/res/drawable-nodpi/proto_task_empty.png) | 510 × 450 | 插画／复合画面，单独重建 | [TranscriptionTasksPage.kt](../app/src/main/java/com/example/hushtape/offline/TranscriptionTasksPage.kt#L82) |
| [proto_task_fail.png](../app/src/main/res/drawable-nodpi/proto_task_fail.png) | 126 × 126 | 失败 | [TranscriptionTasksPage.kt](../app/src/main/java/com/example/hushtape/offline/TranscriptionTasksPage.kt#L104) |
| [proto_task_held.png](../app/src/main/res/drawable-nodpi/proto_task_held.png) | 135 × 135 | 已暂停／挂起 | [TranscriptionTasksPage.kt](../app/src/main/java/com/example/hushtape/offline/TranscriptionTasksPage.kt#L101) |
| [proto_task_pause.png](../app/src/main/res/drawable-nodpi/proto_task_pause.png) | 132 × 132 | 暂停 | [TranscriptionTasksPage.kt](../app/src/main/java/com/example/hushtape/offline/TranscriptionTasksPage.kt#L136) |
| [proto_task_resume.png](../app/src/main/res/drawable-nodpi/proto_task_resume.png) | 132 × 132 | 播放／继续 | [TranscriptionTasksPage.kt](../app/src/main/java/com/example/hushtape/offline/TranscriptionTasksPage.kt#L167) |
| [proto_task_run.png](../app/src/main/res/drawable-nodpi/proto_task_run.png) | 135 × 135 | 转写运行中 | [TranscriptionTasksPage.kt](../app/src/main/java/com/example/hushtape/offline/TranscriptionTasksPage.kt#L102) |
| [proto_task_wait.png](../app/src/main/res/drawable-nodpi/proto_task_wait.png) | 135 × 135 | 等待中 | [TranscriptionTasksPage.kt](../app/src/main/java/com/example/hushtape/offline/TranscriptionTasksPage.kt#L105) |
| [proto_text_empty.png](../app/src/main/res/drawable-nodpi/proto_text_empty.png) | 570 × 495 | 插画／复合画面，单独重建 | [TranscriptionControls.kt](../app/src/main/java/com/example/hushtape/offline/TranscriptionControls.kt#L22) |
| [proto_text_running.png](../app/src/main/res/drawable-nodpi/proto_text_running.png) | 570 × 495 | 插画／复合画面，单独重建 | [TranscriptionControls.kt](../app/src/main/java/com/example/hushtape/offline/TranscriptionControls.kt#L22) |
| [proto_text_status.png](../app/src/main/res/drawable-nodpi/proto_text_status.png) | 108 × 108 | 转写运行中 | [TranscriptionControls.kt](../app/src/main/java/com/example/hushtape/offline/TranscriptionControls.kt#L49) |
| [proto_text_status_empty.png](../app/src/main/res/drawable-nodpi/proto_text_status_empty.png) | 108 × 108 | 等待中 | [TranscriptionControls.kt](../app/src/main/java/com/example/hushtape/offline/TranscriptionControls.kt#L49) |
| [proto_text_waiting.png](../app/src/main/res/drawable-nodpi/proto_text_waiting.png) | 570 × 495 | 插画／复合画面，单独重建 | [TranscriptionControls.kt](../app/src/main/java/com/example/hushtape/offline/TranscriptionControls.kt#L22) |
| [proto_toast.png](../app/src/main/res/drawable-nodpi/proto_toast.png) | 66 × 66 | 成功提示 | [PrototypeUi.kt](../app/src/main/java/com/example/hushtape/ui/PrototypeUi.kt#L419) |
| [proto_vad.png](../app/src/main/res/drawable-nodpi/proto_vad.png) | 120 × 120 | 语音活动检测 | [OfflineModelSettings.kt](../app/src/main/java/com/example/hushtape/offline/OfflineModelSettings.kt#L40) |

## 后续替换顺序

1. 通用按钮与播放器：先清除烘焙白底和留白导致的尺寸错误。
2. 导航、列表、菜单、设置和模型参数：共用一套矢量图标与尺寸规范。
3. 转写状态：静态图标改矢量，运行和等待的动态反馈用 Compose 绘制。
4. 首页和录音插画：保留造型意图，拆分背景轮廓、图标和动态元素后重建。
5. 全量替换确认后，清理旧 PNG 与失效映射。

## 已实施的矢量替换

全选使用 `done_all`；录音列表使用 `play_arrow`；来源使用 `link`；许可使用 `verified`；失败使用 `error`；前后跳转使用 `fast_forward` / `fast_rewind`，实际仍跳转 15 秒。完整对应见 [mapping.json](../.design/material-symbols/mapping.json)。

下载了 42 个 Google 官方 Material Symbols Rounded 默认 24px SVG，并转为本地 Android VectorDrawable；来源、原始 SVG、Apache-2.0 许可证位于 [.design/material-symbols](../.design/material-symbols/README.md)，应用内附带许可证。未新增 Maven 或运行时依赖。

### 最新选型与播放器样式

2026-12-08：统一 Rounded 填充（FILL=1）系列，turned_in 使用官方 Material Icons Round 原版。任务：等待 hourglass_top、运行 translate、完成 check_circle、失败 warning。导航：录音 dashboard、转写 file_open、设置 more。语音条目 play_arrow。播放器：后退 history、前进水平镜像 history、播放 play_arrow、标记 turned_in；辅助按钮浅色圆底配棕色图案，主播放深棕圆底配白色图案，保留按压回弹。

本轮新增下载 8 个官方 Round 图标，已有 42 个切换为填充版本，总计 50 个本地矢量。无新增运行时依赖。
