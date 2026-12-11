# Sales Dialer (Android app of the Sales CRM)

Telecallers sign in with their CRM login, call leads over the phone's own SIM, and the recording goes to the CRM by itself.
Uses the web's existing API. English only, own design, no WebView, no Google Drive, no folder to choose.

| Way | How | Needs |
|---|---|---|
| 1. Phone's own recording | The phone records; the app finds the file (MediaStore) and plays it | Auto call recording on. Google's dialer keeps its files to itself |
| 2. App's own recording | `shell/RecorderMain` runs as the phone's shell user, started through the phone's own wireless debugging, and reads the call's sound | Android 12+, Developer options, start again after every phone restart |

Android does not let a normal app read call sound, so way 2 cannot work without step "wireless debugging". Whether both
voices are there depends on the phone's hardware. That is what the test is for.

## Code map (`app/src/main/java/com/salespipeline/dialer`)
- `core/`     no Android classes, unit tested: number rules, recording matcher, WAV + loudness, handshake, certificate, verdict
- `core/Outbox.kt` what happens next with a call, so it reaches the CRM exactly once
- `net/`      `CrmApi`: the only place that talks to the CRM
- `sync/`     `Sender`: queue, goes on after no internet, a closed app or a restart (WorkManager)
- `data/`     calls (one JSON file in private storage), settings, `Session` (encrypted)
- `phone/`    `CallService` follows one call; `PhoneRecordings` and `CallLogReader` only read
- `recorder/` pairing, starting and talking to the recorder
- `shell/`    the recorder itself (parts adapted from scrcpy, Apache-2.0, see file headers)
- `ui/`, `MainActivity.kt`  screens (Compose)

## Safety rules (keep them)
- HTTPS only. Cookie and CSRF token are encrypted with a Keystore key; the password is never stored.
- Nothing is deleted before the CRM has it. A number that is on no lead is never sent without asking.
- The recorder listens on 127.0.0.1 only and answers only callers that prove they know the secret key (`core/Handshake`).
- It records only while the app asks for it, and only calls started in this app.
- The phone's recordings are read, never changed or deleted. Own recordings stay in private storage, no backups.
- The shared report has no names and no phone numbers. Codes with `*` or `#` are never dialled; emergency numbers open the phone's dialer.
- No accessibility, SMS or notification-reading permission: Play Protect may block such APKs, and they are not needed.

## Build
JDK 21, Android SDK (platform 37.1, build-tools 36.0.0), Gradle 9.9+. On the owner's PC all of it is in `C:\Android`
(`env.sh` sets the paths). The signing key is `C:\Android\keys` and is NOT in git: **keep a copy**, without it an update
cannot be installed over the old app.

```
gradle :app:testDebugUnitTest :app:assembleRelease
```
APK: `app/build/outputs/apk/release/app-release.apk`. `crmUrl=https://...` in `C:/Android/keys/app.properties` fills in the CRM address at sign-in.
`:app:assembleLocal` makes a second app for the emulator that may use `http://10.0.2.2:3100`. Never hand that one out.

## Known limits
- The CRM takes recordings from admins and managers only. A Caller writes the result after the call instead.
- No app can record on every phone. Where neither way works, the app says so and asks for the result.
- Only calls started in this app are followed. iPhone does not let any app record SIM calls.
