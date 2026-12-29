# UI 任务（2026-12-09 收敛版）

当前仅保留 **5 项待办**。这些轮次的大部分 UI 和动画已交付，不再按旧 25 项重新开发，也不把旧文件未勾选的验收点直接算作欠账。

- 当前规则：[UI_GUIDE](../UI_GUIDE.md)。
- 完整对话交付记录：[用户对话任务 19](../tasks/19_user-dialogue-ui-motion.md)。
- 历史计划：[原 25 项与旧指南快照](archive/2026-12-09/README.md)。旧编号只用于追溯，当前 UI 编号以本页为准。
- 状态约定：代码已交付、构建已通过、用户视觉验收、实机帧耗通过是不同状态。用户负责主要效果验收，代理完成必要编译和定向逻辑检查。

## 当前任务

| 状态 | 任务 | 具体剩余 |
| --- | --- | --- |
| 待接取 | [01_scroll-and-frame-performance](<./01_scroll-and-frame-performance.md>) · 滚动与高频动效性能收口 | 未测完新包帧耗；按实机复现定位热点 |
| 待接取 | [02_navigation-and-drag-consistency](<./02_navigation-and-drag-consistency.md>) · 页面退场、分类归位与队列拖动 | 保存／异常离页、队列抓取预览和排序替代入口 |
| 待接取 | [03_waveform-seek-and-bookmark-polish](<./03_waveform-seek-and-bookmark-polish.md>) · 波形拖动提交与标记衔接 | 拖动预览与实际 seek 分离、跨段补算 |
| 部分完成 | [04_transcript-reading-and-version-continuity](<./04_transcript-reading-and-version-continuity.md>) · 字幕阅读与旧结果版本衔接 | 柔和跟随、换版后保留阅读位置和失败路径验证 |
| 待接取 | [05_accessibility-and-shared-state-finish](<./05_accessibility-and-shared-state-finish.md>) · 无障碍、减少动态效果与公共状态收口 | 手写时钟停动、焦点替代操作与资源清理 |

## 执行边界

1. 优先处理用户能复现的问题；先做 01 或 04，其他项按反馈接取，不同时铺开五条线。
2. 已确认的导航、七瓣图形、通知定制、分类管理和按钮配色保持，不恢复旧交互方案。
3. 不新增一轮全量 UI 测试或全部重做验收任务；每次只验证受影响范围。无实机新数据时明确写“待用户验收”。
4. 强杀／重启后续录、说话人改名复核、删除标记撤销属于暂缓产品扩展，不计入这 5 项，也不擅自实现。
5. 原业务／模型任务仍由 [TASKS](../TASKS.md) 管理，UI 任务不重复接入引擎或做性能跑分。
