# 首页 UI Contract v1

数据/动作接口版本仍为 **1**，由 Android 宿主实现，不是 HTTP API。Renderer 1 旧主题继续使用原字段；声明 `layout.visual.v2` 且 `minRendererVersion=2` 的包可以使用下述新增视觉字段。主题只读、不能访问 ViewModel、仓储、网络或文件。本契约与当前 Android 宿主实现对应；主题能力以实际兼容、安全校验和渲染行为为准。

## 1. 宿主与必需组件

| 入口 | 职责 |
|---|---|
| HomeContractAdapter.project | 不可变 HomePresentation/DayHeader/Entry；真实数据及状态由宿主提供，包括日期、本地化显示、同步状态、条目边界 |
| TypedActionDispatcher.dispatch | 扫码、重扫、推送、数据管理、日历、输入/记录、跳日等原生业务动作；Accepted 表示受理，不保证业务成功 |
| ComponentRegistry.render | justdid.topbar、justdid.feed、justdid.composer 各一次；justdid.week 可选一次。原生懒列表、滚动锚点、Launcher、输入草稿、确认及导航不交给主题 |
| HomeScreen | 动态首页桥；Renderer 2 的 HomeVisualStyle 仅控制已定义视觉属性。周视图在真实有日报日期间切换；主题切换不能重置业务状态 |

根布局必须是纵向 match_parent；topbar 第一、composer 最后一项、feed 紧邻 composer 之前。可选 week 仍由宿主实现。顶层静态装饰在 topbar 与 feed 之间，最多两项；Renderer 2 单项固定高度≤144dp、总计≤192dp。根不能通过 padding/margin/item_spacing/内容对齐挤压操作槽。custom 组件本身只允许 type/custom_type/width/height，禁止 visibility；视觉属性只能写入独立 jd_style。

日期动作唯一允许 `{"log_id":"open_day","typed":{"type":"custom"}}`。Renderer 1 限日期标题文字；Renderer 2 可放在 DAY 根容器或真实主日期文本。宿主只响应实际用户点击，自动注入对应真实日期和 key，再校验当前条目；作者不得写 payload、URL、Intent 或任意其他 action。

## 2. 只读字段与可用类型

| Scope | Renderer 1 | Renderer 2 新增 |
|---|---|---|
| Home | jd_home_date、jd_selected_date（ISO日期）；jd_connected、jd_pushing、jd_can_record、jd_can_push、jd_loading、jd_empty（布尔） | jd_light_art_visibility、jd_dark_art_visibility（字符串 visible/gone，仅顶层静态图片） |
| DayHeader | jd_day_date（ISO）、jd_day_title、jd_weekday；jd_is_today、jd_has_report（布尔） | jd_day_number（28）、jd_day_month（12月）、jd_day_month_zh（十二月）、jd_day_short（12.28）、jd_day_short_slash（12/28）、jd_day_relative_weekday（今天 · 周一/昨天 · 周日/历史周X）、jd_day_relative（今天/昨天/空）、jd_weekday_short（一）、jd_weekday_label（周一）、jd_day_detail（今天/昨天显示12月28日 周一，历史仅周一）；jd_day_record_count_label（真实已加载条目数，如3 条记录；未加载为空）、jd_day_empty_text（仅真实今日空态文字）、jd_day_empty_visibility；jd_relative_visibility、jd_today_visibility、jd_history_visibility |
| Entry | jd_entry_time、jd_entry_text、jd_entry_status、jd_entry_source（REPORT/STAGING）；jd_is_continuation（布尔） | jd_entry_sync_label（未同步/已同步/空）；jd_entry_is_first、jd_entry_is_last、jd_entry_is_day_first、jd_entry_is_day_last（布尔）；jd_status_visibility、jd_time_visibility、jd_synced_visibility、jd_day_separator_visibility（同日非末正文可见）；jd_entry_group_time、jd_entry_group_sync_label（真实同组时间和同步来源）、jd_entry_group_footer_visibility、jd_entry_group_pending_visibility、jd_entry_group_synced_visibility（仅真实组末） |

真实正文中的引号、HTML 字符、`@{...}` 均为字面内容。时间/同步标签只在首视觉内容块非空；续块仍保留真实记录内容及来源。纯占位、独立时间头及异常回退由宿主处理。主题不能把只读布尔转换成任意表达式或改变实际记录。

Renderer 2 日期必须显示一次 jd_day_title、jd_day_short、jd_day_short_slash 或 jd_day_number + jd_day_month/jd_day_month_zh。不能隐藏主日期或正文，也不能裁切其容器。跨年日期若模板既无 jd_day_title 也无 jd_day_date，则由宿主添加真实年份标识，同年与已有完整日期不重复显示。v13 按320dp基准视口及原生 Feed/外框边距验证横向固定兄弟、嵌套 padding/margin 与块权重，正文保护空间至少100dp；这不是所有字体倍率与设备的实测保证。Entry 必须一次真实正文与真实时间/状态。旧方式为 jd_entry_time + jd_entry_status 或 jd_entry_sync_label 各一次；Renderer 2 另可选择仅 jd_entry_group_time + jd_entry_group_sync_label 各一次，二者都必须直接绑定 jd_entry_group_footer_visibility，组末由宿主显示。不可混用两种。允许直接引用 `@{字段}`，不允许拼接、变量声明/写入、函数或条件表达式。布尔是宿主投影状态，**不是**可任意写进 text/visibility 的值。

### 可见性白名单（Renderer 2）

| 字段或节点 | 允许的 visibility 直接引用 |
|---|---|
| Entry 时间 | jd_time_visibility |
| Entry jd_entry_status | jd_status_visibility |
| Entry jd_entry_sync_label | jd_time_visibility（推荐，真实首段）或 jd_status_visibility |
| Entry 组末时间与同步标签 | 必须直接 jd_entry_group_footer_visibility（两者同用，不与旧时间/状态混合） |
| Entry 纯装饰 literal text/image | 可另用 jd_entry_group_pending_visibility / jd_entry_group_synced_visibility，仅真实组末+来源控制 |
| Entry 装饰文字/图片/分隔线 | jd_status_visibility、jd_time_visibility、jd_synced_visibility；仅 separator 可另用 jd_day_separator_visibility |
| DayHeader jd_day_empty_text | jd_day_empty_visibility（仅真实今日已加载且无记录，其他时候为空） |
| DayHeader jd_day_record_count_label | 无；宿主仅返回实际已加载记录数量，不可自创统计 |
| DayHeader jd_day_relative | jd_day_record_count_label（真实已加载条目数，如3 条记录；未加载为空）、jd_day_empty_text（仅真实今日空态文字）、jd_day_empty_visibility；jd_relative_visibility、jd_today_visibility、jd_history_visibility |
| DayHeader 星期 | jd_today_visibility 或 jd_history_visibility |
| DayHeader 可选装饰/副标题 | jd_day_record_count_label（真实已加载条目数，如3 条记录；未加载为空）、jd_day_empty_text（仅真实今日空态文字）、jd_day_empty_visibility；jd_relative_visibility、jd_today_visibility、jd_history_visibility |
| Home 顶层静态 image | jd_light_art_visibility 或 jd_dark_art_visibility |

禁止任何容器、操作槽、正文、主日期、真实记录数量或首页真实日期文字的 visibility；不得使用静态 gone/visible 字面、任意布尔、主题自建变量或其他 scope 字段。非空关键正文不受可见性控制。

## 3. 视觉令牌与局部样式

全局 Style 既有字段不变：jd_surface/on_surface、jd_background/on_background、jd_primary/on_primary、jd_secondary/on_secondary、jd_surface_variant/on_surface_variant、jd_outline、jd_status_color、jd_pending，以及 jd_body_font_sp、jd_title_small_sp、jd_label_sp。Renderer 2 字号引用自动继承对应 DTCG 字体族、字重、行高与字距，作者显式合法设置优先；旧 renderer 行为保留。普通页面继承全局语义样式，首页局部视觉不越界修改固定页面或权限确认。

Renderer 2 可在 `home.json` 根的 `jd_style.colors` 声明最多32个 `jd_local_[a-z0-9_]{1,48}` 名称，每色必有 light/dark，不透明 #RRGGBB 或 #FFRRGGBB。仅直接颜色引用；宿主按当前明暗解析。

| Scope | 宿主派生颜色 |
|---|---|
| DAY | jd_day_accent、jd_day_chip_bg、jd_day_chip_bg_end、jd_day_chip_fg；今日/历史分别读取局部 jd_local_day_today/history_bg/fg、可选 _accent、_bg_end，未定义使用语义默认 |
| ENTRY | jd_entry_bubble_bg、jd_entry_bubble_fg；根据真实 STAGING/REPORT 读取 jd_local_entry_pending/synced_bg/fg 或语义默认 |

上述保留的 bg/fg 必须成对，明暗两态对比≥4.5。DAY 的 bg_end 只有相应 bg/fg 齐全才能声明，前景与终点、各渐变区间均需可读。ENTRY 不能引用 DAY 色，反之亦然。

`jd_style` 另可包含 topbar、feed、composer、week 四个有限样式对象。原生组件只能读取白名单颜色、间距、字号、布局枚举、有限描边/圆角、渐变、轨迹及本地装饰素材；不能修改业务文案、操作ID、可见性、启用条件或导航。完整字段与安全数值范围见机器 Schema 的 homeVisualStyleV2、topbarVisualV2/feedVisualV2/composerVisualV2/weekVisualV2。此处的 cut 是宿主支持的固定切角形状，不是 CSS clip-path。顶栏状态色可用 status_foreground、status_dot_color、status_connected_dot_color，状态本身仍由真实连接状态决定。宿主不解析任意 CSS、HTML、JS、SVG、滤镜或自定义执行代码。

Feed 可选 group_content=combine（默认，宿主合并小组）/separate（同分钟各条正文独立气泡，组末footer由宿主计算）；composer.button_icon_style=outline/filled（默认filled），均为原生有限视觉。Feed 还可设置 day_group_radius（0–32dp）及回到今天按钮的 today_button_align（center/end）、today_button_background/foreground/border_color、today_button_radius（0–32）、today_button_border_width（0–4）。按钮出现与实际跳日动作仍由宿主决定，无隐藏配置。ENTRY 分角允许一项受限整数绑定：corners_radius 的 top-left/top-right 仅可引用 jd_entry_day_top_radius，bottom-left/bottom-right 仅可引用 jd_entry_day_bottom_radius；由真实日组首/末条结合 day_group_radius 派生，非首末为0，不能引用任意字号、布尔、变量或表达式。机器 Schema entryCornersV2 描述允许值。实际渲染仍须通过宿主健康校验，不以源码或 Schema 校验代替视觉验收。

Week 原生组件可设置 month_background_asset（签包平面 PNG/WebP 文件名）、month_area_height（48–84dp）、month_alignment（start/center）、show_swipe_hint（布尔）、hint_size（10–16sp）、disabled_date_alpha（45–100 整数百分比）、cell_height（48–72dp）。真实月份标题点击打开日历，上/下周在目标七日区间内自动选择与原选中日对应位置最近的真实有日报日期；无合法目标则提示并保持当前选择，不能伪造选中日期或让无日报历史日可跳转；周视图切换相邻日报的纵向手势位于日报正文区，不在顶部周历；长日报优先由原生列表滚动，只有对应内容边界未能继续滚动的纵向拖动才累计，松手后至多切换一次到更早/较新且真实有记录的日期，未达到阈值、斜滑、取消、惯性或正在加载不跳转。无相邻日报时由宿主显示反馈。滑动提示由宿主真实可达日期及实际手势决定。Feed.entry_rail_end=anchor/bottom 仅控制静态轨道的结束位置。Composer.placeholder_variant=default/today_note，只选择宿主固定真实本地提示“刚刚做了什么？”或“记下今天刚做的事...”，不接收任意可执行或业务文案。

最后一组受限视觉能力是 Feed 的原生外框轮廓：entry_cut_top_right/entry_cut_bottom_left/day_cut_top_right（0–12dp），entry_frame_inset_left（0–24）、entry_frame_gap_bottom（0–16）、entry_frame_border_width（0–3）、entry_frame_border_color；entry_marker_shape=none/diamond、entry_marker_size（4–12）、entry_marker_color、entry_marker_pending_color、entry_marker_outline_color。它仅在宿主绘制外框，真实日期和正文仍是原 DivKit 布局；不是任意 clip-path 或作者绘制代码。

启用 ENTRY 切角时根必须为全宽自适应 container，右上切角要求 top/right padding 各不少于切角值，左下切角要求 bottom/left padding 各不少于切角值。DAY 若启用右上角切角，根需全宽 wrap_content container，root top/right padding 足够；或纵根第一子全宽自适应横向日期条包含完整真实主日期，且该条 top/right padding 足够。diamond 仅宿主真实有时间的非续块显示；entry_rail_offset/anchor 为标记中心，半宽为 marker_size/2，左/上安全余量≥0.5dp，leading inset 至少中心横坐标+半宽+2dp，垂直末端与描边必须落在已知 root 上下 padding+gap 的最小行高内。未启用外框/标记的旧主题不受影响。实际安全校验同时读取 DAY/ENTRY 与 slot 样式，单独 JSON Schema 只限制字段与数值，不代替 Android 跨文件检查。

Renderer 2 的 native 静态素材字段 leading_asset、title_end_asset、month_background_asset 保留原单 basename 字符串；需要不同明暗素材时可使用严格 `{"light":"a.png","dark":"b.png"}`，必须同时声明额外能力 `assets.variant.v1` 与 `layout.visual.v2`、`assets.local.v1`。两个文件都必须是签包 assets/ 下普通平面 PNG/WebP 并通过尺寸、解码与路径安全校验，即使当前仅显示其一。不能留空 dark、添加额外键、使用 URL、路径跳转或条件表达式。宿主按实际明暗选取，旧单字符串主题不变；仍处开发中的 renderer 2 旧候选遇到未知新 capability 会拒绝，新包因此不会被误装到不支持此扩展的旧版本。

## 4. 机器规范及验收边界

[home-ui-contract-v1.schema.json](home-ui-contract-v1.schema.json) 的原 home/dayHeader/entry/style/registeredSlots/dayTemplateTap 仍为 renderer 1；相应 *V2 投影、homeStyleV2/dayStyleV2/entryStyleV2、themeLocalColorsV2、homeVisualStyleV2 是新增声明参考。它不是完整 DivKit 或 .jdtheme 文件 Schema；Android 实际 ThemeLayout、HomeVisualStyle、ThemeRuntimeValidator 仍严格检查签名能力、本地素材路径、必需内容、可见性、实际 Feed 底色及渐变对比度和渲染健康。Schema/CLI或模型解析通过不等于实际视觉、交互或物理手机验收通过。

旧包可以继续装载，缺少可选日报模板时使用固定 legacy-v1 模板，而不是新内置 V1 视觉。新包缺少所需 capability、非法字段、未知动作或不兼容版本均拒绝；运行失败回退到内置默认并保留业务数据。官方分发主题需要正式审核与受控签名；个人本地主题可用新版免签打包流程，在全部完整性、兼容与动态安全校验通过后由用户逐包明确允许未验证来源，主题仍不能执行代码或访问业务数据。详见 [theme-package-safety.md](theme-package-safety.md)。正式开发验收记录独立管理，不构成本契约允许额外能力的依据。
