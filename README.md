# 汐渡 Tidecross

原名 **OPLink-Bridge**。面向 ColorOS 17 / Android 17 的独立 LSPosed 实验应用，包名仍为 `org.oppobridge.diagnostic`：守护 OPPO 健康与 Apple Watch 的连接，对 OPPO 互联的 iPhone 通知本地判断做可控放行，并用自主绘制的「汐光玻璃」界面管理状态、名单与历史。

> **当前状态：v0.13.0-alpha，测试版本。** 桌面名 **汐渡**，英文字标 **TIDECROSS**。v0.9 打通了 **Android 原生 Live Updates → ColorOS 17 流体云**；v0.10 接入真实 Apple Watch 自动恢复状态；v0.12 新增默认关闭的入站通知内容本地归档并移除无用通话界面/电话状态权限；v0.13 增加仅在 OPPO→iPhone 通知实验放行回调匹配时保存的出站正文归档。用户已确认将 v1.0 范围收窄到当前测试机型和已验证版本；自定义图标包、富媒体/回复/来电扩展、多版本多机型与锁屏/AOD 等推迟到 v1.0 之后，但仍需正式签名和核心回归后才使用 `v1.0.0`。完整进度见 [`ROADMAP.md`](ROADMAP.md)。本项目与 OPPO、Apple、小米及 LSPosed 官方均无关联，也未复制或分发 MiLink Bridge 或任何厂商的源码、APK、资源。自有代码以 **GPL-3.0-only** 发布，详见根目录 `LICENSE`。

## 当前能力

| 能力 | 依赖 | 验证结果 |
|---|---|---|
| Apple Watch 连接守护 | LSPosed 作用域 `com.heytap.health` | 真实断线后等待 5 秒，再调用 OPPO 健康自己的 PantaConnect 重连入口；亮屏与 `Dozing` 锁屏后台都曾恢复成功 |
| iPhone → OPPO 通知放行 | `com.oplus.linker`；界面实验开关 | 对原被 OPPO 拒绝的 ANCS 应用，强制本地两处判断后由 OPPO 原生通知栏实际显示 |
| OPPO → iPhone 通知放行 | `com.oplus.linker`；界面实验开关 | 本机受控通知经 OPPO `IPhoneAgent` 送达；用户确认 iPhone 实际显示 |
| 四页管理界面 | 原生 Android Views，无第三方 UI 库 | 概览、手表、通知、设置；系统深浅色与历史持久化 |
| 按应用强制名单、受控双向并行 | v0.7 逻辑 | 空名单不误放行，勾选后只放行目标；双向同时开启时受控样本无回环 |
| 汐渡 / Tidecross 品牌与汐光玻璃 | v0.8 平台图形，无 OPPO 非公开 API | 真机浅色 / 深色外观、启动图标、悬浮底栏与滚动实时磨砂 |
| Android 原生实时通知 | Android 16 QPR1+/17 的公共 Live Updates API；无 OPPO 私有 SDK | **v0.9 真机已验证**：用户点按的 60 秒探测被系统设为 `PROMOTED_ONGOING`，退到后台后 ColorOS 状态栏出现「汐渡图标 + 探测中」流体云胶囊 |
| 自动恢复实况（真实 Apple Watch） | 仅真实守护上报；v0.10 默认关闭的用户开关 | 已自然断连触发：实际 8803 通知 `channel=tidecross_watch_recovery`、`flags=ONGOING_EVENT / ONLY_ALERT_ONCE / PROMOTED_ONGOING`，恢复 CONNECTED 后自动撤回；已连接时不发布/不占用胶囊 |
| 普通通知对照 | Android 标准状态通知 | 与实时通知同一应用、同一用户；仅 `ONLY_ALERT_ONCE` / `AUTO_CANCEL`，不请求提升、无胶囊；用于排除「只是普通通知加样式」的误判 |
| 通知内容历史 · 入站（实验） | 应用内 `NotificationListenerService`；系统通知使用权需用户显式授予；默认关闭 | **v0.12.1 真机验证**：默认关闭且监听授权后不写入；开启前有二次确认，取消保持关闭；本地标记测试通知验证遮蔽与清空；收尾已关闭、清空并撤销监听 |
| 通知内容历史 · 出站（实验） | 仅在出站通知实验开启、归档开启且通知监听已授权时，匹配已加载 Hook 的 OPPO 放行回调 | **v0.13 真机验证**：用合成 shell 通知验证 `source=out`、`masked=true`、验证码遮蔽；仅保存匹配到的合成记录；测试后已清空并恢复入站开/出站关 |

实测环境：ColorOS `17.0.2.301(CN01)`、Android 17、OPPO 健康 `6.13.3_cca23a1_261221`、OPPO 互联 `17.25.6`、LSPosed 2.2.3。其他版本可能改变私有方法签名或界面资格策略，需要重新核对；Hook miss 会安全跳过，不会假装成功。

## v0.12–v0.13 通知内容历史（实验 opt-in）

- **默认关闭、显式开启**：通知页「通知内容历史 · 实验」卡默认不收集任何标题或正文。用户必须先授予系统通知使用权，再打开「保存入站通知标题与正文」；未授权时点按开关只会打开系统通知使用权设置。归档 OPPO 互联展示的 iPhone 入站通知，以及出站通知实验放行回调匹配到的本机通知。
- **本地最小化**：只保存时间、标题、正文、是否遮蔽与来源标记；标题最多 160 字符、正文最多 1000 字符，最多 80 条，超过 7 天自动清除。仅写入应用私有偏好，不上传、不导出、非默认开启；不会把原始通知、extras 或正文写入日志。关闭开关后立即停止新增，清空按钮只清除内容归档，不影响元数据事件、统计、名单或系统通知。
- **预先遮蔽**：手机号、身份证号、16–19 位卡号样式会被替换为 `••••••`；当文案含验证码/校验码/OTP 等提示时，4–8 位数字也会先被替换，随后才截断。不能保证识别所有敏感信息，因此仍建议只在需要时开启并定期清空。
- **真机验证**：仅用本应用生成并带测试标记的本地通知验证。`TideContentArchive` 验证默认关闭时即使通知监听已授权也不会写入；开启后测试通知「您的验证码是 654321…」被存为「您的验证码是 ••••••…」，标记 `masked=true`，界面显示 1/80；点击清空并确认后归档为 0 条；未授权时开关保持关闭。主机 JVM 的 9 条遮蔽/截断断言通过。测试收尾为归档关闭、通知监听未授权、无测试通知残留；未真实等待 7 天或用 80 条以上实际内容压测。
- **v0.12.1 加固**：打开开关前弹出二次确认，取消后偏好仍为关闭；过期记录在读取、UI 每秒轮询和监听服务连接时会被清理，不再依赖下一条通知触发；`发送本地测试` 在不可用时视觉降权。v0.12.1 真机验证了取消保持关闭、确认后立即关闭且归档 0 条；7 天过期清理未做实际时间等待测试。
- **v0.13 出站匹配**：只有当出站通知实验开启、归档开关开启且通知监听已授权时，`TideContentListenerService` 才会把本地通知作为候选；约 1.6 秒后按同一包名、精确的「本机通知 → iPhone：<包名>」标签、短时间窗口和 `outbound_native`/`outbound_forced` 事件匹配已加载 Hook 上报的 OPPO 放行回调，且每个事件最多匹配一条候选，匹配后才遮蔽并以 `source=out` 保存。仅本地通知、被拦截出站或未开启出站实验的原生出站不会被保存；不保证 iPhone 实际展示。
- **v0.13 真机验证**：临时开启出站实验、关闭入站实验、授予通知监听并开启归档；发送带测试标记的合成 shell 通知，归档只出现一条 `source=out` 的测试记录，正文「您的验证码是 654321…」保存为「您的验证码是 ••••••…」，`masked=true`。第一次 shell 参数被空格拆分只保存了截断测试文本，已立即清空，不作为通过证据。测试后已清空归档、关闭归档、撤销通知监听，并恢复入站实验开启、出站实验关闭。

## v0.10 真实 Apple Watch 恢复实况（opt-in）

- **目标与默认值**：把 v0.9 的手动能力探测接到真实守护状态。开关「自动恢复时显示原生实况」**默认关闭**，由用户主动开启；保存在本应用私有配置中。已连接、待机、普通通知不会发实时通知。未为演示制造假断连，也没有修改 WatchGuard/Linker 的布尔判断逻辑。
- **触发条件（纯策略 `RecoveryLivePolicy`）**：仅在先前已连接（`last_connected_at>0`）、自动重连仍开、状态为 `DISCONNECTED` 且未耗尽 8 次重试或 `CONNECTING` 进行中时；初始配对、UNKNOWN、用户关闭自动重连、配对拒绝、重试耗尽均不发布。若真实恢复期间用户关掉本开关或自动重连，立即撤回；恢复 `CONNECTED` 时清除本轮并撤回。
- **通知**：新增应用进程内 `WatchLiveNotifier`（不是服务、不常驻）。ID 8803、channel `tidecross_watch_recovery`（IMPORTANCE_LOW）；同样是原生 `ProgressStyle` 不确定进度 + 汐渡追踪图标 + `setRequestPromotedOngoing(true)`、`ongoing=true`、`category=progress`；`shortCriticalText=恢复中`，正文仅来自真实状态与次数（如「等待 OPPO 原生重连 · 已尝试 x / 8 次」或「OPPO 原生重连进行中」），不含手表标识、节点、蓝牙地址、通知正文。每次真实 `report_state` 心跳最多约每 10 秒续期一次，45 秒无心跳时由系统超时清除，避免进程死后残留。
- **尊重划掉**：使用非导出的 `WatchLiveDismissReceiver`（deleteIntent）记录当前恢复会话。用户划掉/移出实时实况后，同一轮真实恢复不重复弹出；需要恢复结束、用户重新开关或下一次真实断连才开启新会话。应用自己的取消会先清会话 ID，故不会被误判成用户划掉。
- **真机自然事件证据**：设备时钟 18:01:51 一次**自然发生**的断连被 OPPO 健康回调上报为 `DISCONNECTED / peer_disconnected:errorCode=258`，当时 `watch_live_enabled=true, attempts=0`；只读观察读到 `watch_live_session=1` 且 `cmd notification list` 出现汐渡 ID **8803**。18:01:55 回到 `CONNECTED`，会话清零、ID 8803 已不在活跃列表。系统归档的实际记录为 `pkg=org.oppobridge.diagnostic id=8803 channel=tidecross_watch_recovery flags=ONGOING_EVENT|ONLY_ALERT_ONCE|PROMOTED_ONGOING category=progress`。随后 18:03:53 又发生一次自然断连，OPPO 未自行恢复，真实守护依次进入重试 1…6（18:03:58、18:04:57、18:06:11、18:07:56、18:10:40、18:16:25；前五次后均再次报告 `DISCONNECTED`），**18:16:39 真正恢复为 `CONNECTED`**，全场约 12 分 46 秒；`watch_live_session=2` 始终未 dismissed，8803 活跃并经真实心跳续期，恢复后 session 清零、8803 与胶囊自动消失。应用退到桌面后的真实截图可见顶部居中黑色胶囊「汐渡波浪图标 + 恢复中」；通知栏真实卡片显示「Apple Watch 正在恢复连接 / OPPO 原生重连进行中 · 已尝试 4 / 8 次 / 汐渡 · Apple Watch 守护」，`cmd notification get` 的独立系统记录为 `PROMOTED_ONGOING`、`category=progress`、`importance=2`、`timeout=PT45S`、`android.template=Notification$ProgressStyle`、`android.shortCriticalText=恢复中`。这是由真实守护回调驱动的原生实况，不是手动探测，也不是合成图。
- **与手动探测隔离**：通知页继续保留 v0.9 的 60 秒手动探测（ID 8802）和普通通知对照（ID 8801）；自动恢复使用独立 ID 8803。开启自动开关但已连接时，观察期间 0 个 8803 活跃、会话为空；真实断连才出现，恢复后消失。真实断连没有人为制造：用户设备期间自然发生的 `DISCONNECTED` 是触发源。
- **验证范围**：两次真实断连覆盖了快速自恢复的自动发布/撤回，以及长时多轮 `CONNECTING↔DISCONNECTED` 期间的正文更新、持续显示与心跳续期。仍未观察到的路径：用户主动划掉后的同轮抑制、真正耗尽 8 次的最终撤回、锁屏/AOD、进程被杀/冻结与其他机型，不把未触发部分写成已实测；自动实况的最终观察状态详见交付报告。

## v0.9 原生 Live Updates：流体云路线更正与实测

**路线更正。** v0.8 只核查了 OPPO 的 Seedling / 泛在服务私有链路，因此把「需要商务资格」写成了唯一路径，这个结论不完整。Android 16+ 还提供面向普通应用的公开 Live Updates / promoted ongoing 通知接口；在 ColorOS 17 上，这条公共路线确实可以进入流体云。v0.9 的目标就是把这条路线做成可重复、可读回真实状态的实验。

- **官方条件**：[Android Live Updates 文档](https://developer.android.com/develop/ui/views/notifications/live-update)要求声明非运行时权限 `android.permission.POST_PROMOTED_NOTIFICATIONS`，通知为 `ongoing`、有 `contentTitle`、无自定义 RemoteViews / 非小组摘要 / 非 colorized，渠道不低于 `IMPORTANCE_MIN`，样式为标准/BigText/Call/ProgressStyle，并通过 `setRequestPromotedOngoing(true)`（或 `EXTRA_REQUEST_PROMOTED_ONGOING`）请求提升。可通过 `NotificationManager.canPostPromotedNotifications()` 查询当前资格，`Notification.hasPromotableCharacteristics()` 检查结构，系统置位的 `Notification.FLAG_PROMOTED_ONGOING` 可作为真实结果。
- **本机不用商务资格，但需要一个应用级系统开关。** v0.9 安装包声明 `POST_PROMOTED_NOTIFICATIONS` 后，安装权限为 granted，但 ColorOS 17 仍把该应用的 `流体云显示实时活动` 默认为关；此时 `canPostPromotedNotifications()` 返回 false。界面提供「打开系统通知 / 实时活动设置」按钮进入 ColorOS 的设置页。用户为汐渡打开 `流体云显示实时活动` 后，`cmd appops get` 的 UID 模式为 `allow`、`canPostPromotedNotifications()` 为 true，随后探测立即被系统提升。同页的 `置顶通知` 开关保持关闭，没有使用 Root、LSPosed 改系统配置、签名级权限、白名单或私有 SystemUI 类。
- **实现**：新增 `NativeLiveNotifications.java`。主程序仍用 API 34 SDK 构建；从 API 36 + 方法存在性开始做运行时门控，通过反射调用 API 36/36.1/37 才有的方法，旧系统会禁用按钮并说明原因，不会崩溃或伪报。探测渠道 `tidecross_live_update_probe`、通知 ID 8802、importance LOW；`ProgressStyle` 为不确定进度并带汐渡追踪图标，`shortCriticalText=探测中`，`category=progress`，`ongoing=true`，`setRequestPromotedOngoing(true)`，`setTimeoutAfter(60000)`。只允许用户点按后发一次 60 秒临时探测，不启动前台服务、不常驻、不反复提醒。
- **真机证据（ColorOS 17.0.2.301 / Android 17 / API 37）**：触发后约 0.9 秒，应用内从平台查询到 `canPostPromotedNotifications=true`、`hasPromotableCharacteristics=true` 与已置位的 `FLAG_PROMOTED_ONGOING`。`dumpsys notification --noredact` 的 8802 记录显示 `importance=2`、`channel=tidecross_live_update_probe`、`flags=ONGOING_EVENT|ONLY_ALERT_ONCE|PROMOTED_ONGOING`、`category=progress`、`android.requestPromotedOngoing=true`、`android.shortCriticalText=探测中`。通知栏中它位于顶部，呈默认展开的深色进度卡片和波浪追踪图标。
- **前台与后台**：本机前台时应用卡片显示「系统已提升」；退到桌面后约 0.75 秒和随后约 1.8 秒两次真实截图均在屏幕顶部中央出现黑色胶囊：左侧汐渡小图标，右侧「探测中」。约 60 秒超时后胶囊消失、通知列表不再有 8802；点应用内「撤回原生实时通知」也会立即取消。前台未显示胶囊并不等于没提升，系统选择在应用离开前台后露出状态栏胶囊。
- **普通通知对照（关键反证）**：在 `canPostPromotedNotifications=true`、流体云开关已经允许之后，再发同一应用的普通 status 通知（ID 8801）。系统记录只有 `ONLY_ALERT_ONCE|AUTO_CANCEL`、`category=status`、`importance=3`，无 `ongoing`/`PROMOTED_ONGOING`。前台与后台的状态栏只出现普通汐渡应用图标，顶部中央没有胶囊；普通通知仍不会仅因权限允许或退到后台就自动变流体云。
- **价值与边界**：这条公开路线解决的是「应用有可提升的实时活动时，怎样合规进入 Android 原生状态栏胶囊 / ColorOS 流体云」，不需要先签 OPPO 泛在服务商务合同。它仍不是任意通知都能变卡：必须满足结构条件、由用户开启该应用的系统开关，最终是否呈现、怎样呈现由 ColorOS 决定；本机实测不能保证所有 ColorOS 版本/主题都相同。v0.9 是**用户主动发起的能力探测**，还没有自动绑定「Apple Watch 正在恢复连接」等真实长期活动，也没有做成常驻服务。后者是下一步目标，仍保持 `v0.*`。

## v0.8 汐光玻璃与「汐渡」品牌

- 桌面名称改为 **汐渡**，界面展示中文主字标与 `TIDECROSS` 英文副字标；**包名和诊断签名保持不变**，因此可覆盖安装 v0.7.x 并保留配置、统计、名单。
- 新增原创应用图标、通知小图标、状态徽标、四色段线图标与渐变状态主卡；整体为海青色、冰蓝与淡紫、暖橙的流体环境光，自动跟随系统浅色 / 深色。
- 四张卡片从纯色平面改为半透明玻璃边缘、顶部高光、细描边与圆角；状态主卡有叠加的潮汐曲线。由系统栏真透明、非直角的手势区布局统一承载。
- **底栏是实时合成的悬浮玻璃，不是固定贴图。** 它覆盖在滚动内容之上；每次滚动或界面更新时，把底栏背后那一条真实的环境光与滚动内容直接重绘到低分辨率样本（宽高各约 1/5），做三次可分离盒式模糊，再把该样本作为底栏玻璃的实时底图。因此滚过的标题、分隔线、卡片颜色会以柔化的明暗/色彩变化透出来。列表底部保留额外内边距，最后一项可以完整滚到玻璃上方。
- 这里使用的是应用内 Canvas/位图实时合成，不是屏幕截图、PixelCopy 或云服务；也不是对 OPPO 非公开玻璃类的调用。它在普通 Android API 上可构建，HDR、极低端 GPU、长时间高强度滑动的功耗尚未做完整评估。

### 和 OPPO 原生材质 / 流体云的关系

- 本机 `com.android.systemui` 内确实存在 `FluidGlassTileDrawable` 一类「FluidGlass」控件；`com.oplus.uxdesign` 也包含 COUI 材质效果。但本轮只读核查看到前者位于 SystemUI 内部，后者不是可供第三方普通应用 `uses-library` 的共享库，且相关 API 不是公开 SDK。因此没有把内部类名包装成「已接入 OPPO 原生液态玻璃 API」。
- 本应用实际使用的是 Android 平台公开能力：`RenderEffect` 做环境光图层的 GPU 模糊，透明系统栏与 `WindowManager` 的跨窗口背景模糊（设备支持时）让本应用窗口背后虚化，以及完全自写的 Canvas 玻璃表面与实时底栏合成。
- OPPO 的 `SeedlingSupportSDK` / 泛在服务是**另一条**需要商务资格、AppID 和模板下发的私有接入路线；本应用仍未接入它，也不使用它的内部类。但 v0.8 当时把它当成通往流体云的唯一路线，遗漏了 v0.9 验证成功的 Android 公共 Live Updates 路线。
- 本机只读查看确认过 SystemUI 的 `liveAlertShowFlag` / `fluid_seeding_notification` 旧私有链路中当时没有汐渡；v0.9 也没有改这些系统值、伪造包名或伪装成已获批服务。真正起作用的只有公共权限、原生通知结构和用户打开的「流体云显示实时活动」开关。
- v0.8 的旧普通通知探测（ID 8801）在 v0.9 保留并改名为「普通通知对照」，现在会显示真实活跃/撤回状态和撤回按钮。它仍然只是普通通知；是否成为 Live Update 只看系统的 `PROMOTED_ONGOING` 标志与真实界面，不靠文案宣称。

## v0.6–v0.7 管理能力（继续保留）

### 四页界面

- **概览**：Apple Watch 渐变状态卡、双方向桥接摘要、原生重连 / 成功恢复 / 检测断开统计、守护摘要、最近动态。
- **手表**：自动重连、恢复策略（首轮 5 秒；退避 15/30/60/120/300 秒；最多 8 次；原生请求 44 秒 / 守护 46.5 秒判定）、统计与事件历史。
- **通知**：入站/出站实验、高级双向并行许可、互斥警告、累计放行/绕过、按方向的选择性应用名单、事件历史、Android Live Updates 原生探测与普通通知对照。
- **设置**：事件与累计统计、带确认框的清空、应用版本/包名/作用域/界面说明、打开 OPPO 健康、关于与限制。

界面通过带 UID 校验的进程内 Provider 每秒读快照；配置、事件或连接状态变化时重建当前页。事件最多 120 条，只存时间、应用标识、判定结果，**不保存通知标题、正文或验证码**。相同元数据 1.5 秒内重复上报只记一次。清空统计/历史不改变功能开关、名单或系统设置。

### 通知实验的安全规则

- `notification_unlock` / `outbound_unlock` 默认关闭；开启一个会关闭另一个，除非显式打开高级 `allow_bidirectional`。高级双向并行只验证了受控普通通知、当前 OPPO 互联与当前 iPhone，不覆盖所有富媒体、来电、回复或云端策略，仍建议只在测试时使用。
- `inbound_allowlist_only` / `outbound_allowlist_only` 开启后，只强制放行 `inbound_allow` / `outbound_allow` 中的 Bundle ID 或包名；空名单不强制任何应用，OPPO 原生已允许的通知仍按原生展示。关闭 only 时的勾选只预存。
- 被历史观察到的应用才出现在选择列表；已保存但暂无近期事件的项仍可取消。清空历史不会清名单。
- 出站实验永远不强制 `com.oplus.linker` 或本应用自身内部通知；这是 OPPO 展示入站通知后不再次外发的回环保护，不依赖名单模式。
- 名单、模式、开关仅本应用 UID 可写；OPPO 健康 / OPPO 互联钩子只读所需配置并上报最小元数据，Provider 写状态接口只接受两个目标 UID。

### 已做的真机验证

- 出站空名单：`com.android.shell` 为 blocked，allowed/forced 不增加；勾选后同包 forced，同时真实抖音通知仍 blocked。
- 入站空名单：iPhone 的 iQiyi、WorkBuddy 通知 blocked，未误展示；勾选 WorkBuddy 后下次 forced，用户确认 OPPO 只显示一次。
- 双向同时开启且各有名单：本地 shell 测试通知送达 iPhone 一份；入站 WorkBuddy 展示后的 OPPO 自身出站回调为 `self=true result=false`，15 秒观察无后续级联、无重复。
- Apple Watch 守护：亮屏断线与 `Dozing` 锁屏后均曾由守护调用原生入口恢复；未宣称覆盖重试耗尽、进程被杀、蓝牙关闭等所有情况。

## 安装与构建

实测环境为已 Root（KernelSU/Magisk）且安装支持 libxposed API 101 的 LSPosed；项目实测 LSPosed 2.2.3 / API 102。**请勿为此项目硬重启手机；临时 Root 或模块环境的重启策略由使用者自行确认。**

APK 只声明 `POST_NOTIFICATIONS`（仅在用户点击通知实验按钮时请求）与 `POST_PROMOTED_NOTIFICATIONS`（Android 16 QPR1+/17 的普通安装权限，用户仍可在 ColorOS 应用设置中开启或关闭「流体云显示实时活动」）。此外包含一个导出为 false 的 `NotificationListenerService`，由系统以 `BIND_NOTIFICATION_LISTENER_SERVICE` 绑定；只有用户在系统设置中授予通知使用权并打开内容归档开关后才会保存入站内容。不申请网络、蓝牙、存储、短信、通讯录、电话状态或 Root 权限，不含常驻前台服务。安装后 LSPosed 中启用应用（桌面名 **汐渡**），作用域为：

- `com.heytap.health`（OPPO 健康）
- `com.oplus.linker`（OPPO 互联）

随后让目标进程重新加载模块（只重载受影响的应用进程即可）。之前的授权、名单与功能开关会随包名保留。默认安全配置为自动重连开、入站实验开、出站实验关、双向并行关；按需在界面调整。

构建需要 JDK 17、Android SDK Platform 34、Build-Tools 34.0.0、Python 3。首次构建从 Maven Central 下载唯一的编译期依赖 `io.github.libxposed:api:101.0.1` AAR（SHA-256 `31ef4bd9d8e783354c0706ec29e5bd421011e73d20dbb01e08e9cf2658ba6047`），只提取 `classes.jar` 作 compileOnly，不打入 APK。脚本直接调用 `aapt2 compile/link → javac → d8 → 打包 → zipalign → apksigner v3`，不需要 Gradle。

```powershell
$env:JAVA_HOME = 'C:\path\to\jdk-17'
$env:ANDROID_HOME = 'C:\path\to\android-sdk'
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\app\build.ps1
```

产物为 `app/dist/Tidecross-v0.13.0-alpha.apk`。构建仍只需要 JDK 17、Android SDK Platform 34 与 Build-Tools 34.0.0；API 36.1/37 的 Live Updates 方法由运行时反射调用并有版本门控，不需要下载新平台才能编译。`app/libs/`、`app/build/`、`app/dist/`、`app/keys/` 与日志被 `.gitignore` 排除。仓库只含自写源码、资源和文档；公开构建使用本地开发测试密钥，分发时请自行以受保护的发布密钥签署并公布校验值。

## 已知边界

- 通知实验只改变 OPPO 本机布尔判断，不改变媒体/进度/摘要/未接来电等原生过滤，不保证 iPhone 未发 ANCS、连接中断或云端拒绝时能展示。
- 内容归档覆盖 OPPO 互联展示的 iPhone 入站通知标题/正文，以及出站通知实验放行回调匹配到的本机通知；未开启出站实验的原生出站、所有富媒体/回复/来电、iPhone 实际展示保证和自定义图标包、原生白名单整表替换未覆盖，见 [`ROADMAP.md`](ROADMAP.md)。脱敏为有限规则，不保证识别全部敏感信息；过期清理虽已加入读取/轮询/监听路径，但未实际等待 7 天验证。用户已确认图标包、富媒体/回复/来电扩展、多版本多机型、主题/锁屏/AOD 与长期稳定性推迟到 v1.0 之后。
- OPPO 原生支持的短信双向流转、iPhone 来电接听与原生录音不属于汐渡功能，v0.12 已移除相关界面和电话状态权限；OPPO 来电流转到 iPhone 当前不可用，汐渡不提供相关按钮或承诺。v0.9 公共 Live Updates、v0.10 自动恢复实况与元数据历史保持不变。
- 汐光玻璃为自绘材质；底栏模糊是应用内实时采样重绘，不是 OPPO 私有的玻璃 API，也未对所有主题、动态壁纸、旋转与外屏做回归。
- 仅针对上述实际版本完成验证；未做安全性认证。Root、LSPosed 与实验 Hook 存在系统稳定性风险，请先备份并仅在备用环境尝试。

## 来源与许可

本项目是参考公开行为与互操作接口的独立重写；核查阶段查看过 QinWuse/MiLinkBridge 的行为/说明，因此不是法律意义上的隔离 clean-room 项目。原 MiLink Bridge 为 All Rights Reserved；本仓库不包含其代码或资源。OPPO、Apple、Xiaomi、LSPosed、libxposed 等名称或商标归各自权利人所有。自有代码以 **GNU General Public License v3.0 only（GPL-3.0-only）** 发布，完整条款见 `LICENSE`。

OPPO 公开文档参考：[SeedlingSupportSDK 接入指南](https://open.oppomobile.com/documentation/page/info?id=12719)、[流体云模板](https://open.oppomobile.com/documentation/page/info?id=12658)、[服务接入指南](https://open.oppomobile.com/documentation/page/info?id=13572)。
