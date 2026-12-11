# Plan: from test app to the full Sales Pipeline Android app

**Done as version 1.0 on 2026-12-11** (owner asked for everything in one go, and for English only instead of Hinglish). What is open: HANDOFF.md §7.

Written 2026-12-11 for the next agent. Read `HANDOFF.md`, `android/README.md`, then this file.

## What the owner wants
1. **The web project stays exactly as it is.** No change in `src/`, `public/`, `server.js`, `worker/`, `scripts/`, `tests/`, `package.json`,
   no migration, no new environment variable, no deploy needed. All work is inside `android/` (notes in `HANDOFF.md` are fine).
2. Everything the web CRM does for daily work is in the app, **with its own design**. Do not copy the web's look and do not use a WebView.
3. Calls are made and **recorded through the app, and arrive in the CRM by themselves**: transcript, AI result and lead history as on the web.
4. **No Google Drive and no folder picking in the app.** The Drive feature on the web is left alone; the owner will disconnect it there
   when the app is proven.
5. Good sound, with both voices. Hinglish in Roman letters only. Simple for telecallers.

Decision: continue the Kotlin + Compose app that is here (it works and recording is native anyway). iPhone is a separate, later question:
iOS lets no app record SIM calls. Never promise recording on every phone.

## State today
Test app 0.1 built and tested on an Android 14 emulator only (README). **Open: what it does on the owner's Samsung.** Ask for the "Report share
karo" text first; which way of recording works decides the default. The owner's phone downloaded the APK over Wi-Fi on 2026-12-11; whether Play Protect let
it install is not known yet.

## The existing web API is enough (checked in the code on 2026-12-11)
Base URL: the live site's HTTPS address (ask the owner, keep it out of git; typed at first login or given at build time from outside the repo).

| Need | Call |
|---|---|
| Log in | `POST /api/auth/login` `{email, password}` → `{user, csrfToken}` + cookie `__Host-crm_sid` (locally `crm_sid`). Max 10 tries / 15 min |
| Who am I, new CSRF token, stages, outcomes | `GET /api/auth/me` → `{user, csrfToken, meta}` |
| Log out | `POST /api/auth/logout` |
| Home numbers | `GET /api/dashboard` |
| Leads, search, due now | `GET /api/leads?q=&stage=&view=due\|hot\|untouched&limit=&offset=` (rows of `due` have `due_group`) |
| One lead with history | `GET /api/leads/:id` |
| Write a call or note | `POST /api/leads/:id/activities` `{type, outcome, notes, next_followup_at}` |
| Change stage, follow-up | `PATCH /api/leads/:id` |
| Send a recording | `POST /api/calls/recordings` multipart: `files`, `phone`, `modified` = JSON array with the call's start in ms |
| Transcript, result, audio | `GET /api/calls/recordings?lead_id=`, `GET /api/calls/recordings/:id`, `.../:id/audio` |
| Wrong lead / try again | `PATCH /api/calls/recordings/:id` `{lead_id}`, `POST .../:id/retry` |
| Ask AI | `POST /api/ai/ask` |

- Every POST/PATCH/DELETE needs the header `X-CSRF-Token`. Send no `Origin` header. 300 requests a minute. Sessions last 7 days: on 401 go to
  login and keep the unsent recordings.
- Roles are enforced by the server; the app only hides what a role cannot do.

### Rules that keep the CRM's numbers right
- **One call = one entry.** Talked, with a recording → only upload it; the server writes the history entry after the analysis. No recording, or
  not picked up (`talkSec == 0`) → only `POST activities` (`type: "call"`, `no_answer` / `busy` / `switched_off`, or what the telecaller chose).
  Never both, or the call counts twice.
- Always send `phone` (the dialled number). If the answer's `lead.id` is not the lead that was opened (same number on two leads), fix it with PATCH.
- Upload the **phone's own recording byte for byte**. The server recognises a file it already has by its hash, so a call that Drive also brings
  is not counted twice. `status: "duplicate"` means success.
- If both recordings exist, send one: the way that Phone check found to have both voices, else the phone's own.
- Do **not** call `/api/leads/:id/call-tap`: it exists for Drive files without a number, and an unused tap keeps the lead in "Due now".
- A number that is on no lead may be a personal call. Do not upload it by itself: ask first.
- The free online transcription takes at most **25 MB per file**. The app's own WAV is 2–11 MB a minute, so convert own recordings to AAC `.m4a`
  (MediaCodec + MediaMuxer, about 64 kbit/s) before sending. Keep two channels when they hold the two voices. Never touch the phone's own file.

## Steps (finish and test each one before the next)
1. **Recording on real phones.** Fix what the owner's report shows. Remove the folder picker (`Prefs.folderUri`, `fromChosenFolder`, the row in
   Check). Own recorder: AAC, clear message when it is off.
2. **Login + sending.** Session cookie and CSRF token encrypted with an Android Keystore key, password never stored. HTTPS only (plain HTTP only in
   debug builds for `10.0.2.2`). A queue that survives no internet, app closed and phone restart (WorkManager, waits longer after each failure);
   each call shows "Bhejna baaki / Bhej diya / Transcript ban raha hai / Result aa gaya". Nothing is deleted on the phone before the server confirmed it.
3. **Leads.** Home, Due now, leads with search and filters, lead page (details, answers, score, history, recordings with transcript and result), one
   tap to call, result sheet after a call that was not recorded, stage and follow-up change.
4. **The rest of daily work:** Ask AI, recordings list, reports, profile and logout. Admin-only screens (import, campaigns, team, keys, Drive) stay on
   the web unless the owner asks.
5. **Release.** R8 and only arm64-v8a + armeabi-v7a (now 37 MB). Keep rules are needed for `shell.RecorderMain` (started by name), libadb,
   Conscrypt and spake2: run the full pairing test on the shrunk build. Signed with the key in `C:\Android\keys`, higher `versionCode`.

## How to work here
- `. /c/Android/env.sh` sets the paths; `bash /c/Android/build.sh` runs the unit tests and builds the signed APK. Emulator: AVD `test`
  (`emulator.exe -avd test -no-window -no-audio -no-snapshot -gpu swiftshader_indirect`). `/c/Android/t.sh` has helpers (tap by text, screenshot, pretend
  call); it writes to an old scratch folder, change `S=` first. The PC has 12 GB memory: stop Gradle before starting the emulator.
- Test against a **local** CRM with made-up leads (HANDOFF §5), from the emulator at `http://10.0.2.2:<port>`. Never test with the live CRM's data.
- New logic without Android classes goes in `core/` with unit tests. Keep the safety rules in `android/README.md`.
- APKs cannot be sent in WhatsApp or chat. What worked: a small page on the home Wi-Fi (Node, one file, right content type), or USB.
- Before finishing: `git diff --stat 7b62a65 -- src public server.js worker scripts tests package.json package-lock.json` must print nothing.
