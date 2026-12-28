# 汐渡 Tidecross

**v1.1.0** · 面向 ColorOS 17 / Android 17 的独立 LSPosed 应用：守护 Apple Watch 连接，管理 OPPO 互联与 iPhone 之间的通知，并提供默认关闭的本地通知内容历史。v1.1.0 新增「运行检查」、OPPO 健康/互联应用信息快捷入口和反馈用环境信息，记录文案也改成更日常的说法。

[English](README.en.md) · [下载 v1.1.0](https://github.com/afive956/Tidecross/releases/tag/v1.1.0)

> 汐渡 Tidecross 与 OPPO、Apple、小米及 LSPosed 官方均无关联。本项目是独立实现，不包含或分发任何厂商的源码、APK 或资源；自有代码以 **GPL-3.0-only** 发布，详见 [`LICENSE`](LICENSE)。

## v1.1.0 功能

| 功能 | 说明 |
|---|---|
| Apple Watch 连接守护 | 监控 `com.heytap.health` 的真实连接状态；等待后调用 OPPO 健康自己的重连入口，最多 8 次，不重启手机、不切蓝牙。 |
| iPhone → OPPO 通知 | 仅调整 OPPO 互联的本地判断，让 OPPO 原生展示被官方应用名单拦截的 ANCS 通知；解析、图标和名称仍由 OPPO 完成。 |
| OPPO → iPhone 通知 | 仅调整 OPPO 互联的本地总开关与应用名单判断，由 OPPO 自己的 iPhone 代理发送；始终排除 OPPO 互联及汐渡自身，避免回环。 |
| Apple Watch 恢复实况 | 用户可开启的原生 Live Updates 进度通知：只在真实断连/自动重连时出现「恢复中」，恢复连接后自动撤回；不需要 OPPO 私有 SDK。 |
| 通知内容历史（本地、默认关闭） | 可选保存 OPPO 互联展示的 iPhone 入站通知，以及出站通知实验放行回调匹配到的本机通知；先遮蔽手机号、证件/卡号样式和验证码数字，再截断保存。最多 80 条、7 天，可关闭和清空。 |
| 按应用控制 | 每个方向可开启「仅放行选定应用」，支持空名单不误放行；记录只保存时间、应用标识、判定结果等元数据，最多 120 条。 |
| 管理界面 | 概览、手表、通知、设置四页；采用自绘「汐光玻璃」、实时取样底栏与新的玻璃层次感应用图标。 |
| 新手与保活教程 | 设置页新增「使用教程」「保活教程」，首次欢迎提醒也可直接打开使用教程；用日常语言说明安装、通知放行、内容历史和后台保活。 |
| 运行检查与反馈信息 | 设置页顶部自动检查手表守护上报、通知权限、恢复提示显示权限和通知内容历史授权，异常时提供对应跳转；另提供 OPPO 健康/互联应用信息快捷入口。环境信息只含版本、状态与开关，不含序列号、账号或通知内容。 |

## 安装与构建

需要已安装并启用的 LSPosed（支持 libxposed API 101）、ColorOS 17 / Android 17。LSPosed 作用域：

- `com.heytap.health`（OPPO 健康）
- `com.oplus.linker`（OPPO 互联）

### 下载成品 APK

v1.1.0 成品 APK 由 **GitHub Releases** 提供，不重复提交到源码树：

- Release 页面：<https://github.com/afive956/Tidecross/releases/tag/v1.1.0>
- 文件：`Tidecross-v1.1.0.apk`
- SHA-256：`ff0827641510f0e3d002cb40d745c4901558d954b1f24c4e21e94d4ef06f0ac6`

发布 APK 使用项目现有签名以保留从早期测试版直接升级；公开源码独立构建的测试证书不同，校验值见 Release 说明。

安装后启用模块；按应用提示授予所需权限。默认安全配置为自动重连开启、入站通知实验开启、出站通知实验关闭、双向并行关闭、通知内容归档关闭。

应用只声明 `POST_NOTIFICATIONS` 与 `POST_PROMOTED_NOTIFICATIONS` 两个 Manifest 权限。通知内容历史使用一个非导出的 `NotificationListenerService`，只有用户在系统设置中授予通知使用权并确认开启后才会工作。应用不申请网络、蓝牙、存储、短信、通讯录、电话状态或 Root 权限，不包含常驻前台服务。

构建需要 JDK 17、Android SDK Platform 34、Build-Tools 34.0.0、Python 3 与编译期依赖 `io.github.libxposed:api:101.0.1`（`classes.jar` 仅编译期使用）。PowerShell：

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\app\build.ps1
```

产物为 `app/dist/Tidecross-v1.1.0.apk`。公开构建使用本地开发密钥；仓库不包含发布签名私钥。

## 新手使用教程

1. **安装准备**：手机已 Root 并启用 LSPosed；安装 APK 后，在 LSPosed 中启用「汐渡」，作用域勾选 **OPPO 健康** 和 **OPPO 互联**（OPPO 互联在部分系统/LSPosed 列表中显示为「设备互联」）。打开一次汐渡，按提示允许通知。修改作用域后，按 LSPosed 的提示让这两个应用重新加载。
2. **守护手表**：进入「手表」页，打开「断线后自动重连」。保持 OPPO 健康与 Apple Watch 正常连接，不要强行停止 OPPO 健康。
3. **让 iPhone 通知显示在 OPPO 上**：进入「通知」页，打开「让 iPhone 通知显示在 OPPO 上」。如果某个 App 仍不显示，先在 iPhone 的 O+ 互联中允许通知，再打开「只放行我勾选的应用」并勾选对应 App。
4. **把 OPPO 通知发到 iPhone**：在「通知」页打开「把本机通知发到 iPhone」。为了避免重复，打开一个方向会自动关闭另一个方向。图片、进度、未接来电等是否发送仍由 OPPO/iPhone 决定。
5. **手表恢复时显示“恢复中”**：在通知页打开「Apple Watch 恢复提示（可选）」。如系统还没有显示权限，按卡片里的按钮打开系统的「流体云显示实时活动」。只有真的断开并自动重连时才显示，连上后自动消失，默认关闭。
6. **保存通知文字（可选）**：在「通知内容历史（可选）」中先授予通知使用权，再打开开关并确认。默认关闭；最多 80 条/7 天；手机号、证件/银行卡号和验证码数字会先遮挡；只保存在本机，可随时关闭或清空。发出的通知只有开启「把本机通知发到 iPhone」并实际允许发送时才保存。
7. **反馈问题**：先在「设置 → 运行检查」确认手表守护上报、通知权限、恢复提示显示权限和通知内容历史是否正常；需要时点「查看环境信息（反馈用）」复制版本与状态。请附上机型和现象；不要公开通知正文、短信或其他隐私信息。

## 保活教程

汐渡自己不需要常驻后台；守护和通知判断运行在 **OPPO 健康**、**OPPO 互联** 中，重点是不要让 ColorOS 清掉或限制这两个应用。可以在汐渡「设置」页点「OPPO 健康应用信息」「OPPO 互联应用信息」直接进入系统应用详情。

1. **不要强行停止**：不要强行停止 OPPO 健康、OPPO 互联，也不要在最近任务中一键清理它们；不要为了刷新模块强行停止目标应用。
2. **允许后台运行**：设置 → 应用 → 应用管理 → 分别找到 OPPO 健康、OPPO 互联（可能显示为「设备互联」）→ 耗电管理/省电管理 → 选择「允许后台活动」，或关闭省电限制。页面里有「自启动」「关联启动」时也请允许。不同 ColorOS 版本名称不同，可在设置顶部搜索「自启动」「省电管理」「后台运行」。
3. **最近任务锁定**：在多任务界面锁定 OPPO 健康、OPPO 互联的卡片（如果系统支持）。
4. **保持 LSPosed 启用**：不要关闭汐渡模块或移除作用域；刚启用或改过作用域时，按 LSPosed 提示让应用重新加载即可。
5. **什么时候检查**：手机重启、更新 OPPO 健康/互联、开启超级省电或清理后台后，如果守护或通知失效，先检查后台权限和 LSPosed 作用域，再打开一次 OPPO 健康。
6. **不要做**：不要把「强行停止」当作修复手段；不要清除 OPPO 健康或 OPPO 互联的数据；不需要为了保活反复重启手机。

## 已验证环境与边界

- **已验证环境**：OPPO Find X10 Pro Max，ColorOS `17.0.2.301(CN01)`，Android 17 / API 37，OPPO 健康 6.13.4，OPPO 互联 17.25.6，LSPosed 2.2.3。v1.1.0 已在真机上完成覆盖升级、运行检查和系统快捷入口验证；其他机型和版本未验证。
- **OPPO 原生已有能力**：双向短信流转、在 OPPO 接听 iPhone 来电、通话录音由 OPPO 提供，不属于汐渡功能；OPPO 手机来电流转到 iPhone 当前不可用，汐渡不提供相关承诺。
- **内容历史**：默认关闭、仅本机，非云同步。遮蔽是有限规则，不能保证识别全部敏感信息；通知内容归档不替代系统通知，出站内容以 OPPO 的放行回调匹配为前提，不保证 iPhone 实际展示；未开启出站实验的原生转发不归档。
- **暂不在 v1.1.0 承诺内**：自定义通知图标包；富媒体、来电、回复/快捷动作的全量支持；更多 OPPO 互联版本、机型、主题/外屏、锁屏/AOD、低端性能与长期稳定性；原生白名单整表替换；折叠屏内屏互通。
- Apple Watch 自动恢复实况默认关闭，系统可能按主题或版本采用不同的 Live Updates 外观；手动取消、耗尽重试、进程被杀等路径未全部覆盖。
- 本项目是系统实验工具，需要 Root 与 LSPosed；使用前请自行备份并确认风险。不能保证所有应用、所有通知类型或未来 OPPO 版本的行为。

## 支持作者

- GitHub：<https://github.com/afive956/Tidecross>
- 如果愿意支持独立开发，可在应用内「设置 → 支持与链接」查看支持作者入口。

## 许可与声明

自有代码以 **GNU General Public License v3.0 only（GPL-3.0-only）** 发布，完整条款见 [`LICENSE`](LICENSE)。原 MiLink Bridge 为 All Rights Reserved；本项目是参考公开行为与互操作接口的独立实现，不包含其代码或资源。OPPO、Apple、Xiaomi、LSPosed、libxposed 等名称或商标归各自权利人所有。

OPPO 公开文档参考：[SeedlingSupportSDK 接入指南](https://open.oppomobile.com/documentation/page/info?id=12719)、[流体云模板](https://open.oppomobile.com/documentation/page/info?id=12658)、[服务接入指南](https://open.oppomobile.com/documentation/page/info?id=13572)。
