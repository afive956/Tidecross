# 汐渡 Tidecross

原名 **OPLink-Bridge**。面向 ColorOS 17 / Android 17 的独立 LSPosed 实验应用，包名仍为 `org.oppobridge.diagnostic`：守护 OPPO 健康与 Apple Watch 的连接，对 OPPO 互联的 iPhone 通知本地判断做可控放行，并用自主绘制的「汐光玻璃」界面管理状态、名单与历史。

> **当前状态：v0.8.0-alpha，测试版本。** 桌面名 **汐渡**，英文字标 **TIDECROSS**。`v0.*` 只用于测试；只有完成后续功能和回归后才使用 `v1.0.0`。本项目与 OPPO、Apple、小米及 LSPosed 官方均无关联，也未复制或分发 MiLink Bridge 或任何厂商的源码、APK、资源。自有代码以 **GPL-3.0-only** 发布，详见根目录 `LICENSE`。

## 当前能力

| 能力 | 依赖 | 验证结果 |
|---|---|---|
| Apple Watch 连接守护 | LSPosed 作用域 `com.heytap.health` | 真实断线后等待 5 秒，再调用 OPPO 健康自己的 PantaConnect 重连入口；亮屏与 `Dozing` 锁屏后台都曾恢复成功 |
| iPhone → OPPO 通知放行 | `com.oplus.linker`；界面实验开关 | 对原被 OPPO 拒绝的 ANCS 应用，强制本地两处判断后由 OPPO 原生通知栏实际显示 |
| OPPO → iPhone 通知放行 | `com.oplus.linker`；界面实验开关 | 本机受控通知经 OPPO `IPhoneAgent` 送达；用户确认 iPhone 实际显示 |
| 四页管理界面 | 原生 Android Views，无第三方 UI 库 | 概览、手表、通知、设置；系统深浅色与历史持久化 |
| 按应用强制名单、受控双向并行 | v0.7 逻辑 | 空名单不误放行，勾选后只放行目标；双向同时开启时受控样本无回环 |
| 汐渡 / Tidecross 品牌与汐光玻璃 | v0.8 平台图形，无 OPPO 非公开 API | 真机浅色 / 深色外观、启动图标、悬浮底栏与滚动实时磨砂 |
| 本应用通知实验室 | Android 标准通知 | 用户明确点击后才请求通知权限并发送临时普通通知；未显示为流体云 |

实测环境：ColorOS `17.0.2.301(CN01)`、Android 17、OPPO 健康 `6.13.3_cca23a1_261221`、OPPO 互联 `17.25.6`、LSPosed 2.2.3。其他版本可能改变私有方法签名或界面资格策略，需要重新核对；Hook miss 会安全跳过，不会假装成功。

## v0.8 汐光玻璃与「汐渡」品牌

- 桌面名称改为 **汐渡**，界面展示中文主字标与 `TIDECROSS` 英文副字标；**包名和诊断签名保持不变**，因此可覆盖安装 v0.7.x 并保留配置、统计、名单。
- 新增原创应用图标、通知小图标、状态徽标、四色段线图标与渐变状态主卡；整体为海青色、冰蓝与淡紫、暖橙的流体环境光，自动跟随系统浅色 / 深色。
- 四张卡片从纯色平面改为半透明玻璃边缘、顶部高光、细描边与圆角；状态主卡有叠加的潮汐曲线。由系统栏真透明、非直角的手势区布局统一承载。
- **底栏是实时合成的悬浮玻璃，不是固定贴图。** 它覆盖在滚动内容之上；每次滚动或界面更新时，把底栏背后那一条真实的环境光与滚动内容直接重绘到低分辨率样本（宽高各约 1/5），做三次可分离盒式模糊，再把该样本作为底栏玻璃的实时底图。因此滚过的标题、分隔线、卡片颜色会以柔化的明暗/色彩变化透出来。列表底部保留额外内边距，最后一项可以完整滚到玻璃上方。
- 这里使用的是应用内 Canvas/位图实时合成，不是屏幕截图、PixelCopy 或云服务；也不是对 OPPO 非公开玻璃类的调用。它在普通 Android API 上可构建，HDR、极低端 GPU、长时间高强度滑动的功耗尚未做完整评估。

### 和 OPPO 原生材质 / 流体云的关系

- 本机 `com.android.systemui` 内确实存在 `FluidGlassTileDrawable` 一类「FluidGlass」控件；`com.oplus.uxdesign` 也包含 COUI 材质效果。但本轮只读核查看到前者位于 SystemUI 内部，后者不是可供第三方普通应用 `uses-library` 的共享库，且相关 API 不是公开 SDK。因此没有把内部类名包装成「已接入 OPPO 原生液态玻璃 API」。
- 本应用实际使用的是 Android 平台公开能力：`RenderEffect` 做环境光图层的 GPU 模糊，透明系统栏与 `WindowManager` 的跨窗口背景模糊（设备支持时）让本应用窗口背后虚化，以及完全自写的 Canvas 玻璃表面与实时底栏合成。
- **流体云（ColorOS 内部称泛在卡片 / Seedling）是另一条需要授权的服务链路，不是普通 `NotificationManager.notify` 的另一个样式。** OPPO 的 `SeedlingSupportSDK` 文档将泛在卡片/流体云作为面向第三方、须联系 OPPO 申请泛在服务的 SDK；接入前要确认服务形态、开发者 ID、应用 AppID、企业认证等，卡片模板由 OPPO 平台下发。没有资格的应用不能仅靠本地 APK 取得系统胶囊、实况通知入口。
- 本机只读查看确认：系统实况通知由 SystemUI 的插件返回 `liveAlertShowFlag`，另有按包/服务 ID/通知 ID 的 `fluid_seeding_notification` 映射。观察时该映射只有系统分享与录屏条目，不包含本应用；本应用也没有 OPPO 开发者账号、AppID、下发模板或签名级服务。
- 通知页新增 **实况通知资格** 卡片，明确显示「未接入系统流体云」。它只提供用户主动点击的普通通知探测（标准通知 ID 8801，2 分钟自动撤回），不伪造实况卡片、不注入系统配置，也不宣称普通通知会被提升为流体云。
- 真机结果：用户允许通知后，本应用发出的标准通知出现在普通通知栏 / 状态栏小图标；应用在前台以及退出到桌面后台后均没有胶囊或流体云，用户也确认未看到流体云。后台只是实况信息的展示时机之一，不是触发创建的条件；要获得真正的流体云，仍需走 OPPO 的泛在服务/实况模板资格与下发流程。

## v0.6–v0.7 管理能力（继续保留）

### 四页界面

- **概览**：Apple Watch 渐变状态卡、双方向桥接摘要、原生重连 / 成功恢复 / 检测断开统计、守护摘要、最近动态。
- **手表**：自动重连、恢复策略（首轮 5 秒；退避 15/30/60/120/300 秒；最多 8 次；原生请求 44 秒 / 守护 46.5 秒判定）、统计与事件历史。
- **通知**：入站/出站实验、高级双向并行许可、互斥警告、累计放行/绕过、按方向的选择性应用名单、事件历史、实况通知资格与本应用通知实验室。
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

APK 只声明 Android 13+ 的 `POST_NOTIFICATIONS` 权限，且仅在用户点击「发送本应用普通测试通知」时请求；不申请网络、蓝牙、存储或 Root 权限，不含常驻前台服务。安装后 LSPosed 中启用应用（桌面名 **汐渡**），作用域为：

- `com.heytap.health`（OPPO 健康）
- `com.oplus.linker`（OPPO 互联）

随后让目标进程重新加载模块（只重载受影响的应用进程即可）。之前的授权、名单与功能开关会随包名保留。默认安全配置为自动重连开、入站实验开、出站实验关、双向并行关；按需在界面调整。

构建需要 JDK 17、Android SDK Platform 34、Build-Tools 34.0.0、Python 3。首次构建从 Maven Central 下载唯一的编译期依赖 `io.github.libxposed:api:101.0.1` AAR（SHA-256 `31ef4bd9d8e783354c0706ec29e5bd421011e73d20dbb01e08e9cf2658ba6047`），只提取 `classes.jar` 作 compileOnly，不打入 APK。脚本直接调用 `aapt2 compile/link → javac → d8 → 打包 → zipalign → apksigner v3`，不需要 Gradle。

```powershell
$env:JAVA_HOME = 'C:\path\to\jdk-17'
$env:ANDROID_HOME = 'C:\path\to\android-sdk'
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\app\build.ps1
```

产物为 `app/dist/Tidecross-v0.8.0-alpha.apk`。`app/libs/`、`app/build/`、`app/dist/`、`app/keys/` 与日志被 `.gitignore` 排除。仓库只含自写源码、资源和文档；公开构建使用本地开发测试密钥，分发时请自行以受保护的发布密钥签署并公布校验值。

## 已知边界

- 通知实验只改变 OPPO 本机布尔判断，不改变媒体/进度/摘要/未接来电等原生过滤，不保证 iPhone 未发 ANCS、连接中断或云端拒绝时能展示；不做完整通知正文历史、自定义图标包、原生白名单整表替换。
- 未实现或声称支持 MiLink Bridge 的 HFP 录音/续接、短信、拨号器、折叠屏等小米专属能力。
- 流体云官方接入仍受 OPPO 服务资格、模板与版本策略约束；本仓库没有申请到该资格，也没有伪造系统实况通知。
- 汐光玻璃为自绘材质；底栏模糊是应用内实时采样重绘，不是 OPPO 私有的玻璃 API，也未对所有主题、动态壁纸、旋转与外屏做回归。
- 仅针对上述实际版本完成验证；未做安全性认证。Root、LSPosed 与实验 Hook 存在系统稳定性风险，请先备份并仅在备用环境尝试。

## 来源与许可

本项目是参考公开行为与互操作接口的独立重写；核查阶段查看过 QinWuse/MiLinkBridge 的行为/说明，因此不是法律意义上的隔离 clean-room 项目。原 MiLink Bridge 为 All Rights Reserved；本仓库不包含其代码或资源。OPPO、Apple、Xiaomi、LSPosed、libxposed 等名称或商标归各自权利人所有。自有代码以 **GNU General Public License v3.0 only（GPL-3.0-only）** 发布，完整条款见 `LICENSE`。

OPPO 公开文档参考：[SeedlingSupportSDK 接入指南](https://open.oppomobile.com/documentation/page/info?id=12719)、[流体云模板](https://open.oppomobile.com/documentation/page/info?id=12658)、[服务接入指南](https://open.oppomobile.com/documentation/page/info?id=13572)。
