# Tidecross

**v1.0.0** — an independent LSPosed module for ColorOS 17 / Android 17 that guards the Apple Watch connection, manages OPPO Linker ↔ iPhone notifications, and offers an opt-in, local-only notification content history.

[简体中文](README.md) · [Download v1.0.0](https://github.com/afive956/Tidecross/releases/tag/v1.0.0)

> Tidecross is not affiliated with OPPO, Apple, Xiaomi or LSPosed. It is an independent implementation; it does not contain or redistribute any vendor source code, APK or resource. Its own code is licensed under **GPL-3.0-only** (see [`LICENSE`](LICENSE)).

## Features

- **Apple Watch connection guard** — observes real `com.heytap.health` connection callbacks and uses OPPO Health's own reconnect entry after a backoff; no reboot and no Bluetooth toggling.
- **iPhone → OPPO notifications** — adjusts only local OPPO Linker gates so the native service can display ANCS notifications; parsing, icons and names remain native.
- **OPPO → iPhone notifications** — adjusts only the local master switch and per-app gate; OPPO's own iPhone agent sends the notification. OPPO Linker and Tidecross's own callbacks are always excluded to avoid loops.
- **Optional Apple Watch recovery live update** — an Android public Live Updates progress notification appears only while a real recovery is waiting/reconnecting and is removed when connected. Off by default.
- **Opt-in notification content history** — local-only, off by default. Saves iPhone notifications displayed by OPPO Linker and outbound local notifications only when matched to an allowed OPPO→iPhone experiment callback. Up to 80 entries / 7 days, sensitive fields are masked before truncation, and everything can be cleared. No upload or export.
- **Per-app control and metadata history** — allowlist-only mode per direction; metadata events store only time, app identifier and decision, up to 120 entries.
- **Four-tab dashboard** — Overview, Watch, Notifications and Settings, with a locally drawn “tide glass” look and a new layered glass app icon.

## Download

- **GitHub Releases:** <https://github.com/afive956/Tidecross/releases/tag/v1.0.0>
- **Asset:** `Tidecross-v1.0.0.apk`
- **Release APK SHA-256:** `7f3b1de667ceb773bfd772870c633711f142c35bcca906761599680868f27825`
- The release APK keeps the project's existing signing key so earlier test builds can be upgraded in place. The key is managed locally and is not included in the repository. The APK rebuilt from public source is signed with a separate local development certificate.

## Verified environment

OPPO Find X10 Pro Max, ColorOS `17.0.2.301(CN01)`, Android 17 / API 37, OPPO Health `6.13.3`, OPPO Linker `17.25.6`, LSPosed `2.2.3`. Other models and versions are not verified for v1.0.0.

## Install

1. Use a rooted device with LSPosed (libxposed API 101) enabled.
2. Install the APK, enable Tidecross in LSPosed and select the scopes `com.heytap.health` and `com.oplus.linker`.
3. Open the app and grant only the permissions you need. Defaults are safe: automatic reconnect on, inbound notification experiment on, outbound experiment off, simultaneous bidirectional mode off, notification content archive off.

The app declares only `POST_NOTIFICATIONS` and `POST_PROMOTED_NOTIFICATIONS`. Notification content history additionally needs a user-granted notification-listener permission and an explicit in-app confirmation. There are no network, Bluetooth, storage, SMS, contacts, phone-state or root permissions requested by the manifest, and no persistent foreground service.

## Build from source

Requires JDK 17, Android SDK Platform 34, Build-Tools 34.0.0 and Python 3. The only build-time dependency is `io.github.libxposed:api:101.0.1` (compile-only). Run:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\app\build.ps1
```

The artifact is `app/dist/Tidecross-v1.0.0.apk`. Build outputs, local keys and logs are excluded by `.gitignore`.

## Scope and limitations

- SMS relay, answering iPhone calls on OPPO and native call recording are provided by OPPO, not by Tidecross. Relaying OPPO phone calls to iPhone is currently unavailable.
- v1.0.0 is scoped to the verified device and versions above. Custom icon packs, rich media/reply/call expansion, additional models/versions/themes, lock-screen/AOD behavior, long-term stability, native whitelist table replacement and foldable-screen support are deferred beyond v1.0.0.
- Outbound content is archived only when the outbound experiment is enabled and an allowed OPPO Linker callback matches; delivery on the iPhone is not guaranteed. Native outbound notifications without the experiment are not archived.
- Masking uses limited rules and cannot guarantee every sensitive value is caught. This is a rooted system experiment; back up first and assess the risks yourself.

## Support

- GitHub: <https://github.com/afive956/Tidecross>
- If you would like to support development, see **Settings → Support & Links** in the app.

## License

Own code is released under **GPL-3.0-only**; see [`LICENSE`](LICENSE). OPPO, Apple, Xiaomi, LSPosed and libxposed names or trademarks belong to their respective owners.
