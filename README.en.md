# Tidecross

**v1.1.0** — an independent LSPosed module for ColorOS 17 / Android 17 that guards the Apple Watch connection, manages OPPO Linker ↔ iPhone notifications, and offers an opt-in, local-only notification content history. v1.1.0 adds a Settings run check, quick links to the OPPO Health / OPPO Linker app-info pages, copyable environment info for feedback, and plainer wording on records.

[简体中文](README.md) · [Download v1.1.0](https://github.com/afive956/Tidecross/releases/tag/v1.1.0)

> Tidecross is not affiliated with OPPO, Apple, Xiaomi or LSPosed. It is an independent implementation; it does not contain or redistribute any vendor source code, APK or resource. Its own code is licensed under **GPL-3.0-only** (see [`LICENSE`](LICENSE)).

## Features

- **Apple Watch connection guard** — observes real `com.heytap.health` connection callbacks and uses OPPO Health's own reconnect entry after a backoff; no reboot and no Bluetooth toggling.
- **iPhone → OPPO notifications** — adjusts only local OPPO Linker gates so the native service can display ANCS notifications; parsing, icons and names remain native.
- **OPPO → iPhone notifications** — adjusts only the local master switch and per-app gate; OPPO's own iPhone agent sends the notification. OPPO Linker and Tidecross's own callbacks are always excluded to avoid loops.
- **Optional Apple Watch recovery live update** — an Android public Live Updates progress notification appears only while a real recovery is waiting/reconnecting and is removed when connected. Off by default.
- **Opt-in notification content history** — local-only, off by default. Saves iPhone notifications displayed by OPPO Linker and outbound local notifications only when matched to an allowed OPPO→iPhone experiment callback. Up to 80 entries / 7 days, sensitive fields are masked before truncation, and everything can be cleared. No upload or export.
- **Per-app control and metadata history** — allowlist-only mode per direction; metadata events store only time, app identifier and decision, up to 120 entries.
- **Four-tab dashboard** — Overview, Watch, Notifications and Settings, with a locally drawn “tide glass” look and a new layered glass app icon.
- **In-app tutorials** — Usage and Keep-alive guides in Settings, also reachable from the first-run welcome dialog.
- **Run check and feedback info** — Settings checks watch-guard reporting, notification permission, Live Updates permission and notification-listener access, with a jump button when something needs attention. Quick links open the OPPO Health and OPPO Linker app-info pages. Copyable environment info contains only versions, states and switch values — no serial numbers, accounts or notification content.

## Download

- **GitHub Releases:** <https://github.com/afive956/Tidecross/releases/tag/v1.1.0>
- **Asset:** `Tidecross-v1.1.0.apk`
- **Release APK SHA-256:** `ff0827641510f0e3d002cb40d745c4901558d954b1f24c4e21e94d4ef06f0ac6`
- The release APK keeps the project's existing signing key so earlier test builds can be upgraded in place. The key is managed locally and is not included in the repository. The APK rebuilt from public source is signed with a separate local development certificate.

## Verified environment

OPPO Find X10 Pro Max, ColorOS `17.0.2.301(CN01)`, Android 17 / API 37, OPPO Health `6.13.4`, OPPO Linker `17.25.6`, LSPosed `2.2.3`. v1.1.0 has been verified on this device for in-place upgrade, the run check and the system shortcuts. Other models and versions are not verified.

## Install

1. Use a rooted device with LSPosed (libxposed API 101) enabled.
2. Install the APK, enable Tidecross in LSPosed and select the scopes `com.heytap.health` and `com.oplus.linker`.
3. Open the app and grant only the permissions you need. Defaults are safe: automatic reconnect on, inbound notification experiment on, outbound experiment off, simultaneous bidirectional mode off, notification content archive off.

The app declares only `POST_NOTIFICATIONS` and `POST_PROMOTED_NOTIFICATIONS`. Notification content history additionally needs a user-granted notification-listener permission and an explicit in-app confirmation. There are no network, Bluetooth, storage, SMS, contacts, phone-state or root permissions requested by the manifest, and no persistent foreground service.

## Quick usage guide

1. Enable Tidecross in LSPosed and select **OPPO Health** (`com.heytap.health`) and **OPPO Linker** (`com.oplus.linker`; some systems and LSPosed lists show it as “设备互联”), then open the app once and allow notifications.
2. Open **Watch** and turn on automatic reconnect. Keep OPPO Health connected to Apple Watch and do not force-stop OPPO Health.
3. Open **Notifications** and turn on “Show iPhone notifications on OPPO”. If one app is still blocked, allow notifications in iPhone O+ Connect, then enable “Only selected apps” and tick that app.
4. To send OPPO notifications to iPhone, turn on “Send OPPO notifications to iPhone”. Only one direction can be active at a time to avoid duplicates. Media, progress and missed-call notifications may still be filtered by OPPO/iPhone.
5. The Apple Watch recovery hint is optional and off by default. Allow the system’s Live Updates/fluid-cloud setting if the card asks for it.
6. Notification content history is optional and off by default. Grant notification-listener access, then enable and confirm. Up to 80 entries/7 days; phone numbers, ID/bank-card numbers and verification digits are masked first; everything stays local and can be cleared.
7. If something does not work, open **Settings → Run check** to see whether watch-guard reporting, notification permission, recovery-hint permission and notification-listener access are ready. Use **View environment info** to copy versions and states for a report; never post notification content or personal data.

## Keep-alive guide

Tidecross does not need to stay open or run a foreground service. Its logic runs inside OPPO Health and OPPO Linker, so keep those two apps alive:

1. Never force-stop OPPO Health or OPPO Linker, and do not clear them from Recents.
2. Settings → Apps → App management → OPPO Health / OPPO Linker (shown as “设备互联” on some systems) → Battery/Power management → allow background activity and disable power-saving restrictions. Allow autostart/associated startup if those switches exist. Menu names vary by ColorOS version; search “autostart”, “power management” or “background” in Settings. The app-info links under Tidecross **Settings** open these pages directly.
3. Lock both apps in Recents if your launcher supports it.
4. Keep Tidecross enabled in LSPosed with both scopes. If you just changed them, reload the apps when LSPosed asks; do not use Force stop as a refresh button.
5. After a reboot, an app update, super power saving, or background cleanup, re-check those permissions and open OPPO Health once.
6. Do not clear OPPO Health/OPPO Linker data and do not repeatedly reboot the phone for keep-alive.

## Build from source

Requires JDK 17, Android SDK Platform 34, Build-Tools 34.0.0 and Python 3. The only build-time dependency is `io.github.libxposed:api:101.0.1` (compile-only). Run:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\app\build.ps1
```

The artifact is `app/dist/Tidecross-v1.1.0.apk`. Build outputs, local keys and logs are excluded by `.gitignore`.

## Scope and limitations

- SMS relay, answering iPhone calls on OPPO and native call recording are provided by OPPO, not by Tidecross. Relaying OPPO phone calls to iPhone is currently unavailable.
- v1.1.0 is scoped to the verified device and versions above. Custom icon packs, rich media/reply/call expansion, additional models/versions/themes, lock-screen/AOD behavior, long-term stability, native whitelist table replacement and foldable-screen support are deferred beyond v1.0.
- Outbound content is archived only when the outbound experiment is enabled and an allowed OPPO Linker callback matches; delivery on the iPhone is not guaranteed. Native outbound notifications without the experiment are not archived.
- Masking uses limited rules and cannot guarantee every sensitive value is caught. This is a rooted system experiment; back up first and assess the risks yourself.

## Support

- GitHub: <https://github.com/afive956/Tidecross>
- If you would like to support development, see **Settings → Support & Links** in the app.

## License

Own code is released under **GPL-3.0-only**; see [`LICENSE`](LICENSE). OPPO, Apple, Xiaomi, LSPosed and libxposed names or trademarks belong to their respective owners.
