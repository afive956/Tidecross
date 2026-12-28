# Tidecross

**v1.2.0** — an independent LSPosed module for ColorOS 17 / Android 17 that guards the Apple Watch connection, manages OPPO Linker ↔ iPhone notifications, offers appearance themes, a notification icon pack and a local-only notification content history, and can automatically reject iPhone spam calls using OPPO Phone's own caller-ID labels and harassment rules.

[简体中文](README.md) · [Download v1.2.0](https://github.com/afive956/Tidecross/releases/tag/v1.2.0)

> Tidecross is not affiliated with OPPO, Apple, Xiaomi or LSPosed. It is an independent implementation; it does not contain or redistribute any vendor source code, APK or resource. Its own code is licensed under **GPL-3.0-only** (see [`LICENSE`](LICENSE)).

## Features in v1.2.0

- **Apple Watch connection guard** — observes real `com.heytap.health` connection callbacks and uses OPPO Health's own reconnect entry after a backoff; no reboot and no Bluetooth toggling.
- **Apple Watch connection Live Update** — optional native Live Updates: shows `已断开` (disconnected) while the watch is disconnected and `恢复中` (recovering) during a reconnect, then withdraws after a real reconnect. Auto-reconnect being off or exhausted still leaves the disconnect state visible. A `关闭自动重连` action can turn off automatic reconnect from the notification. Off by default.
- **Automatic iPhone spam-call rejection (experimental)** — reuses the caller-ID label OPPO Phone already displays and OPPO's native harassment rules. Only iPhone/HFP incoming calls that match enabled system blocking categories are rejected; no separate number database and no upload. Off by default; requires the LSPosed `电话` scope.
- **iPhone → OPPO notifications** — adjusts only local OPPO Linker gates so the native service can display ANCS notifications; parsing, icons and names remain native.
- **OPPO → iPhone notifications** — adjusts only the local master switch and per-app gate; OPPO's own iPhone agent sends the notification. OPPO Linker and Tidecross's own callbacks are always excluded to avoid loops.
- **Optional notification icon pack** — import a ZIP whose image filenames are iPhone application Bundle IDs (for example `com.tencent.xin.png`); PNG/JPG/WebP are supported, and icons stay in private local storage. The pack can be enabled, replaced or cleared. Only the large notification icon is replaced; OPPO Linker must load the new hook for replacement to take effect.
- **Opt-in local notification content history** — off by default. Saves iPhone notifications displayed by OPPO Linker and outbound local notifications only when matched to an allowed OPPO→iPhone experiment callback. Up to 80 entries / 7 days, sensitive fields are masked before truncation, and everything can be cleared. No upload or export.
- **Per-app control and metadata history** — allowlist-only mode per direction; metadata events store only time, app identifier and decision, up to 120 entries.
- **Appearance and UI** — system / light / dark theme, optional reduced-blur power saving, custom “tide glass” surfaces, anti-aliased rounded corners, a live-sampled bottom bar, transparent edge-to-edge system bars that follow the theme, and collapsed long lists on first-level pages.
- **Run check and feedback info** — Settings checks watch-guard reporting, notification permission, Live Updates permission, notification-listener access and system shortcuts; copyable environment info contains only versions, states and switch values — no serial numbers, accounts, notification content or phone numbers.
- **In-app tutorials and support** — Usage and Keep-alive guides in Settings, plus an in-app support entry.

## Install and LSPosed scopes

Use a rooted ColorOS 17 / Android 17 device with LSPosed (libxposed API 101) enabled.

LSPosed scopes:

- `com.heytap.health` (OPPO Health) — watch guard and status reporting
- `com.oplus.linker` (OPPO Linker) — notification gates and the notification icon pack
- `com.android.incallui` (Phone) — **only needed for automatic iPhone spam-call rejection**

If you do not use call protection, the first two scopes are sufficient. After changing scopes, reload the affected apps when LSPosed asks; do not use Force stop as a refresh button.

Safe defaults: automatic reconnect on; both notification directions, simultaneous bidirectional mode, Apple Watch connection Live Update, notification content history and automatic spam-call rejection off. Enable what you need in the app.

The manifest declares only `POST_NOTIFICATIONS` and `POST_PROMOTED_NOTIFICATIONS`. Notification content history additionally needs a user-granted notification-listener access; the icon pack is stored in the app's private files. The app requests no network, Bluetooth, storage, SMS, contacts, call-log, phone-state or root permission and has no persistent foreground service. Call protection runs through LSPosed in the Phone process and reuses the native label that system has already displayed; Tidecross itself is not granted contacts or call-log access.

## Download and checksums

The v1.2.0 APK is provided through **GitHub Releases**, not duplicated in the source tree:

- Release: <https://github.com/afive956/Tidecross/releases/tag/v1.2.0>
- Asset: `Tidecross-v1.2.0.apk` (517,223 bytes)
- `versionCode=29` / `versionName=1.2.0`
- Release APK SHA-256: `6143f37bb7c5808fe1f47e619f94f0454cec5ea817798af0f6b089ef8ad03797`
- Public-source rebuild SHA-256: `bc62d757fd8b84b30c8cfca183a748a32f1615f9d273bd6b89b2cbc2ba823cbe` (signed with the separate local development certificate)

The release APK keeps the project's existing signing key so v1.0.0 / v1.0.1 / v1.1.0 users can upgrade in place. The key is managed locally and is not included in the repository.

## Quick usage guide

1. Enable Tidecross in LSPosed and select **OPPO Health** (`com.heytap.health`) and **OPPO Linker** (`com.oplus.linker`; some systems and LSPosed lists show it as “设备互联”). For automatic iPhone spam-call rejection, also select **Phone** (`com.android.incallui`). Open the app once and allow notifications.
2. Open **Watch** and turn on automatic reconnect. Keep OPPO Health connected to Apple Watch and do not force-stop OPPO Health.
3. Apple Watch connection Live Update is optional and off by default. Allow the system's Live Updates / fluid-cloud setting if the card asks for it.
4. Open **Notifications** and turn on “放行 iPhone 通知” (allow iPhone notifications). If an app is still blocked, allow notifications in iPhone O+ Connect, then enable “只放行我勾选的应用” and tick that app. To send OPPO notifications to iPhone, turn on “放行本机通知到 iPhone”; only one direction can be active at a time to avoid duplicates.
5. **Automatic spam-call rejection** is optional: confirm “自动挂断 iPhone 骚扰来电” under **Settings → iPhone 来电保护**. Enable caller ID and the wanted blocking categories in **Phone → 骚扰拦截**. iPhone calls without a SIM slot use SIM 1's rules. Normal SIM calls are left to OPPO.
6. Notification content history is optional and off by default. Grant notification-listener access, then enable and confirm. Up to 80 entries / 7 days; phone numbers, ID/bank-card numbers and verification digits are masked first; everything stays local and can be cleared.
7. The notification icon pack is optional. Import a ZIP whose images use iPhone Bundle IDs; an import Live Update can be cancelled. Only the large icon is replaced; the status-bar small icon remains OPPO's.
8. If something does not work, open **Settings → Run check** and copy **Environment info** for a report. Never post notification content, phone numbers, SMS or other personal data.

## Keep-alive guide

Tidecross does not need to stay open or run a foreground service. Its logic runs inside OPPO Health and OPPO Linker, and call protection runs inside the system Phone process, so keep the first two apps alive:

1. Never force-stop OPPO Health or OPPO Linker, and do not clear them from Recents.
2. Settings → Apps → App management → OPPO Health / OPPO Linker (shown as “设备互联” on some systems) → Battery/Power management → allow background activity and disable power-saving restrictions. Allow autostart/associated startup if those switches exist. Menu names vary by ColorOS version; search “autostart”, “power management” or “background” in Settings. The app-info links under Tidecross **Settings** open these pages directly.
3. Lock both apps in Recents if your launcher supports it.
4. Keep Tidecross enabled in LSPosed with the required scopes. If you just changed them, reload the affected apps when LSPosed asks; do not use Force stop as a refresh button.
5. After a reboot, an app update, super power saving, or background cleanup, re-check those permissions and open OPPO Health once.
6. Do not clear OPPO Health/OPPO Linker data and do not repeatedly reboot the phone for keep-alive.

## Verification status and limitations

- **Verified environment:** OPPO Find X10 Pro Max (PMX110), ColorOS `17.0.2.301(CN01)`, Android 17 / API 37, OPPO Health `6.13.4_39b2b02_261224`, OPPO Linker `17.25.6`, LSPosed 2.2.3. Phone-related work was checked against InCallUI `17.8.15`, NumberRecognition `17.20.0` and BlackListApp `17.35.0`. Other models and versions are not verified.
- **Verified in v1.2.0 on the device:** in-place upgrade; UI surface fixes; theme switching and reduced blur; status/navigation bar coloring; collapsed lists; Settings and tutorial copy; icon pack import, cancel and clear; call-protection switch and the LSPosed Phone scope; hook loading after the Phone process was reloaded. Both the public-source rebuild and the release APK were built and verified.
- **Still needs real-scenario confirmation:**
  - The notification icon pack's actual large-icon replacement needs OPPO Linker to load the new hook; the process was not force-stopped for a replacement retest before release. The status-bar small icon remains OPPO's.
  - The Apple Watch connection Live Update's `已断开` display and its `关闭自动重连` action passed policy tests but were not captured in a real disconnect window as a final UI verification.
  - The automatic iPhone spam-call rejection hook is loaded, but a real iPhone spam call has not yet exercised the end-to-end rejection. Normal-call behavior should also be observed during use. The mapping is specific to the checked Phone version and may break after system updates.
- **Native OPPO features:** two-way SMS relay, answering iPhone calls on OPPO and native call recording are provided by OPPO and are not Tidecross features. Relaying OPPO phone calls to iPhone is currently unavailable.
- **Content history:** off by default, local-only and not cloud-synced. Masking uses limited rules and cannot guarantee every sensitive value is caught. Outbound content is archived only when the outbound experiment is enabled and an allowed OPPO Linker callback matches; iPhone delivery is not guaranteed. Native outbound notifications without the experiment are not archived.
- **Not promised in this release:** rich media / large content, reply input and quick actions, call-UI expansion; more OPPO models and ColorOS / OPPO Linker / OPPO Health versions; cover screens, lock-screen/AOD behavior, foldable-screen relay; low-end performance and long-term stability; native whitelist table replacement; custom status-bar small icons.
- This is a rooted system experiment; back up first and assess the risks yourself. It cannot guarantee every app, notification type or future ColorOS behavior.

## Build from source

Requires JDK 17, Android SDK Platform 34, Build-Tools 34.0.0, Python 3 and the compile-only `io.github.libxposed:api:101.0.1` dependency. From the repository root run:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\app\build.ps1
```

The artifact is `app/dist/Tidecross-v1.2.0.apk`. Public builds use a local development certificate; no release private key is included.

## Support

- GitHub: <https://github.com/afive956/Tidecross>
- If you would like to support development, see **Settings → Support & Links** in the app.

## License

Own code is released under **GPL-3.0-only**; see [`LICENSE`](LICENSE). OPPO, Apple, Xiaomi, LSPosed and libxposed names or trademarks belong to their respective owners.
