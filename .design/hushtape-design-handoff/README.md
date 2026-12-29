# Hushtape · Figma 开发交接

先读 index.json，按任务只加载对应的 screens/*.json。PNG 是视觉对照，assets/ 是可复用素材。

- box 为 [x, y, width, height]，相对父节点的左上角，单位为 Figma px；画板根节点从 (0, 0) 开始。
- 矢量和多层插画保留为独立素材；asset 指向包内的 SVG 或 PNG。assets.json 按 Figma 节点 ID 建索引。
- waveform.heightsPercent 是设计示例里的柱高百分比。应用里的波形由录音或回放数据生成。
- 文本、列表、控件和导航用 UI 代码实现。画板 PNG 仅作视觉验收参考。
- interactions 保留原型跳转和状态动作；外部目标不在本次导出范围内时会列在 index.json。
