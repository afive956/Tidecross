# OPLink-Bridge

面向 ColorOS 17 / Android 17 的实验性 LSPosed 模块原型（应用桌面名称 **OPLink-Bridge**，包名 `org.oppobridge.diagnostic`）：连接 OPPO 健康与 Apple Watch，并对 OPPO 互联的 iPhone 通知本地白名单做可选放行。

> **状态：v0.7.1-alpha，测试版本。** `v0.*` 仅用于测试；完成后续功能与回归后正式版才使用 `v1.0.0`。非 OPPO、Apple、小米官方项目，与任何厂商无关联或背书。未复制或分发 MiLink Bridge、OPPO、Apple 的源码、APK 或资源。本项目以 **GPL-3.0-only** 发布，详见仓库根目录 `LICENSE`。

## 已实现并在实机验证的能力

| 能力 | 依赖 | 实机结果 |
|---|---|---|
| Apple Watch 连接守护 | LSPosed 作用域 `com.heytap.health` | 真实断线后等待 5 秒，调用 OPPO 健康自己的原生 PantaConnect 入口；亮屏和 `Dozing` 锁屏后台均恢复成功 |
| iPhone → OPPO 通知放行 | `com.oplus.linker`；界面实验开关 | 对一个原被 OPPO 应用白名单拒绝的 Duolingo ANCS 通知，强制本地两处判断后由 OPPO 原生通知栏实际显示 |
| OPPO → iPhone 通知放行 | `com.oplus.linker`；界面实验开关 | 对本机 `com.android.shell` 自生成通知，强制本地总/应用判断后，OPPO 的 `IPhoneAgent` 发给 iPhone、iPhone 请求图标，用户确认 iPhone 实际显示 |

需求与测试来自 ColorOS `17.0.2.301(CN01)`、OPPO 健康 `6.13.3_cca23a1_261221`、OPPO 互联（`com.oplus.linker`）`17.25.6`。其他版本可能变更类名/方法签名，需要重新映射；miss 会安全跳过，不会假装成功。

## v0.6 管理界面

原生 Android 界面，无第三方 UI 依赖，申请权限为零。桌面名 **OPLink-Bridge**；跟随系统深浅色，四个底部导航页面：

- **概览**：Apple Watch 连接大状态卡、入站/出站放行状态、守护统计（原生重连/成功恢复/检测断开）、最近动态。
- **手表**：自动重连开关、原生重试策略（首轮 5 秒；退避 15/30/60/120/300 秒；最多 8 次；44 秒请求/46.5 秒判定）、守护事件历史。
- **通知**：入站/出站实验开关、当前放行与绕过累计、互斥警告、最近通知事件。只记录时间、应用标识和判定结果，不保存通知标题/正文/验证码。
- **设置**：数据统计、清空历史（带确认对话框）、模块/作用域/版本信息、关于与限制说明。

界面通过进程内 Provider 每约 1 秒读取快照，连接状态或事件变化时自动刷新；配置开关立即可用。历史与统计持久化，最多保留最近 120 条事件。累计原生重试按增量累计，OPPO 健康进程重载后不会倒退。Provider 写状态/配置只接受 OPPO 健康或 OPPO 互联 UID，改设置/清历史只接受本应用 UID。

原型的去重/安全收尾：相同通知元数据在 1.5 秒内重复上报只记一次；实验关闭时不写原生拦截历史；出站实验**永不强制 OPPO 互联自身或本诊断应用的内部通知**，降低回环风险。

## v0.7 按应用名单与双向并行实验

- 通知页的入站/出站各自新增 **“仅放行选定应用”** 模式（`inbound_allowlist_only` / `outbound_allowlist_only`）。关闭时保留原来的全应用实验；开启时只有名单内的 Bundle ID / 包名会被强制放行，空白名单不会强制任何应用，但原生已经允许的通知仍按原生行为展示。
- 被通知历史观察到的应用会列在对应方向的策略卡内，可直接勾选加入/移出名单（`inbound_allow` / `outbound_allow`，仅本应用 UID 可写）。未观察到事件但已保存的名单项在清空历史后仍可取消。名单持久化，`reset_history` 不清名单。
- 在原生总开关被本模块打开、但某应用不在选择性名单内时，应用层 Hook 会把结果重新关回，避免强制总开关把未选应用顺带放开；日志明确区分 `experiment / only / listed / masterForced / result`。
- **高级实验“允许双向同时运行”**（`allow_bidirectional`，默认关闭）：关闭时两方向仍自动互斥；开启后允许两者同时 `true`。出站永不强制 OPPO 互联自身内部通知，所以 OPPO 展示的入站通知不会被再次外发。
- 真机实测（OPPO Find X10 Pro Max / v0.7.0-alpha 逻辑 + v0.7.1 UI）：
  - 出站空名单：shell 本机通知 `outbound_blocked`，allowed/forced 不加；勾选 shell 后同包 `outbound_forced` 加 1，期间抖音通知仍 blocked。
  - 入站空名单：iPhone 的 `com.qiyi.iphone`、`com.tencent.workbuddy.app` 被记录 blocked，未增加放行次数；勾选 WorkBuddy 后，下一次 iPhone 通知 `inbound_forced` 且用户确认 OPPO 只展示一次。
  - 双向同时开启（各用名单）：本机 WorkBuddy 通知在出站侧 blocked；随后 iPhone WorkBuddy 通知在入站侧 forced 并展示；OPPO 自身的 `com.oplus.linker` 出站回调 `self=true result=false`，15 秒观察没有继续发往 iPhone，也没有后续入站/出站事件形成循环。用户确认测试通知在 iPhone 仅显示一份。

## 工作方式

### 1. Apple Watch 连接守护

只在 `com.heytap.health:transport` 进程中工作。观察到 OPPO 的 Apple Watch 回调后维护状态并写给应用显示：

- `com.heytap.health.linkage.watch.m#onPeerConnected/onPeerDisconnected`
- `com.heytap.health.oaf.impl.h#onConnectionInitiated/onConnectionSuccess/onConnectionFailure`
- `com.heytap.health.oaf.impl.i#f(Node, boolean, String)` 是 OPPO 自己发起 PantaConnect `DeviceType.APPLE_WATCH + ConnectionType.GATT` 的入口；`g`、`b`、`d`、`e` 用于诊断/状态参照。
- 发生断线后首轮等 **5 秒**；若尚未恢复才调用 OPPO 原生 `i.f(node, false, "OppoWatchBridge guard retry N")`。重试退避为 15、30、60、120、300 秒，最多 8 次；连线成功后计数清零。`bond reject` / `bond timeout` 不自动重试。
- 守护不切蓝牙、不强停 OPPO 健康、不清数据、不调用 Root、不重启设备；OPPO 健康进程退出后守护也停止。`BleRelayMain` 那种小米 iPhone 唤醒实现没有被移植。

### 2. iPhone → OPPO（ANCS）

`com.oplus.linker` 的 `IPhoneConnectionManager` 收到 iPhone ANCS 通知后：

1. `SettingsUtils.getNotificationEnable(Context)` 检查总开关；
2. `IPhoneNotificationManager.showAncsNotification` 内的 `getIosAppNotifyEnable(Context, appId)` 检查应用开关。

实验开关 `notification_unlock` 打开时，只将这两处本地判断返回 true；后续仍调用 OPPO 原生的 `showAncsNotification`，由其解析/展示与映射应用图标、名称。不会凭空制造 iPhone 数据；关闭开关时保持原行为。

### 3. OPPO → iPhone

`IosNotificationListenerService.onNotificationPosted` 发往 iPhone 前检查：

1. `IphoneRemotePhase2Helper.getEffectiveNotificationEnable(Context)`；
2. `NotificationFromRemoteRepository.isAppEnabled(Context, pkg)`（本机 63 项候选包中实机仅 6 项启用）。

实验开关 `outbound_unlock` 打开时只将这两处本地判断返回 true，然后交回 OPPO 原生监听器、媒体/进度/摘要等过滤和 `IPhoneAgent`。不会直接创建系统通知或绕过 iPhone/云端拒绝。为避免反馈环，OPPO 互联自身和本应用内部通知始终不强制送出。**两个通知实验目前互斥**，开启一个会自动关闭另一个；实现完整回环标记前不要绕过该限制。

## 安装与使用

环境：已 Root（KernelSU/Magisk）、支持 libxposed API 101 的 LSPosed；本项目实测 LSPosed 2.2.3 / API 102。APK 自身没有申请网络、蓝牙、存储、通知或 Root 权限，Root 仅由 LSPosed 环境提供。

1. 安装构建后的 APK。
2. LSPosed 启用 **OPLink-Bridge**。
3. 作用域勾选 **OPPO 健康 `com.heytap.health`** 与 **OPPO 互联 `com.oplus.linker`**。
4. 重载目标进程（仅重启目标应用或按需重启系统；没有刷机、改分区或修改厂商 APK）。
5. 打开 **OPLink-Bridge** 应用，在四个页面查看连接状态、历史与控制三个开关：自动重连（默认开）、iPhone→OPPO 通知放行（实验）、OPPO→iPhone 通知放行（实验，与入站互斥）。
6. 取消 Apple Watch 配对、关闭自动重连或撤销作用域即可停用对应功能。

`BridgeProvider`（authority `org.oppobridge.watchbridge.bridge`）为跨 UID 状态/配置提供最小接口：读配置/写状态只接受 OPPO 健康或 OPPO 互联 UID，读界面快照/改设置/清历史只接受本应用 UID，其余 CRUD 不支持；不存储通知正文。历史为 SharedPreferences 内的有界 JSON 元数据。

## 构建

需要 JDK 17、Android SDK Platform 34、Build-Tools 34.0.0、Python 3，以及网络（首次获取唯一编译期依赖）。构建脚本直接调用 `javac → aapt2 → d8 → zip → zipalign → apksigner v3`，不依赖 Gradle。

```powershell
$env:JAVA_HOME = 'C:\path\to\jdk-17'
$env:ANDROID_HOME = 'C:\path\to\android-sdk'
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\app\build.ps1
```

首次构建从 Maven Central 下载 `io.github.libxposed:api:101.0.1` 的 AAR（SHA-256 `31ef4bd9d8e783354c0706ec29e5bd421011e73d20dbb01e08e9cf2658ba6047`），只提取 `classes.jar` 作为 compileOnly，不打入 APK。`app/libs/`、`app/build/`、`app/dist/`、`app/keys/` 与日志已由 `.gitignore` 排除。脚本生成的是本地测试密钥；生产分发应使用维护者自己的受保护发布密钥。发布产物应在 Release/SHA-256 清单中单独给出。

## 已知边界

- 仅是对上述实际版本的互操作实现；类名、系统设置、进程布局或厂商策略变化可能导致失效，需重新分析实际 APK。
- 连接守护只处理 OPPO 上层断连后的原生回连，不是射频/蓝牙防断链，不保证所有失败模式恢复；传输层失败、重试耗尽、OPPO 健康进程被杀、蓝牙关闭等未完全覆盖。
- 通知实验只改变本机布尔判断。媒体、进度、group summary、未接/重复来电、部分短信等原生过滤仍存在；iPhone 未发送 ANCS、连接中断、远端版本/权限/服务策略不满足时仍可能不展示。
- 默认仍保持两方向互斥；只有显式开启高级双向实验才允许同时运行。这次回环验证覆盖了 shell 与 WorkBuddy 的受控普通通知、OPPO 互联 17.25.6 与当前 iPhone；不保证所有应用/远端版本/通话或富媒体通知都没有自然回显，仍建议观察使用。已有**元数据级**历史、短窗口去重与按应用强制放行名单；仍没有完整通知内容历史、自定义图标包或按应用的原生白名单替换。
- 没有实现也不声称支持原 MiLink Bridge 的通话录音、HFP 对话接续、短信、拨号器、折叠屏等小米专属能力；这些需要针对 ColorOS 组件重新评估。
- 没有对用户设备进行动态测试之外的恶意软件/安全认证；使用 Root、LSPosed 与实验 Hook 有系统稳定性风险，请自行备份并仅在备用环境尝试。

## 来源与许可

- 本项目为独立重写：代码由本次项目新写，仅参考公开行为与互操作接口；分析过程中查看过 QinWuse/MiLinkBridge 的行为和说明，因此它不是法律意义上的隔离 clean-room 项目。原 MiLink Bridge 为 All Rights Reserved；本仓库不包含其源码或资源。
- OPPO / Apple / Xiaomi / LSPosed / libxposed 等名称或商标归各自权利人；本项目非官方，不包含任何厂商 APK、反编译代码或用户数据。
- 本项目自有代码采用 **GNU General Public License v3.0 only（GPL-3.0-only）**，完整条款见 `LICENSE`。该许可仅覆盖本项目作者有权许可的原创部分，不覆盖任何厂商闭源软件、第三方商标或原 MiLink Bridge 的代码/资源。
