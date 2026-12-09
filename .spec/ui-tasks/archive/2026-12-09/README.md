# 旧 UI 计划归档（2026-12-09）

这里保存原 25 项任务及 [收敛前 UI_GUIDE 快照](UI_GUIDE.before-consolidation.md)。原勾选状态与说明用于历史追溯，**不代表当前还需要把每项重新实现**。当前待办仅见 [五项新任务](../../README.md)，最终规则见 [当前指南](../../../UI_GUIDE.md)，交付变更见 [用户对话任务19](../../../tasks/19_user-dialogue-ui-motion.md)。

## 旧任务去向

| 旧任务 | 当前判断 | 归入新任务 |
| --- | --- | --- |
| [01_shared-motion-controls](01_shared-motion-controls.md) | 已交付，旧缩小参数已被新版按下放大替代 | 05 |
| [02_sheets-and-status-feedback](02_sheets-and-status-feedback.md) | 弹框／提示已交付，焦点与错误收口 | 02、05 |
| [03_navigation-motion](03_navigation-motion.md) | 导航叠层和回弹已交付，性能／异常退出收口 | 01、02 |
| [04_recording-entry-morph](04_recording-entry-morph.md) | 旧跨页形变方案被不自动跳页和 Canvas 七瓣方案替代 | 不再另立开发任务 |
| [05_live-recording-interactions](05_live-recording-interactions.md) | 实时录音与图形已交付 | 01、05 |
| [06_recording-library-navigation](06_recording-library-navigation.md) | 分类、列表与拖拽已交付 | 01、02 |
| [07_recording-save-and-return](07_recording-save-and-return.md) | 保存功能已有，结束／异常离页动画仍需统一 | 02 |
| [08_playback-tabs-and-controls](08_playback-tabs-and-controls.md) | 播放器、标签底板、倍速已交付 | 03 |
| [09_waveform-seek-and-markers](09_waveform-seek-and-markers.md) | 七秒波形已交付，拖动事务仍有缺口 | 03 |
| [10_detail-actions-and-rename](10_detail-actions-and-rename.md) | 菜单、输入弹框、删除确认已交付 | 02、05 |
| [11_bookmark-feedback-and-navigation](11_bookmark-feedback-and-navigation.md) | 标记入退场已交付，边界衔接收口 | 03 |
| [12_subtitle-following](12_subtitle-following.md) | 字幕跟随的柔和过渡未完整实现 | 04 |
| [13_transcript-processing-and-replacement](13_transcript-processing-and-replacement.md) | 状态区已交付，旧字幕持续阅读与版本衔接未完整实现 | 04 |
| [14_global-search-experience](14_global-search-experience.md) | 搜索展开、历史删除和进度收尾已交付 | 05 |
| [15_transcription-queue-overview](15_transcription-queue-overview.md) | 任务列表与录音占用状态已交付 | 02、05 |
| [16_transcription-queue-reordering](16_transcription-queue-reordering.md) | 基本排序已存在，抓取预览／让位／边滚／替代动作仍缺 | 02 |
| [17_batch-transcription](17_batch-transcription.md) | 独立批量页与只改变复选框已交付 | 05 |
| [18_settings-interactions](18_settings-interactions.md) | 公共设置及录音通知定制已交付 | 05 |
| [19_offline-model-management](19_offline-model-management.md) | 模型展示／下载交互／独立详情已交付；引擎接入属业务任务18 | 05 |
| [20_recording-export-workflow](20_recording-export-workflow.md) | 导出主流程已有，公共选择和按钮已交付 | 05 |
| [21_workflow-acceptance](21_workflow-acceptance.md) | 不再独立开展全量验收，按改动范围检查 | 分散入01–05 |
| [22_accessibility-and-frame-timing](22_accessibility-and-frame-timing.md) | 帧耗和无障碍保留为真实待办 | 01、05 |
| [23_recording-category-management](23_recording-category-management.md) | 已按本轮新需求实现分类新建／删除／聚拢投放 | 02 |
| [24_speaker-naming-and-review](24_speaker-naming-and-review.md) | 说话人改名入口及姓名复核暂缓，不自动恢复 | 不计入当前5项 |
| [25_time-marker-undo](25_time-marker-undo.md) | 删除标记撤销暂缓，当前为向下渐出后移除 | 不计入当前5项 |

旧任务中的“图标按下缩小”“首次录音自动开详情”“固定花瓣旋转”“选中整卡染色”“独立的分类待确认实现”等要求已经被后续用户指令替代，不能从归档重新恢复。
