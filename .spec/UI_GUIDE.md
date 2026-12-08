# Hushtape UI 与动效设计指南

设计基线为 2026-12-07 的 Compose 页面和任务 17 的本地交付原型。审计来自规格、47 个画板的索引与页面源码。下文的交互是实施目标，时间、形状和位移是原型初值，手感与性能以真机验证为准。

项目依据见[产品规格](SPEC.md)、[实施任务](TASKS.md)、[任务 17 的状态映射](tasks/17_prototype-handoff.md)及[本地设计交付包](../.design/hushtape-design-handoff/README.md)。后续做界面调整时，先读本页的核心目标和相关 UI 任务，再对照当前页面代码。

## UI 优化的核心目标

1. **让用户确信声音已经开始收录、暂停，或者落盘。** 录音卡到实时录音页、暂停和保存要看起来是同一条录音在改变形态。收音、保存、异常恢复的文案和动画都由真实状态驱动。首屏提示避开录音主操作。
2. **让手指先得到答案。** 按下、滑动、拖拽时，控件立即回应。松手才提交定位、排序等有副作用的操作，取消手势能回到有效状态。需要等待的操作将确认反馈留给真实结果。
3. **用动效维持上下文。** 用户可以看出从哪张卡进入、当前在哪个标签、刚跳到哪句字幕、哪个任务移动了。往返恢复应有的滚动、选择和查询状态。播放、跟随和字幕版本各有清晰的状态归属。
4. **把「重呼吸感」集中在录音主线。** 按下先收拢，状态确认后舒展，松手带一点回弹。页面同时突出一个主要变化，段落、时间码、表单和高频列表提供稳定参照。长时间录制或阅读时，界面的活跃感来自真实信号与轻微局部变化。
5. **保持长录音和离线转写的可用性。** 录音互斥、原音保存、队列持久化和旧字幕保护受业务状态约束。视觉更新局部化，转写并行争用资源时也要能拖动、滚动和取消。系统关闭动画后，实时信号、交互状态和替代操作仍完整可用。

## 现状审计

下表记录任务 17 的基线。当前导航要求见下文。

| 优先级 | 已在代码中确认的现象 | 设计影响 |
| --- | --- | --- |
| 高 | 首页录音和实时录音用数张 PNG 交叉淡化。主导航有 `Crossfade`，大部分子页由路由直接换内容。 | 进入录音、暂停和返回缺少同一主体的连续轨迹。见 [RecordingScreen.kt](../app/src/main/java/com/example/hushtape/recording/RecordingScreen.kt#L82) 和 [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L219)。 |
| 高 | 音频／文本用 `HorizontalPager`，标签填色按 `currentPage` 切换。波形的每次拖动事件会调用播放器定位。 | 标签与手指偏移脱节，播放器定位与可视预览耦合。见 [RecordingDetails.kt](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L130)。 |
| 高 | 字幕高亮直接换色，离开可视区就跳到目标行。任务挂起时，文本页状态图会替代仍可读取的旧字幕。 | 会打断长字幕阅读，重转写过程中用户暂时看不到旧结果。见 [TranscriptPage.kt](../app/src/main/java/com/example/hushtape/recording/TranscriptPage.kt) 和 [录音详情的文本分支](../app/src/main/java/com/example/hushtape/recording/RecordingDetails.kt#L151)。 |
| 高 | 等待任务的拖动入口复用继续图标。拖动更新触点，松手才计算顺序。 | 缺少抓取、合法目标、邻项让位和落位反馈。见 [TranscriptionTasksPage.kt](../app/src/main/java/com/example/hushtape/offline/TranscriptionTasksPage.kt)。 |
| 中 | 搜索输入变化即清空结果进入去抖等待，空白查询也可能显示「没有匹配的结果」。 | 首次打开、查询中、查无结果语义混在一起，连续输入可能反复切布局。见 [RecordingSearch.kt](../app/src/main/java/com/example/hushtape/recording/RecordingSearch.kt)。 |
| 中 | 共用控件依赖静态图片与默认按感。复选框在图片按钮和原生复选框之间切换。导出选择首项后才增加完整底栏。 | 选择状态缺少连续反馈，点第一项会改变列表高度。见 [PrototypeUi.kt](../app/src/main/java/com/example/hushtape/ui/PrototypeUi.kt) 和 [导出选择](../app/src/main/java/com/example/hushtape/recording/RecordingHistory.kt#L69)。 |

### 产品范围待定项

`SPEC.md` 保留分类增删、移动录音、说话人改名和新结果姓名核对的要求。任务 17 的当前界面移除了对应入口。日常动效任务按任务 17 所描述的界面开展。设计建议是分类管理放在分类条末端，移动录音放进详情菜单，说话人改名由标签进入，新结果发布后提示核对。涉及恢复入口的 UI 任务已写好，实施前由项目方统一上述两份规格。重转写期间保留旧字幕的阅读能力属于本轮主线，其完成独立于标签编辑入口。

## 视觉语言与全局交互

- **配色。** 白色 `#FFFFFF` 承载内容，雾灰 `#F5F3F2` 承载背景，浅陶色 `#F1DDD3` 用于选中和预览，胡桃棕 `#7B4935` 用于录音、播放和主操作，深棕黑 `#251D19` 用于阅读。录音变色集中在主图和局部遮罩。危险、错误、因录音暂停同时有文字或图标，颜色提供辅助线索。沿用[项目主题](../app/src/main/java/com/example/hushtape/ui/theme/Theme.kt)。
- **文字与版式。** 标题和正文沿用现有字体体系，计时和进度使用等宽数字并预留宽度。字幕、设置说明、表单输入、模型参数与章节标题作视觉锚点，状态反馈通过背景、描边、局部位移或短淡化表达。动态字体使用相同的触控入口、阅读顺序与排版容量。
- **触控与语义。** 压缩和跟手施加在视觉层，触控区域固定，普通按钮保持至少 `48 dp`。滚动或上层手势接管时撤回按压状态。选择行对 TalkBack 提供一个可切换语义，进度条支持语义定位，拖动排序提供上移／下移。确认提示可被读出，录音秒数和进度逐帧变化无需逐次播报。
- **状态与中断。** 新动作从当前动画值接续。手势取消、系统返回、录音被打断、文件写入失败或队列变化时返回有效状态。业务操作由用户命令与业务结果驱动，视觉时间轴用于显示结果。页面重建和从后台返回按现有实际状态恢复。

| 场景 | 原型参数与反馈 |
| --- | --- |
| 按下与松手 | 首帧改变触感，按下约 `60–90 ms`，图标键缩到 `0.95`，卡片缩到 `0.985`。主录音卡视觉层向触点偏 `2–4 dp`。松手用高阻尼弹簧复位，目标约 `160–220 ms`，允许一次极小回弹。 |
| 同层切换 | 主导航底板按下即响应，松手确认切页，主标签内容约 200 ms 淡入淡出。分类选中底板跟随横向列表，筛选内容成组淡换，真实增删和排序用单行位移动画。 |
| 子页切换 | 普通进退场 `240–300 ms`，重点形变 `320–400 ms`。来源可见时接续图标、卡面或容器，来源失效时短淡化。预测返回直接读手指进度，手势取消就回到当前页。 |
| 底部弹层与弹窗 | 底部菜单采用约 `28%` 的遮罩及原生拖拽。录音操作菜单上的重命名和删除确认在同一底部面板内从下方弹入，取消后返回原菜单。保存中标明忙碌，失败时保留当前内容和输入。 |
| 短通知与错误 | 成功反馈靠近触发位置上浮 `6 dp`，淡入一次再淡出。失败原因留在对应控件旁，具备恢复条件时显示重试。确认删除使用明确的动作名及后果说明。 |
| 等待与进度 | 预留稳定高度。未知进度用当前操作附近的缓慢循环，可对短等待做延迟显示。真实进度值之间短插值，暂停停在最后值。转写的文字、说话人与模型下载的传输、校验均有各自阶段文案。 |
| 系统减少动态效果 | 动画缩放为零时直接到位，关闭装饰循环。保留拖动位置、实时波形、静态进度、焦点和所有操作。播放或录音离开前台后，以实际状态决定是否继续绘制。 |

## 主导航迭代结论

- **按下就回应。** 手指按下任一标签，底板立即开始移动并放大。松手确认页面，取消回原项。横拖直接跟手，按松手位置就近落位。业务提交与动效分别处理。
- **保留白色胶囊，外围透明。** 列表可以滚过栏后方，末行可以滚到栏上方。图标靠近文字，底板只给实际覆盖到的图文染棕。触控与无障碍选择共用同一目标，取消默认方形波纹。
- **松手时画面连续。** 底板约放大 22%，可撑出白色胶囊，栏体约放大 2.5%。已选与未选标签都有放大与回弹。切换落位可有更强回弹，位置、尺寸与着色从松手前的画面接续。
- **把切页成本前移。** 主界面启动时预建录音、转写任务、设置三个 Compose 页面。切页约 200 ms 淡入淡出，当前页立即接收操作，隐页停止实时计时和本地返回处理。进入子页时释放三页界面，保留可保存的滚动状态。
- **先验证连续性和帧耗，再调力度。** 观察快速点按、同槽松手、跨槽拖动、取消和来回切页，排除闪回原槽、缩小一帧和误提交。复测冷启动与预建后的切页，区分页面创建、布局、绘制和图层合成的开销。
- **后续任务使用相同原则。** 录音形变（04）与波形拖动（09）继承即时反馈和当前画面接续。队列排序（16）继承手势预览、松手校验和落位。导航栏的放大幅度仅用于该控件。任务 22 增加启动与切页的独立对照。

## 逐页交互设计

### 录音首页与实时录音

| 页面与组件 | 动作、状态与落点 |
| --- | --- |
| 首页录音卡和麦克风 | 卡片采用固定触控容器、可变形轮廓和可单独着色的底层。按下时卡面向指尖轻收；松手发起录音，先显示「正在打开麦克风」或「等待转写暂停」。实际开始收音后轮廓展开并接到实时主图，棕色遮罩随容器变化。权限拒绝、麦克风失败或无法开始时轮廓回位，原因显示在卡旁。 |
| 首页录音中／暂停 | 返回首页时主形状折回计时胶囊。同一会话可以重新展开，计时持续或按真实暂停状态冻结。查看详情、暂停／继续、结束并保存占固定位置，更新只作用到对应控件。首页录音区和录音列表采用无波形布局。 |
| 录音库、分类、条目与搜索入口 | 选中条滑动，分类数量原位淡换，空分类独立淡入。录音行轻压，打开时标题和文件图标接到详情；行内转写状态局部换色。保存、删除只移动受影响的条目。点放大镜时承接输入框的图标，输入框稳定后请求键盘。分类管理和移动入口采用上节的范围决定。 |
| 实时录音主图、计时与波形 | 主轮廓在展开的圆润形状和收紧的椭圆之间变化。波形随麦克风采样向前滚动，轮廓可随真实输入起伏约 `2 dp`。暂停约 `240 ms` 收紧，计时和既有波形冻结，暂停键图形切成继续。恢复沿同一路径展开，后续真实采样接上已有波形，静音时趋平。 |
| 时间标记与重命名 | 新增成功后，标记键单次描边收成标记图标，新行出现。录音文件名、标记名打开底部表单，提交成功后原位换字，失败保留输入和重试。删除标记时该行收起、相邻行补位。撤销可作为后续补充，需复用标记存储。 |
| 首次自动转写、通知和故障 | 首次成功录音时展示可略过的就地询问，控件避开暂停、结束和波形。开启后收为简短状态，立即适用于本条录音。系统权限和通知设置使用系统界面；中断、空间不足、异常恢复根据录音服务的结果显示就地信息，同时辨别当前是否仍在收音。 |
| 结束、保存与确认落点 | 结束按钮原位进入「正在保存」，录音波形停住。存储确认后主体约 `360 ms` 收成文件标记，新录音行承接该标记。若当前浏览分类不含新条目，保留分类并给「查看录音」操作。保存失败回到可解释状态，错误位置明确。 |

### 录音详情、回放、字幕与搜索

| 页面与组件 | 动作、状态与落点 |
| --- | --- |
| 详情页头、音频／文本、共用播放器 | 标签底板随 Pager 实际偏移滑动。「音频」或「文本」内容承接横向手势，标题、播放控制和真实进度位于 Pager 外。进出详情使用来源图标与容器承接；菜单、改名、删除确认、重转写确认与取消任务使用连续底部弹层。 |
| 波形、播放头、进度和定位 | 准备波形时留固定高度，数据就绪后淡入，读取失败时在原位提供可操作进度条。播放头和标记刻度叠在波形上，播放推进只更新局部绘制。横拖时浮标与预览线逐帧跟手，放手提交一次定位，手势取消回到真实播放位置。点按仍可直接跳转。 |
| 播放、暂停、±15 秒、倍速、时间标记 | 播放三角和暂停双竖线短形变，前后跳转沿对应方向亮一次。倍速弹层选中填色，倍率原位淡换。新增标记在时间轴上同步落点，标记行支持跳转、改名和删除。文件删除等业务确认成功后再退回列表并移除条目。 |
| 字幕高亮、跟随、说话人与长文本 | 新旧字幕行用 `120–160 ms` 过渡背景，字号、分行和行高稳定。当前句靠近阅读区边缘才短滚；跨很远时直接定位并短亮。手动浏览立即退出跟随，固定位置提供「恢复跟随」。点字幕定位回放并尊重当前跟随状态。常驻误差提示，标签改名入口按规格待定项处理。 |
| 无字幕、排队、运行、暂停、失败、新结果 | 无字幕显示静态图和开始转写；等待、执行、录音暂停与手动暂停写明原因。已有字幕时，任务状态收成小条，旧字幕可读可听，取消和失败后继续可用。新版本确认发布后按播放时间尽量找回阅读锚点，再短淡换；文字先发布、说话人随后补充时局部更新标签。无语音、旧 TXT、引擎不可用和读文件失败都应有准确反馈。 |
| 搜索输入、清除、最近搜索 | 搜索框承接首页入口，展开后申请焦点和键盘。空查询显示最近搜索及起始提示。点最近项运行同一查询，清除回到空查询。输入去抖期间保持结果区稳定，约 `180 ms` 后仍无结果才显示细加载线。旧结果临时可见时标明「正在更新」并禁用打开，防止与新查询错位。 |
| 搜索结果、空态与定位 | 结果以稳定标识更新，同一命中局部变化。标题、命中片段和可用时间码清楚可读，关键词局部着色。仅已执行且零命中时显示无匹配。点字幕命中保持暂停，播放器与文本一起定位，例如 `05:36`，目标句亮一次；旧 TXT 打开文本页，明确可用信息。返回保留查询与滚动锚点。 |

### 转写、设置、模型和导出

| 页面与组件 | 动作、状态与落点 |
| --- | --- |
| 任务队列、队首、状态和跳转 | 划分当前任务、等待项、近期结果。队首有固定位置，录音暂停和手动暂停明确分开，进度停在上次实际值。完成时进度收成勾并移入近期结果，失败或取消在本行留重试，重试确认后从队尾出现。从详情进入滚到对应任务并短亮一次。空队列仍可进入批量转写，启动或存储失败提供原位消息。 |
| 等待项拖动与批量转写 | 专用拖柄抓住后抬升约 `4 dp`，跟随触点，越过邻项中心时邻项让位，靠边自动滚动。松手用任务 token 核对并保存；失效、取消或保存失败时回归有效顺序。当前任务不可拖，另有上移／下移。批量候选页沿用复选控件、全选、清空和固定底栏，提交反馈实际入队数量，空态说明条件。 |
| 设置与开关 | 导出和离线模型入口沿用公共行反馈。自动转写、VAD、说话人开关用原生拇指运动和短着色，说明和行高稳定。错误靠近对应设置，保存失败恢复实际值；当前模型更新只作用于模型行。 |
| 模型目录、详情与操作 | 模型色块和图标展开成详情头部，当前模型有明确标记，参数、体积、许可稳定可读。下载按钮原位切成字节进度和取消；传输到 `100%` 后显示仍在校验，通过后才显示可使用。失败与重试占同一区域。切换成功后将当前标记移到实际所选模型，删除确认交代释放空间及切回 Base 的后果，活跃任务限制放在删除入口旁。 |
| 导出多选、格式、缺项和系统接续 | 首屏固定底栏高度，选择计数原位变化。整行切换 M4A／TXT／SRT，统一复选语义，底部汇总格式。计划生成和打包显示对应等待状态；缺项逐条列出，仍有文件可导时保留操作。系统分享或保存取消后回到预备结果，保存成功和失败各有反馈。分享状态说明已交给系统选择器，最终接收结果由接收应用决定。 |

### 首个动效原型的关键帧

| 阶段 | 形态与可验证事件 |
| --- | --- |
| 按住录音卡 | 首帧给按压反馈，约 `80 ms` 到目标压缩。垂直滑动接管时复位。松手发起录音操作。 |
| 麦克风启动 | 在原位等待权限或队列释放。一旦会话确认，约 `360 ms` 将麦克风图形与卡面轮廓交给实时主体，其余内容随之显现。 |
| 录音暂停及继续 | 约 `240 ms` 形变，真实波形与计时按状态锁定。快速再次点按从当前形态翻转目标。 |
| 保存 | 「正在保存」就地占位。收到存储成功后轮廓收成文件标记，腰部位置向新录音行落位，列表依真实插入调整。缺少可见来源或目标时短淡换加成功提示。 |

波形定位的验证例子。播放 `40:00` 的录音，拖到有效宽度的 `75%`，预览应即时显示 `30:00`。计算可用 `round(clamp(x / width, 0, 1) × durationMillis)`。期间仅更新预览，松手提交一次 `seek(1_800_000)`，取消则回到真实播放位置。

## 实现选型与约束

项目基线声明 Material 3 `1.5.0`、Graphics Shapes `1.1.0`，本地缓存的 Compose BOM `2026.02.01` 将 Animation 映射为 `1.10.4`。导入新 API 前以应用实际解析版本为准。[版本目录](../gradle/libs.versions.toml) · [应用依赖](../app/build.gradle.kts) · [Compose Animation 版本说明](https://developer.android.com/jetpack/androidx/releases/compose-animation)

| 技术 | 使用判断 |
| --- | --- |
| Compose 原生动画 | **首选。** `Animatable.snapTo` 驱动触点，`spring` 接手回位。`stiffness` 调节回弹速度，`dampingRatio` 调节回弹幅度。`updateTransition` 协调轮廓、颜色与透明度，`tween` 控制确定时长的着色或淡换。`MotionScheme.expressive()` 继续给 Material 控件提供基础手感。 [动画参数](https://developer.android.com/develop/ui/compose/animation/customize) · [手势动画](https://developer.android.com/develop/ui/compose/animation/advanced) |
| Graphics Shapes + Canvas | **录音主形变首选。** `RoundedPolygon` 与 `Morph` 用 `0–1` 插值轮廓，`Canvas` 绘制真实波形、播放头、标记和遮罩。`drawWithCache` 复用路径输入与静态绘制对象，高频位置在绘制层读取。复杂静态美术沿用交付素材。 [Compose 形状](https://developer.android.com/develop/ui/compose/graphics/draw/shapes) · [绘制性能](https://developer.android.com/develop/ui/compose/animation/quick-guide#optimize-animation-performance) |
| 页面、Pager 与列表 | `AnimatedContent` 承接现有路由；`SharedTransitionLayout` 配合 `sharedBounds` 连接不同尺寸的容器，`sharedElement` 连接同一图标。系统支持时 `PredictiveBackHandler` 驱动返回进度。Pager 偏移驱动标签底板。稳定键配合 `animateItem()` 负责真实增删和重排。 [共享元素](https://developer.android.com/develop/ui/compose/animation/shared-elements) · [预测返回](https://developer.android.com/guide/navigation/custom-back/support-animations) · [Pager](https://developer.android.com/develop/ui/compose/layouts/pager) · [列表动画](https://developer.android.com/develop/ui/compose/lists#item-animations) |
| Reorderable | 可试用其拖柄和边缘滚动来减少等待项拖拽工作。仅为 UI 临时顺序服务，任务身份、队首保护和最终持久化交回项目队列。试验先检查当前依赖兼容和取消回位。 [Reorderable](https://github.com/Calvin-LL/Reorderable) |
| Lottie、Rive、MotionLayout | Lottie 适合预制的一次性插画，可受外部进度驱动。Rive 适合设计工具制作的状态机插画。MotionLayout 适合多组布局约束联动，Compose 接口为实验性。首批交互原型使用已有 Compose 栈，确认有独立插画制作或多约束联动需求后再评估。ImageGen 可探索录音主体和空态的视觉参考，最终可跟手控制的形状在代码绘制或矢量资源中定义。 [Lottie Compose](https://github.com/airbnb/lottie/blob/master/android-compose.md) · [Rive Android](https://rive.app/docs/runtimes/android/android) · [MotionLayout](https://developer.android.com/reference/kotlin/androidx/constraintlayout/compose/MotionLayout.composable) |

### 跨页面状态约定

- 录音会话 ID、录音 ID、任务 token、标记 ID 和字幕段标识用于承接动画、稳定列表及恢复锚点。共享转场只在两个端点有效时启用。进退场同时组成两页时，录音、播放、加载或导航副作用由实际活跃页面或上层状态持有。
- 音频数据、波形准备、真实播放位置、手势预览位置和选中页的状态各自清晰。播放头可在两次真实进度之间做小范围视觉插值，遇到 seek、暂停、结束或倍速改变时重置。真实时间轴仍用于定位、标记及字幕跟随。
- 队列 FIFO、录音抢占及恢复队首的规则沿用原逻辑。进度、排序、模型切换、字幕发布和保存成功以各自业务确认值为准。动画被取消时，已成功的业务操作仍需反映在界面。
- 在高帧率交互中把位置、透明度、波形等高频状态尽量留在 `graphicsLayer` 或绘制阶段。布局变形限制在局部。后台、离屏及稳定暂停页结束装饰动画和帧循环。空闲和等待状态提供真实文案。

## 验收路线

1. **先验收三个核心手感。** 录音卡打开并收回、40 分钟录音拖到 `30:00`、等待任务拖起及落位。先走成功、取消、快速反转，再统一回弹幅度或时长。
2. **再验收长录音回听与恢复。** 暂停继续、保存反馈、标签切换、搜索字幕定位、播放与标记联动。检查手动字幕浏览、失败保留旧字幕，以及系统分享返回后的选择恢复。
3. **核对真实队列与错误。** A 转写、B 等待、C 新录音。确认资源抢占、队首保持、录音期间不再执行推理、保存后的追加顺序。核查拖动冲突、模型校验失败、缺字幕导出等场景。
4. **无障碍与性能。** 用系统动画缩放 `0`、TalkBack、较大字号验收触控与语义。真机记录转写进行时的滚动、拖动和波形定位，比较改动前后的帧耗。可使用 Animation Preview 检查支持的过渡曲线、模拟器录屏检查手势，以及真机 Macrobenchmark 或帧追踪测量 `FrameTimingMetric`。 [动画预览](https://developer.android.com/develop/ui/compose/tooling/animation-preview) · [动画时长缩放](https://developer.android.com/reference/kotlin/androidx/compose/ui/MotionDurationScale) · [帧耗指标](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-metrics)

## UI 实施任务

按可独立验收的功能规划。较长的任务可沿设计小节分段实施，整项通过验收后再标记完成。估时包含定向核对，首次构建、真实模型下载、长录音和完整推理的自然等待另计。编号用于引用，执行顺序以任务列出的前置依赖为准。

共 25 项，主线与验收 22 项，需确认范围的任务 3 项。主线总估时约 19 小时，可选范围约 2 小时。

首版先验收三个结果。完成录音跟手与形变（04）、长录音波形拖动（09）、等待任务的拖起与可靠落位（16）；按相应任务页补齐前置。

### 公共交互与导航

- [x] [01_shared-motion-controls](ui-tasks/01_shared-motion-controls.md) · 公共动效参数、按压与选择控件 · 65 分钟
- [ ] [02_sheets-and-status-feedback](ui-tasks/02_sheets-and-status-feedback.md) · 底部弹层、等待、结果与错误反馈 · 40 分钟
- [ ] [03_navigation-motion](ui-tasks/03_navigation-motion.md) · 主导航、页面切换与预测返回 · 80 分钟

### 录音和录音库

- [ ] [04_recording-entry-morph](ui-tasks/04_recording-entry-morph.md) · 录音主形态、首页跟手与进入实时页 · 85 分钟
- [ ] [05_live-recording-interactions](ui-tasks/05_live-recording-interactions.md) · 实时录音、暂停续接与首页快捷操作 · 75 分钟
- [ ] [06_recording-library-navigation](ui-tasks/06_recording-library-navigation.md) · 录音库分类、列表与卡片进详情 · 50 分钟
- [ ] [07_recording-save-and-return](ui-tasks/07_recording-save-and-return.md) · 结束保存与新录音落点 · 30 分钟

### 回放、详情、字幕与搜索

- [ ] [08_playback-tabs-and-controls](ui-tasks/08_playback-tabs-and-controls.md) · 音频／文本标签与共用播放器按感 · 45 分钟
- [ ] [09_waveform-seek-and-markers](ui-tasks/09_waveform-seek-and-markers.md) · 回放波形、拖动预览与时间刻度 · 55 分钟
- [ ] [10_detail-actions-and-rename](ui-tasks/10_detail-actions-and-rename.md) · 详情操作弹层与统一重命名 · 40 分钟
- [ ] [11_bookmark-feedback-and-navigation](ui-tasks/11_bookmark-feedback-and-navigation.md) · 录音与回放时间标记 · 40 分钟
- [ ] [12_subtitle-following](ui-tasks/12_subtitle-following.md) · 字幕高亮与手动浏览 · 30 分钟
- [ ] [13_transcript-processing-and-replacement](ui-tasks/13_transcript-processing-and-replacement.md) · 转写状态、旧字幕保护与版本衔接 · 55 分钟
- [ ] [14_global-search-experience](ui-tasks/14_global-search-experience.md) · 全库搜索、结果与字幕定位 · 70 分钟

### 转写队列

- [ ] [15_transcription-queue-overview](ui-tasks/15_transcription-queue-overview.md) · 转写任务布局、状态与行操作 · 50 分钟
- [ ] [16_transcription-queue-reordering](ui-tasks/16_transcription-queue-reordering.md) · 等待任务拖拽、校验与持久化 · 55 分钟
- [ ] [17_batch-transcription](ui-tasks/17_batch-transcription.md) · 批量转写选择与入队确认 · 20 分钟

### 设置、模型与导出

- [ ] [18_settings-interactions](ui-tasks/18_settings-interactions.md) · 设置入口和转写开关反馈 · 20 分钟
- [ ] [19_offline-model-management](ui-tasks/19_offline-model-management.md) · 模型目录、下载校验、切换与删除 · 75 分钟
- [ ] [20_recording-export-workflow](ui-tasks/20_recording-export-workflow.md) · 录音选择、格式、缺项及系统导出 · 70 分钟

### 整体验收

- [ ] [21_workflow-acceptance](ui-tasks/21_workflow-acceptance.md) · 录音、回听、转写及导出的端到端验收 · 60 分钟
- [ ] [22_accessibility-and-frame-timing](ui-tasks/22_accessibility-and-frame-timing.md) · 减少动态效果、无障碍与真机帧耗验收 · 30 分钟

### 实施范围待确认

- [ ] [23_recording-category-management](ui-tasks/23_recording-category-management.md) · 分类管理、菜单移动与可选拖放 · 80 分钟
- [ ] [24_speaker-naming-and-review](ui-tasks/24_speaker-naming-and-review.md) · 说话人改名和新结果姓名核对 · 25 分钟
- [ ] [25_time-marker-undo](ui-tasks/25_time-marker-undo.md) · 时间标记删除后的撤销 · 20 分钟
