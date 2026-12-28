# Tidecross

**v1.3.0** — an independent LSPosed module for ColorOS 17 / Android 17 that guards the Apple Watch connection, provides a supplemental iPhone → OPPO per-app notification gate (OPPO → iPhone notifications use OPPO Linker's official settings), shows localized app names, offers appearance themes, a notification icon pack, a local-only notification content history, iPhone connection status and unattended auto-reconnect, an optional Root guard and process-guard heartbeats, and can automatically reject iPhone spam calls using OPPO Phone's own caller-ID labels and harassment rules.

[简体中文](README.md) · [Download v1.3.0](https://github.com/afive956/Tidecross/releases/tag/v1.3.0)

> **Upgrade note:** upgrading from v1.2.7 / v1.2.8 still needs one manual install of the new APK (their in-app installer is broken); v1.2.9 and later can be upgraded in place. After installing v1.3.0, reload the module for OPPO Health, OPPO Linker and Phone in LSPosed (or reboot once); running processes keep the old module until reloaded.

> Tidecross is not affiliated with OPPO, Apple, Xiaomi or LSPosed. It is an independent implementation; it does not contain or redistribute any vendor source code, APK or resource. Its own code is licensed under **GPL-3.0-only** (see [`LICENSE`](LICENSE)).

## Features in v1.3.0

- **Apple Watch connection guard** — observes real `com.heytap.health` connection callbacks and uses OPPO Health's own reconnect entry after a backoff; no reboot and no Bluetooth toggling.
- **Apple Watch connection Live Update** — optional native Live Updates: shows `已断开` (disconnected) while the watch is disconnected and `恢复中` (recovering) during a reconnect, then withdraws after a real reconnect. Auto-reconnect being off or exhausted still leaves the disconnect state visible. A `关闭自动重连` action can turn off automatic reconnect from the notification. Off by default.
- **Application names** — processing records and app lists show localized app names while keeping the raw Bundle ID for rules and icon files. OPPO Linker's native names are preferred; for missing names, Settings → 应用名称 can enable (default) or disable sending only the missing Bundle IDs to Apple's public lookup endpoint. Results stay on-device.
- **In-app update with domestic mirrors** — tapping Check for updates queries GitHub's official Release API; when a newer version exists it can be downloaded in the app, trying domestic mirrors first and falling back to GitHub automatically. The downloaded APK is verified (package name, signing certificate, SHA-256) and handed to the system installer for confirmation; no background polling or silent install.
- **iPhone connection status** — the combined Home card shows Apple Watch and iPhone connection state, last report time, retry progress and auto-reconnect, refreshing every second. iPhone state is reported by OPPO Linker from its own link state; no report for 60 seconds shows a pending state. Connection guard and notification settings live on the **iPhone** tab.
- **iPhone auto-reconnect after a drop** — after the iPhone link drops, wait 5 seconds and ask OPPO Linker's own connector (`connectByDeviceId`) to reconnect, with exponential backoff that keeps retrying until recovery or until you turn it off (no fixed 8-attempt cutoff). Toggle on the **iPhone** tab or Home; effective only on verified host versions.
- **Process guard** — Home shows status for the OPPO Health, OPPO Linker and Phone guard processes: each refreshes automatically every 15 seconds and is shown offline after 45 seconds without an update. The Phone process starts on incoming calls.
- **Hook-side settings and reporting** — iPhone auto-reconnect keeps running inside OPPO Linker, writes results to a persistent queue and backfills them after the app returns, so it does not depend on the Tidecross app staying alive. Call protection, Apple Watch reconnect and notification gates likewise do not depend on the Tidecross process. iPhone connection history is queued; Apple Watch connection records / Live Update, iPhone connection status, notification processing records and icon-pack lookups still need state reports to reach Tidecross. The optional Root guard is a separate root shell and does not require the Tidecross UI to stay open; however, force-stopping Tidecross may terminate it and interfere with BootReceiver recovery — see the Keep-alive guide.
- **Optional Root guard** — off by default. Once enabled and authorized through KernelSU/Magisk, a root script checks every 60 seconds whether OPPO Health and OPPO Linker are running and whether module heartbeats are fresh. It restarts a process only when the process is gone or its heartbeat is older than 5 minutes, defers while a call is active, and never reboots the phone, toggles Bluetooth or clears data. It is a shell script, not a resident Java service, and holds no WakeLock.
- **iPhone connection history** — recent iPhone disconnects, reconnects and reconnect attempts appear in a collapsed-by-default expandable list on the **iPhone** tab and in Home recent activity; stored on-device only.
- **Automatic iPhone spam-call rejection (experimental)** — reuses the caller-ID label OPPO Phone already displays and OPPO's native harassment rules. Only iPhone/HFP incoming calls that match enabled system blocking categories are rejected; no separate number database and no upload. Off by default; requires the LSPosed `电话` scope.
- **iPhone → OPPO notifications (supplemental)** — OPPO Linker's official iPhone → OPPO UI only offers common apps plus one “other apps” switch, so full per-app control is unavailable. Tidecross keeps an optional per-app supplemental gate and local decision history; parsing, icons and names remain native.
- **OPPO → iPhone notifications** — removed from Tidecross. OPPO Linker 17.25.6 natively provides the master switch and the complete per-app “allowed notifications to iPhone” list; Tidecross no longer hooks, overrides or duplicates this direction.
- **Optional notification icon pack** — import a ZIP whose image filenames are iPhone application Bundle IDs (for example `com.tencent.xin.png`); PNG/JPG/WebP are supported, and icons stay in private local storage. The pack can be enabled, replaced or cleared. Only the large notification icon is replaced; OPPO Linker must load the new hook for replacement to take effect.
- **Opt-in local notification content history** — off by default. Saves only iPhone notifications natively displayed by OPPO Linker and a marked local test notification. Up to **300 entries / 30 days**, sensitive fields are masked before truncation, and everything can be cleared. No upload or export. Once expanded, the list supports keyword search (title / body / source) and time windows (all / last 24 hours / last 7 days / last 30 days).
- **Per-app control and metadata history (iPhone → OPPO supplemental)** — allowlist-only mode for the inbound supplement; processing records store only time, app identifier and decision, up to **300 entries / 30 days**, with the same keyword (app / result) and time-window filters when expanded. OPPO → iPhone per-app lists use the official settings.
- **Appearance and UI** — system / light / dark theme, optional reduced-blur power saving, custom “tide glass” surfaces, anti-aliased rounded corners, a live-sampled bottom bar, transparent edge-to-edge system bars that follow the theme, and collapsed long lists on first-level pages.
- **Run check and feedback info** — Settings checks watch-guard reporting, notification permission, Live Updates permission, notification-listener access and system shortcuts; copyable environment info contains only versions, states and switch values — no serial numbers, accounts, notification content or phone numbers.
- **Module compatibility** — reflection hooks are installed only into verified host versions: OPPO Health `6.13.4`, OPPO Linker `17.25.6` and InCallUI `17.8.15`. Other versions skip the hooks instead of installing unverified mappings; Run check → “Module compatibility” and the environment info show adapted / partially matched / hook miss / untested version / waiting for report.
- **In-app tutorials and support** — Usage and Keep-alive guides in Settings, plus an in-app support entry.

## Install and LSPosed scopes

Use a rooted ColorOS 17 / Android 17 device with LSPosed (libxposed API 101) enabled. The optional Root guard additionally needs a KernelSU/Magisk grant; leaving it off does not affect the watch guard, iPhone reconnect or notification features.

LSPosed scopes:

- `com.heytap.health` (OPPO Health) — watch guard and status reporting
- `com.oplus.linker` (OPPO Linker) — notification gates and the notification icon pack
- `com.android.incallui` (Phone) — **only needed for automatic iPhone spam-call rejection**

If you do not use call protection, the first two scopes are sufficient. After changing scopes, reload the affected apps when LSPosed asks; do not use Force stop as a refresh button.

Safe defaults: automatic reconnect and online app-name lookup on; the supplemental iPhone → OPPO notification gate, Apple Watch connection Live Update, notification content history and automatic spam-call rejection are off. OPPO → iPhone notifications and their per-app switches are controlled entirely by OPPO Linker natively; Tidecross does not intervene. Enable what you need in the app.

The manifest declares `POST_NOTIFICATIONS`, `POST_PROMOTED_NOTIFICATIONS`, `INTERNET`, `REQUEST_INSTALL_PACKAGES` and `RECEIVE_BOOT_COMPLETED` (five permissions). Network access is used for three things: when “联网补全应用名称” (online app-name lookup) is enabled, sending missing iPhone app Bundle IDs to Apple's public lookup endpoint (no notification text, numbers, accounts or device identifiers; can be disabled); querying GitHub's official Release API when you tap Check for updates; and downloading an update in the app (domestic mirrors first, GitHub official fallback, public APK only). The app permits HTTPS only and disables cleartext traffic; it includes no analytics SDK, built-in account or self-hosted relay. `REQUEST_INSTALL_PACKAGES` is used only to hand a verified APK to the system installer for confirmation; nothing is installed silently. Notification content history additionally needs a user-granted notification-listener access; the icon pack is stored in the app's private files. The app does not request permission to query all installed apps, Bluetooth, storage, SMS, contacts, call log or phone state, and has no persistent foreground service. Only when the user explicitly enables the Root guard does the app use a KernelSU/Magisk-authorized `su` call to run a local guard script; that script manages only the OPPO Health and OPPO Linker processes. Call protection runs through LSPosed in the Phone process and reuses the native label that system has already displayed; Tidecross itself is not granted contacts or call-log access.

Security boundary: `BridgeProvider` must stay `exported="true"` so it can receive hook calls from OPPO Health, OPPO Linker and Phone, which run under three different UIDs (state reports, compatibility fallback config and notification icon lookup). Every call verifies that the caller UID belongs to one of those three apps or to Tidecross itself; unknown methods return `null`, and no generic file or database access is exposed. Vendor apps do not hold this app's signing certificate, so a signature-level custom permission cannot be used; changing `exported` to `false` would break state reporting and fallback config reads.

## Division of responsibilities with native OPPO Linker

After checking OPPO Linker 17.25.6 (OPSynergy) resources and settings on the device:

- **OPPO → iPhone notifications:** OPPO already provides the notification-flow master switch, a complete per-app “allowed notifications to iPhone” list and “other apps” configuration. Tidecross's outbound master/app hooks, allowlists, counters and outbound content archive have been removed entirely.
- **iPhone → OPPO notifications:** OPPO only offers common apps plus a single “other apps” master switch, without full per-app control. Tidecross keeps an optional supplemental master gate and per-app allowlist; OPPO's native master switch and list still take priority.
- **Notification content history, the custom large-icon pack, Apple Watch guard/Live Update, iPhone spam-call protection, iPhone connection status, process-guard heartbeats, local diagnostics and the in-app update** are Tidecross additions. OPPO Linker's call/SMS/notification sharing, cross-screen features and the rest remain native.

## Download and checksums

v1.3.0 official release (2027-01-02): `v1.3.0` / versionCode 40 / build 40, application ID **`io.github.afive956.tidecross`** (v1.2.6 and earlier used `org.oppobridge.diagnostic`; **no in-place upgrade from those builds** — uninstall the old package first; v1.2.7 and later upgrade in place), targetSdk / compileSdk 37, minSdk 34, five permissions. This release fixes guard switches failing to read, upgrades the combined Home connection card and status wording, and collapses the iPhone connection history by default.

- Release asset: `Tidecross-v1.3.0.apk` (705,639 bytes)
- Project-signed APK SHA-256: `901460a52a7ce5a367b9286a740cebee4754ea158e1ba68bbecf3a08a60630c7` (project certificate `00aa76dd…`)
- Upgrading from v1.2.7 / v1.2.8 still needs one manual install of the new APK; from v1.2.9 onward in-place upgrade works. After installing this release, reload the module for OPPO Health, OPPO Linker and Phone in LSPosed (or reboot once); running processes keep the old module until reloaded.
- The public-source rebuild uses the repository's `build.ps1` and its local development certificate; it is not the installable release APK. A reproducible build should be checked for the application ID, versionCode 40 and the five permissions.
- v1.2.9 history: project-signed APK 672,871 bytes, SHA-256 `78c1388003b62ee1012826f040b245a44688160a5edbbe169c4a3811315f3e6b`
- v1.2.8 history: project-signed APK 672,871 bytes, SHA-256 `b731e94d3e0f1e8221c14c2eb2cc84fea9f4f592465bb1b8cf68a8ff1f64fb9f`
- v1.2.7 history: project-signed `4e42fd8a86d409d526976ade8916c427b34f6cd85f71980a747f58bab96ee717`, public `fcee35024ffa5e632c8d025d6b7093b68cc384d8b096817ed8598dff4ddd8389` (640,103 bytes); see PROJECT.md

The release APK keeps the project's existing signing key so v1.0.0 / v1.0.1 / v1.1.0 / v1.2.0 / v1.2.2 users can upgrade in place. The key is managed locally and is not included in the repository.

## Quick usage guide

1. Enable Tidecross in LSPosed and select **OPPO Health** (`com.heytap.health`) and **OPPO Linker** (`com.oplus.linker`; some systems and LSPosed lists show it as “设备互联”). For automatic iPhone spam-call rejection, also select **Phone** (`com.android.incallui`). Open the app once and allow notifications.
2. Open **Watch** and turn on automatic reconnect. Keep OPPO Health connected to Apple Watch and do not force-stop OPPO Health.
3. Apple Watch connection Live Update is optional and off by default. Allow the system's Live Updates / fluid-cloud setting if the card asks for it.
4. **iPhone → OPPO notifications**: OPPO Linker officially offers common apps plus one “other apps” switch, so Tidecross keeps an optional per-app supplement. Open **Notifications** and turn on “放行 iPhone 通知”; if an app is still blocked, allow notifications in iPhone O+ Connect, then enable “只放行我勾选的应用” and tick that app. **OPPO → iPhone notifications** are configured in OPPO Linker (or iPhone O+ Connect) using its official master switch and per-app list; Tidecross no longer provides or overrides that direction.
5. **Automatic spam-call rejection** is optional: confirm “自动挂断 iPhone 骚扰来电” under **Settings → iPhone 来电保护**. Enable caller ID and the wanted blocking categories in **Phone → 骚扰拦截**. iPhone calls without a SIM slot use SIM 1's rules. Normal SIM calls are left to OPPO.
6. Notification content history is optional and off by default. Grant notification-listener access, then enable and confirm. Up to 300 entries / 30 days; phone numbers, ID/bank-card numbers and verification digits are masked first; everything stays local and can be cleared. Once expanded, use keyword search and the all / last 24 hours / last 7 days / last 30 days filters; processing records have the same 300-entry / 30-day limits and filters.
7. The notification icon pack is optional. Import a ZIP whose images use iPhone Bundle IDs; an import Live Update can be cancelled. Only the large icon is replaced; the status-bar small icon remains OPPO's.
8. If something does not work, open **Settings → Run check** and copy **Environment info** for a report. Never post notification content, phone numbers, SMS or other personal data.
9. **App names and updates (network)** — under **Settings → App names**, online app-name lookup can be turned off; cached names remain visible and no new lookups start. Tap **Check for updates** under **Settings → Updates, guides & about** only when you choose: it queries GitHub's official API, and a newer version can be downloaded in the app (domestic mirrors first, official fallback), verified (signature and SHA-256) and confirmed in the system install dialog. No automatic check, automatic download or silent install.

## Keep-alive and background behaviour (optional Root guard included)

Normal Tidecross features do not need the app to stay resident: auto-reconnect, call protection and notification gates run inside OPPO Health, OPPO Linker and the Phone process; iPhone auto-reconnect results are written to a persistent queue and backfilled when the app returns. Apple Watch connection records / Live Update, iPhone connection status, notification processing records and icon-pack lookups still rely on reports reaching the Tidecross process, so allow Tidecross to autostart/run in the background and do not force-stop it; opening it once resumes reporting. The key is to keep ColorOS from clearing or restricting OPPO Health and OPPO Linker.

**Optional Root guard (off by default)**

- Once enabled and authorized through KernelSU/Magisk, a separate root shell checks OPPO Health and OPPO Linker processes and module heartbeats every 60 seconds. It is not a resident Java or foreground service, holds no WakeLock and does not require the Tidecross UI to stay open; do not force-stop Tidecross, which may terminate the guard.
- It does not replace normal background permission for OPPO Health/Linker. It only recovers when a process is missing or a heartbeat is older than 5 minutes, defers during calls, and pauses for 30 minutes after 3 consecutive failed recoveries. It does not manage the Phone process, reboot the phone, toggle Bluetooth or clear data.
- Boot/update recovery relies on `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` receivers; force-stopping Tidecross may terminate the guard or prevent BootReceiver recovery, and blocking its autostart may also prevent recovery. Keep Tidecross startable and retain the vendor apps' background permissions if you rely on this. This recovery path has not yet been directly verified on a device.
- Deep sleep does not guarantee the 60-second cadence. The Root guard is a fallback and not a reason to force-stop OPPO Health/Linker or Tidecross.

1. Never force-stop OPPO Health or OPPO Linker, and do not clear them from Recents.
2. Settings → Apps → App management → OPPO Health / OPPO Linker (shown as “设备互联” on some systems) → Battery/Power management → allow background activity and disable power-saving restrictions. Allow autostart/associated startup if those switches exist. Menu names vary by ColorOS version; search “autostart”, “power management” or “background” in Settings. Also allow Tidecross to autostart/run in the background for reporting and optional Root guard boot recovery. The app-info links under Tidecross **Settings** open these pages directly.
3. Lock both apps in Recents if your launcher supports it.
4. Keep Tidecross enabled in LSPosed with the required scopes. If you just changed them, reload the affected apps when LSPosed asks; do not use Force stop as a refresh button.
5. After a reboot, an app update, super power saving, or background cleanup, re-check those permissions and open OPPO Health once; if the Root guard is enabled, also verify that it still shows Running in Settings.
6. Do not clear OPPO Health/OPPO Linker data and do not repeatedly reboot the phone for keep-alive.
7. **Connection records and Live Update** — iPhone connection history is backfilled from the persistent queue; Apple Watch connection records / Live Update still rely on reporting, so allow Tidecross to autostart/run in the background and avoid force-stopping it or clearing it from Recents. Force-stopping Tidecross can also block Root guard boot/update recovery.

## Verification status and limitations

- **Verified environment:** OPPO Find X10 Pro Max (PMX110), ColorOS `17.0.2.301(CN01)`, Android 17 / API 37, OPPO Health `6.13.4_39b2b02_261224`, OPPO Linker `17.25.6`, LSPosed 2.2.3. Phone-related work was checked against InCallUI `17.8.15`, NumberRecognition `17.20.0` and BlackListApp `17.35.0`. User-provided additional data point: a friend's **OPPO Find X9 Ultra has v1.2.2 installed and verified** (OS version and exact test items were not recorded); **v1.2.5 is currently verified only on the Find X10 Pro Max**. Other models and versions are not verified.
- **v1.3.0 release (2027-01-02):** fixes guard switches failing to read under modern libxposed (now read from the framework shared preferences, independent of the Tidecross process); combined Home connection card, clearer status wording and a collapsed-by-default iPhone connection history. On-device verified: call-guard switch read remotely and an actual marked iPhone call rejected; works after the app is force-stopped; OPPO Health remote config read and live toggle push; normal SIM calls ring without false interception; OPPO Linker notification gate read remotely. See PROJECT.md for the full record.
- **v1.2.9 fix (2027-01-01):** fixes the in-app updater not obtaining the system installer service; version, package name, signature and SHA-256 checks are unchanged. v1.2.7 / v1.2.8 require installing this version once manually; in-app updates can be used afterward.
- **v1.2.8 official release (2027-01-01):** adds the optional Root guard (a root script checks OPPO Health / OPPO Linker processes and module heartbeats every 60 seconds, defers during calls, and does not reboot the phone, toggle Bluetooth or clear data), iPhone auto-reconnect independent of the app process (persistent report queue + asynchronous delivery, keeps backing off until recovery or disable), iPhone connection history and separated Home reconnect switches. Project-signed APK 672,871 bytes (certificate `00aa76dd…`), versionCode 38 / versionName 1.2.8. **Root guard auto-restart after a process kill, heartbeat-timeout restart, BootReceiver / post-reboot startup and 24-hour power use have not yet been directly verified**; iPhone real-drop reconnect and call protection retain the limitations below.
- **v1.2.7 official release (2026-12-31):** application ID changed to `io.github.afive956.tidecross` (versionCode 37 / versionName 1.2.7, same project signing key); adds iPhone auto-reconnect after a drop (wait 5s, call OPPO Linker's `connectByDeviceId`, exponential backoff up to 8 attempts, on by default, toggle on the iPhone tab); the Alerts tab becomes the **iPhone** tab with the iPhone connection-guard card at the top, while Home keeps the connection status. Host tests **133/133**. Device (Find X10 Pro Max / Android 17): old package uninstalled, v1.2.7 installed, old data migrated via backup (stats 63/50/42 preserved), new module enabled in LSPosed with Health/Linker/Phone scopes; Home shows iPhone connected, OPPO Health and OPPO Linker guards online, Module compatibility adapted on all three rows (11/4/3); iPhone tab shows connection status, last report and the auto-reconnect toggle. **Pending real verification:** end-to-end auto-reconnect success after a real iPhone disconnect.
- **v1.2.6 official release (2026-12-31):** adds the in-app update with domestic mirrors (package name, signing certificate and SHA-256 are verified, then the system installer confirms), compact v2 UI, zh/en localisation, history of 300 entries / 30 days with filters, iPhone connection status and process-guard heartbeats; copy polished to an official product tone. Host tests **124/124 pass**. Public build 631,911 bytes SHA-256 `4a21ff65…`; project-signed APK 631,911 bytes SHA-256 `44900d5a…` (four permissions, installed in place on the device). Device verification (Find X10 Pro Max / Android 17): all four Chinese pages, English switch and back to System, guide and update-card copy, iPhone shown as connected, OPPO Health / OPPO Linker / Phone guard processes all online (Phone loaded the new module through a real incoming call and reported a heartbeat “online · 9s ago”), Module compatibility rows adapted (Health 11 / Linker 4 / Phone 3), logcat clean; temporary no-lock settings restored (30000 / 0 / 5000 / false). The iPhone “disconnected” transition was not triggered on the device (needs a real iPhone disconnect) and is covered by host tests.
- **v1.2.4 build and tests (history, local build not published):** adds `HookVersionGate` (hooks installed only into the verified OPPO Health 6.13.4 / OPPO Linker 17.25.6 / InCallUI 17.8.15; other versions skip the hooks and show a hint in Run check / environment info), aggregates Linker/CallGuard/Health hook-ok/hook-miss counts, and adds the “Hook 适配” rows to Run check; 60 host pure-logic tests pass; public-source rebuild 537,703 bytes SHA-256 `bb66bef7…` (a separate D-drive repo build is `80ce196a…`), project-signed APK 537,703 bytes SHA-256 `a4cf204c…`, versionCode 34 / versionName 1.2.4. Installed in place on the device and verified: Settings shows `v1.2.4`; after the user-approved vendor process reload, Health/Linker show adapted and Phone waits for a report.
- **v1.2.3 build and tests (history, local build pending release):** after removing the duplicated OPPO → iPhone outbound feature, local and public trees compile; 40 host pure-logic tests pass; local APK 529,511 bytes (SHA-256 `c3aee73a…`), public-source rebuild SHA-256 `62ce6a76…`, versionCode 33 / versionName 1.2.3. Installed in place on the device on 2026-12-31 with the project-signed local APK (versionCode 33, data preserved, launches without crashing, version and permissions verified). After unlocking, the UI was verified page by page: Overview / Watch / Settings are normal; the Notifications page keeps only the official-control note and the inbound supplemental allow list / processing records, with no outbound switch or entry; app names plus raw Bundle IDs display correctly; Settings shows `v1.2.3 · build 33`; manual update check returned “GitHub latest is v1.2.2; current v1.2.3 is not lower.”; no crashes; the temporary stay-on setting used for testing was restored.
- **Verified in v1.2.2 on the device:** in-place upgrade from v1.2.0 to v1.2.2 (versionCode 32); version and the three-permission/HTTPS-only manifest; the Overview “最近上报” heartbeat display; connection-stat explanation and the 24-record display limit; app-name localization in app lists and processing records (WeChat, iQIYI, Taobao, Weibo, NetEase Cloud Music, KFC, etc.) with raw Bundle IDs retained; turning online name lookup off keeps cached names while stopping new lookups, then turning it back on; manual update check returning a real GitHub result (GitHub latest was v1.2.0, local v1.2.2 is not lower); device logs showing auto-reconnect runs independently of the Tidecross app; public-source build and release APK version/permission/hash checks.
- **Still needs real-scenario confirmation:**
  - The notification icon pack's actual large-icon replacement still needs OPPO Linker to load the new hook; the status-bar small icon remains OPPO's.
  - The Root guard's script and heartbeat reads are verified; auto-restart after a process kill (ColorOS often restarts first), heartbeat-timeout restart, BootReceiver / post-reboot startup and 24-hour power use are still not directly verified.
  - The fixed Apple Watch connection Live Update has not yet been visually reverified in a real disconnect window; the in-app switch, system allowance and “已开启·待机” state were observed working.
  - Automatic iPhone spam-call rejection: the root cause “stored switch unreadable after Tidecross is stopped, silently disabling call guard” is fixed, and native readiness probes were added, but a real iPhone spam call has still not completed end-to-end rejection verification; normal-call behavior should also be observed. The mapping is specific to the checked Phone version and may break after system updates.
  - The “new version available,” download and verification paths work for in-app updates; the install entry point is fixed in this release. Device coverage for check-failure and rate-limit branches remains limited. Native name reporting from OPPO Linker needs that process to reload naturally; missing names are currently filled by Apple's public endpoint.
- **Native OPPO features:** two-way SMS relay, answering iPhone calls on OPPO and native call recording are provided by OPPO and are not Tidecross features. OPPO Linker natively provides notification sharing, bidirectional notification flow and per-app lists; the OPPO → iPhone direction and its per-app switches are fully controlled by OPPO and are no longer implemented by Tidecross. Relaying OPPO phone calls to iPhone is currently unavailable.
- **Content history:** off by default, local-only and not cloud-synced. Only iPhone notifications natively displayed by OPPO Linker and a marked local test notification are saved; masking uses limited rules and cannot guarantee every sensitive value is caught, and not every notification type is guaranteed to be captured.
- **Not promised in this release:** rich media / large content, reply input and quick actions, call-UI expansion; more OPPO models and ColorOS / OPPO Linker / OPPO Health versions; cover screens, lock-screen/AOD behavior, foldable-screen relay; low-end performance and long-term stability; native whitelist table replacement; custom status-bar small icons; automatic download/silent install of updates or background update polling.
- This is a rooted system experiment; back up first and assess the risks yourself. It cannot guarantee every app, notification type or future ColorOS behavior.

## Build from source

Requires JDK 17, Android SDK Platform 37.0, Build-Tools 37.0.0, Python 3 and the compile-only `io.github.libxposed:api:101.0.1` dependency. From the repository root run:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\app\build.ps1
```

The artifact is `app/dist/Tidecross-v1.3.0.apk`. Public builds use a local development certificate; no release private key is included.

If javac cannot write `.class` files to the checkout drive in your environment, set `TIDECROSS_OUT_DIR` to redirect all outputs to a writable directory:

```powershell
$env:TIDECROSS_OUT_DIR = "C:\some\writable\out"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\app\build.ps1
# artifact: C:\some\writable\out\dist\Tidecross-v1.3.0.apk
python .\app\tests\run_tests.py
# test classes: C:\some\writable\out\tests
```

Without that variable the default locations (`app/build`, `app/dist`) are unchanged. The repository also ships `.github/workflows/ci.yml`, which builds the public tree on windows-latest, runs the host tests, checks version/permissions with aapt2 and uploads the APK artifact.

Host-side pure-logic tests (no device, network or APK packaging; needs a JDK, `android.jar` and the compile-only libxposed `classes.jar`):

```powershell
python .\app\tests\run_tests.py
```

Coverage is now 144 cases and includes version comparison, update mirror candidates, notification text masking, Live Update policy, history filters, process-guard heartbeats and iPhone link state, the iPhone persistent report queue, Root guard policy, language selection, Bundle ID validation, cleartext-HTTP rejection and the reconnect backoff table. Host-test output also honors `TIDECROSS_OUT_DIR`.

## Support

- GitHub: <https://github.com/afive956/Tidecross>
- If you would like to support development, see **Settings → Support & Links** in the app.

## License

Own code is released under **GPL-3.0-only**; see [`LICENSE`](LICENSE). OPPO, Apple, Xiaomi, LSPosed and libxposed names or trademarks belong to their respective owners.
