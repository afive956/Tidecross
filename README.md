# 汐渡 Tidecross

**v1.0.0** · 面向 ColorOS 17 / Android 17 的独立 LSPosed 应用：守护 Apple Watch 连接，管理 OPPO 互联与 iPhone 之间的通知，并提供默认关闭的本地通知内容历史。

[English](README.en.md) · [下载 v1.0.0](https://github.com/afive956/Tidecross/releases/tag/v1.0.0)

> 汐渡 Tidecross 与 OPPO、Apple、小米及 LSPosed 官方均无关联。本项目是独立实现，不包含或分发任何厂商的源码、APK 或资源；自有代码以 **GPL-3.0-only** 发布，详见 [`LICENSE`](LICENSE)。

## v1.0.0 功能

| 功能 | 说明 |
|---|---|
| Apple Watch 连接守护 | 监控 `com.heytap.health` 的真实连接状态；等待后调用 OPPO 健康自己的重连入口，最多 8 次，不重启手机、不切蓝牙。 |
| iPhone → OPPO 通知 | 仅调整 OPPO 互联的本地判断，让 OPPO 原生展示被官方应用名单拦截的 ANCS 通知；解析、图标和名称仍由 OPPO 完成。 |
| OPPO → iPhone 通知 | 仅调整 OPPO 互联的本地总开关与应用名单判断，由 OPPO 自己的 iPhone 代理发送；始终排除 OPPO 互联及汐渡自身，避免回环。 |
| Apple Watch 恢复实况 | 用户可开启的原生 Live Updates 进度通知：只在真实断连/自动重连时出现「恢复中」，恢复连接后自动撤回；不需要 OPPO 私有 SDK。 |
| 通知内容历史（本地、默认关闭） | 可选保存 OPPO 互联展示的 iPhone 入站通知，以及出站通知实验放行回调匹配到的本机通知；先遮蔽手机号、证件/卡号样式和验证码数字，再截断保存。最多 80 条、7 天，可关闭和清空。 |
| 按应用控制 | 每个方向可开启「仅放行选定应用」，支持空名单不误放行；记录只保存时间、应用标识、判定结果等元数据，最多 120 条。 |
| 管理界面 | 概览、手表、通知、设置四页；采用自绘「汐光玻璃」、实时取样底栏与新的玻璃层次感应用图标。 |

## 安装与构建

需要已安装并启用的 LSPosed（支持 libxposed API 101）、ColorOS 17 / Android 17。LSPosed 作用域：

- `com.heytap.health`（OPPO 健康）
- `com.oplus.linker`（OPPO 互联）

### 下载成品 APK

v1.0.0 成品 APK 由 **GitHub Releases** 提供，不重复提交到源码树：

- Release 页面：<https://github.com/afive956/Tidecross/releases/tag/v1.0.0>
- 文件：`Tidecross-v1.0.0.apk`
- SHA-256：`7f3b1de667ceb773bfd772870c633711f142c35bcca906761599680868f27825`

发布 APK 使用项目现有签名以保留从早期测试版直接升级；公开源码独立构建的测试证书不同，校验值见 Release 说明。

安装后启用模块；按应用提示授予所需权限。默认安全配置为自动重连开启、入站通知实验开启、出站通知实验关闭、双向并行关闭、通知内容归档关闭。

应用只声明 `POST_NOTIFICATIONS` 与 `POST_PROMOTED_NOTIFICATIONS` 两个 Manifest 权限。通知内容历史使用一个非导出的 `NotificationListenerService`，只有用户在系统设置中授予通知使用权并确认开启后才会工作。应用不申请网络、蓝牙、存储、短信、通讯录、电话状态或 Root 权限，不包含常驻前台服务。

构建需要 JDK 17、Android SDK Platform 34、Build-Tools 34.0.0、Python 3 与编译期依赖 `io.github.libxposed:api:101.0.1`（`classes.jar` 仅编译期使用）。PowerShell：

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\app\build.ps1
```

产物为 `app/dist/Tidecross-v1.0.0.apk`。公开构建使用本地开发密钥；仓库不包含发布签名私钥。

## 已验证环境与边界

- **已验证环境**：OPPO Find X10 Pro Max，ColorOS `17.0.2.301(CN01)`，Android 17 / API 37，OPPO 健康 6.13.3，OPPO 互联 17.25.6，LSPosed 2.2.3。其他机型和版本未在 v1.0.0 中验证。
- **OPPO 原生已有能力**：双向短信流转、在 OPPO 接听 iPhone 来电、通话录音由 OPPO 提供，不属于汐渡功能；OPPO 手机来电流转到 iPhone 当前不可用，汐渡不提供相关承诺。
- **内容历史**：默认关闭、仅本机，非云同步。遮蔽是有限规则，不能保证识别全部敏感信息；通知内容归档不替代系统通知，出站内容以 OPPO 的放行回调匹配为前提，不保证 iPhone 实际展示；未开启出站实验的原生转发不归档。
- **暂不在 v1.0.0 承诺内**：自定义通知图标包；富媒体、来电、回复/快捷动作的全量支持；更多 OPPO 互联版本、机型、主题/外屏、锁屏/AOD、低端性能与长期稳定性；原生白名单整表替换；折叠屏内屏互通。
- Apple Watch 自动恢复实况默认关闭，系统可能按主题或版本采用不同的 Live Updates 外观；手动取消、耗尽重试、进程被杀等路径未全部覆盖。
- 本项目是系统实验工具，需要 Root 与 LSPosed；使用前请自行备份并确认风险。不能保证所有应用、所有通知类型或未来 OPPO 版本的行为。

## 支持作者

- GitHub：<https://github.com/afive956/Tidecross>
- 如果愿意支持独立开发，可在应用内「设置 → 支持与链接」查看支持作者入口。

## 许可与声明

自有代码以 **GNU General Public License v3.0 only（GPL-3.0-only）** 发布，完整条款见 [`LICENSE`](LICENSE)。原 MiLink Bridge 为 All Rights Reserved；本项目是参考公开行为与互操作接口的独立实现，不包含其代码或资源。OPPO、Apple、Xiaomi、LSPosed、libxposed 等名称或商标归各自权利人所有。

OPPO 公开文档参考：[SeedlingSupportSDK 接入指南](https://open.oppomobile.com/documentation/page/info?id=12719)、[流体云模板](https://open.oppomobile.com/documentation/page/info?id=12658)、[服务接入指南](https://open.oppomobile.com/documentation/page/info?id=13572)。
