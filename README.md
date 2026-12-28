# CueFrame

**Post on cue.** CueFrame is a free **Android app** that schedules TikTok videos with **no API keys, no Buffer account, no Accessibility service, no overlay permission and no third-party scheduler**. Choose **Automatic** to post through TikTok Studio at the due time with your TikTok sign-in, or **Remind me** to get a cue and finish in TikTok with native audio or polls. A weekly **next-slot posting plan**, live upload progress, media preflight and safe retries make scheduling faster and more reliable — all from your phone.

Version **2.0.3** fixes the Automatic upload failure. CueFrame no longer depends on Android WebView's file chooser (which cannot open from a background script); it now streams the saved video into TikTok Studio as an injected `File` and fires the same `input`/`change` events as a real file selection. Version 2.0.2 had already removed the optional “TikTok app control” route and its Accessibility/overlay requirements, leaving TikTok Studio as the only Automatic route plus a simple **Phone setup** checklist.

**Website & download:** <https://kelechiomeje02-ai.github.io/CueFrame/>
**Download APK (v2.0.3):** <https://github.com/kelechiomeje02-ai/CueFrame/releases/download/v2.0.3/CueFrame-v2.0.3.apk>
**CueFrame Cloud (Windows & browser):** <https://cueframe-cloud.fly.dev/>
**Source:** <https://github.com/kelechiomeje02-ai/CueFrame>

![CueFrame 2.0.3 for Android — phone setup checklist and weekly posting plan](docs/android-hero.png)

> **Nothing extra to enable.** No Buffer API key, no Accessibility service, no Display-over-other-apps permission and no CueFrame account. CueFrame schedules and posts through TikTok Studio with your own account, or opens TikTok’s share editor for Remind me. Not affiliated with TikTok or Buffer.

---

## CueFrame Cloud (hosted web app)

**<https://cueframe-cloud.fly.dev>** — live now.

CueFrame Cloud is a public multi-user web app for Windows and any browser. A user creates an email/password account, pastes their own Buffer personal API key, chooses a TikTok channel connected in Buffer, uploads a video and picks a publish time. CueFrame Cloud relays the video to Buffer's tus upload service, creates a Buffer custom-scheduled post, then **deletes the temporary upload immediately**. Buffer publishes to TikTok and retries on its own schedule. CueFrame Cloud stores only account data, an encrypted Buffer key and post metadata (caption, due time, channel, Buffer post/asset IDs). It stores **no videos**, no TikTok passwords and no TikTok web sessions.

- **Web users need:** a Buffer account with a TikTok channel connected, and a Buffer API key with `account:read`, `posts:read`, `posts:write` and `assets:write`.
- **Android app stays Buffer-free:** local Automatic/Remind me posting still needs no Buffer account or API key. **Cloud sync between the Android app and CueFrame Cloud is not enabled yet**; each currently keeps its own queue. CueFrame Cloud is for Windows/browser users today.
- **Hosting:** Fly.io app `cueframe-cloud` in San Jose (`sjc`), one shared-CPU 512 MB machine, a 1 GB persistent volume `cueframe_data` at `/data` for SQLite metadata only. No Chromium/Playwright, no server-side TikTok automation, no object storage.
- **MVP limits:** 300 MB per cloud upload (`CUEFRAME_MAX_VIDEO_MB`), Buffer TikTok rules (2,200 caption characters, 5 hashtags), no audience override (Buffer channel defaults), no email verification or password reset yet, in-process rate limiting, no MFA, teams or billing. A public launch should add a durable rate limiter, email verification and password reset.
- **Security:** per-user Buffer keys are Fernet-encrypted at rest with `CUEFRAME_SECRET_KEY`, never returned to the browser and redacted from errors/logs. Session cookies are HttpOnly, Secure and SameSite=Lax; per-session CSRF tokens guard every mutation; the site sends a strict CSP and no CORS headers. Password changes and account deletion require the current password. Details and API summary: [cloud/README.md](cloud/README.md).
- **Verified live (28 December 2026):** `https://cueframe-cloud.fly.dev/healthz` returns OK; the homepage/CSS/JS serve over HTTPS; registration opens the dashboard; an invalid Buffer key is rejected by the real Buffer API with a friendly message; wrong-password account deletion is refused and correct-password deletion removes the account. 12 cloud tests cover auth, CSRF, encrypted keys, validation, Buffer upload/schedule, status refresh, uncertain-create review, cancellation, local deletion and account deletion. **A real Buffer key/channel and a live Buffer-published TikTok post were not available for testing during this build**; the Buffer upload/schedule/status/cancel paths are tested against mocked Buffer responses, while the real Buffer auth endpoint was exercised.

---

## What’s new in 2.0.3

**Fixes “stuck around 1%, then TikTok did not finish receiving the video in time.”**

- **Root cause fixed.** Android WebView refuses to open a file chooser for a JavaScript-triggered file-input click — Chromium logs `File chooser dialog can only be shown with a user activation.` The old uploader set the card to **1%**, clicked TikTok’s **Select videos** / file input, and then waited until its five-minute upload timeout. The file never reached TikTok. A debug WebView probe on the API 37 emulator reproduced this: scripted click → no `onShowFileChooser` and `filesAfterClick=0`; a real tap → `onShowFileChooser` called.
- **No file chooser needed.** `TikTokAutoPoster` now serves the scheduled app-private video on a same-origin `/__cueframe_video__` URL and streams it to the page. `tiktok_auto.js` fetches the video into a `File` with the original filename and MIME type, assigns it to TikTok Studio’s file input through `DataTransfer`, and dispatches `input` + `change` events. The page receives the same events a real file choice produces.
- **Faster, clearer failures.** If TikTok Studio does not react to the file within 20 seconds, CueFrame fails with “TikTok Studio didn't start the upload. Nothing was posted; try again.” instead of sitting at 1% for five minutes. Loading the video and handing it to the page have their own error messages.
- **Diagnostics.** Uploader messages starting with `CueFrame` are written to logcat (`CueFrame prepared video … bytes`, `CueFrame handed … to TikTok Studio`).
- **Verified mechanism.** The WebView probe confirmed: `DataTransfer` assignment produced `files=1` and a `change` event; a same-origin intercepted fetch returned a 250,000-byte video blob as a correctly named `File`; and the full uploader script ran against a mocked TikTok Studio page through upload status, caption verification, audience verification, Post and confirmation. **A real TikTok upload with your own signed-in account is still the final test** — see [Verified behaviour](#verified-behaviour-v203).
- **Unchanged from 2.0.2:** no Accessibility service or overlay permission, same ten permissions, no API keys, no Buffer integration, same 1,101,505-byte APK size, `versionCode 15` / `versionName 2.0.3`.

### Upgrading from 2.0.2

Install 2.0.3 over 2.0.2 with the same signing key (`versionCode 15` > `14`). Queue entries, drafts, posting plan, videos, tags and TikTok sign-in are preserved. Already-scheduled Automatic posts use the fixed uploader automatically. No new permission is requested.

> **Why earlier checks missed it:** previous releases tested the app UI, build, signing and static wiring, but never completed a live upload. The file-chooser activation requirement only shows up when the background uploader actually runs. This release adds a WebView probe, a mocked end-to-end upload test and clearer stage logging.

---

## What changed in 2.0.2

- **No Accessibility service or overlay permission.** `TikTokControlService` and its accessibility configuration were removed. The manifest no longer declares `BIND_ACCESSIBILITY_SERVICE` or requests `SYSTEM_ALERT_WINDOW`, and the installed package requests neither.
- **No “TikTok app control” route.** Automatic posts only through TikTok Studio using the TikTok sign-in you already have in CueFrame. The optional fast route and its two-step Android Settings setup are gone.
- **Easier phone setup.** The old app-control card is replaced by a **Phone setup** card showing **Notifications**, **Alarms & reminders** and **Battery** status. It displays a green **READY** badge when all three are set, or **“N TO FIX”** with direct **Allow / Open** buttons. Battery was previously only prompted on first launch; now you can revisit it any time.
- **Clearer Automatic sign-in rules.** The composer explains when Automatic needs a TikTok sign-in, blocks scheduling without one and scrolls to **Sign in to TikTok**. **Remind me** works without any web sign-in.
- **Smaller APK.** The signed release is **1,101,505 bytes** (about 1.05 MB), down from 1,109,753 bytes in 2.0.1.
- **Kept and polished:** next-slot weekly posting plan, Automatic/Remind me, live upload progress and upload time, media metadata and SHA-256 preflight, safe retries before Post, exact alarms + watchdog, AI Studio and local-only storage.

### Upgrading from 2.0.1

Install 2.0.2 over 2.0.1 with the same signing key (`versionCode 14` > `13`). Your queue, posting plan, videos, tags and TikTok sign-in are preserved. Any old **CueFrame TikTok app control** entry in Android Accessibility settings disappears with the removed service, and no Accessibility or overlay permission remains. Existing Automatic posts continue to use their saved TikTok Studio sign-in. There is no new permission to grant.

---

## Publishing modes

| Mode | How it publishes | Account used | Phone at due time | Best for |
|---|---|---|---|---|
| **Automatic** | Exact alarm → foreground service → TikTok Studio WebView → upload → caption → audience → Post | TikTok signed in inside CueFrame | Online, awake and CueFrame running | Hands-off scheduled posting |
| **Remind me** | Notification and share intent at due time; **you** finish and tap Post in TikTok | Whatever account is signed in to the TikTok app | You open the cue | Trending audio, polls, covers, other native-only TikTok options, longer videos |

Automatic requires a CueFrame TikTok sign-in; Remind me does not. No API key, Accessibility service, overlay permission or CueFrame account is required. The local queue, posting plan, videos and tag list stay on your phone.

---

## How it works

### Automatic — through TikTok Studio on this phone

```
 pick video ─► copy privately + read metadata/SHA-256 ─► local queue
                                                           │
                              composer: caption, audience, plan/date, mode
                                       │
                     ┌─────────────────┴──────────────────┐
                     ▼                                    ▼
              Automatic                             Remind me
       exact alarm + foreground service        cue notification at due time
                     │                                    │
       TikTok Studio WebView (in-app              Open TikTok share editor
       TikTok sign-in; no Accessibility)                  │
                     │                                    ▼
       upload → caption → audience → Post         you add audio/options,
                     │                            tap Post yourself
              result: Posted to TikTok /                │
              Couldn't post / Needs review       result: Opened in TikTok
                                                 (final result is on TikTok)
```

1. **Import.** Android’s document picker returns a video. CueFrame copies it into app-private storage and reads its duration, size, dimensions, codec, frame rate, bitrate and SHA-256. The copy keeps working if the original file moves.
2. **Compose.** Write a caption (up to 4,000 characters), optionally use AI Captioner, add 10 random mutual friends with AI Tag, choose Everyone / Friends / Only you, then choose a time (Next slot or custom) and **Automatic** or **Remind me**.
3. **Schedule.** CueFrame persists the entry before any network work. It registers exact `AlarmManager` alarms (`setAlarmClock` + 30-second watchdog) and starts a low-priority foreground service to wait when Automatic work exists. Scheduling Automatic requires a TikTok sign-in inside CueFrame; the composer explains this before you tap Schedule.
4. **Automatic at the due time.** A partial wake lock is held while uploading. CueFrame loads TikTok Studio in an app-owned WebView using the signed-in web session. Because Android WebView will not open a file chooser for a scripted click, the poster streams the app-private video on a same-origin `/__cueframe_video__` URL; the page fetches it into a `File`, assigns it to Studio’s file input via `DataTransfer` and dispatches `input` + `change`. It then writes the caption through Draft.js, selects and verifies the audience, verifies the caption, presses Studio’s real Post button and waits for confirmation. Live upload percentage is shown on the card. No Accessibility service, screen reading or overlay is used.
5. **Result.** If TikTok Studio confirms **Video published** (or the content page), CueFrame records **Posted to TikTok** and captures a link when the new row can be matched. A failure before Post is **Couldn’t post** and safe to retry. If Post was clicked and confirmation is missing, or the process is interrupted mid-post, the entry becomes **Needs review**.
6. **Remind me.** At the due time the entry becomes **Ready to post**, a high-priority notification appears and tapping it opens TikTok’s share editor with the video and caption. PostActivity copies the caption to the clipboard, cancels the alarm, and marks the entry **Opened in TikTok** — it does not claim the post went live.

---

## Download & install

[**Download CueFrame-v2.0.3.apk**](https://github.com/kelechiomeje02-ai/CueFrame/releases/download/v2.0.3/CueFrame-v2.0.3.apk) — **1,101,505 bytes** (about 1.05 MB), Android 8.0+ (API 26+).

**SHA-256:** `6faae47a2dd36c22dc7d61792fa5baebeaeaa3040621f8af12708160f237527a`

1. Open the download on your Android phone and tap the APK.
2. If asked, allow your browser or file manager to install unknown apps, then confirm.
3. Open **CueFrame**. It walks through the standard Android prompts for notifications, **Alarms & reminders**, and battery-optimisation exemption.
4. Check the **Phone setup** card. Each row shows its status; tap **Allow** or **Open** only for anything not set. When all three are green it reads **READY**.
5. **For Automatic:** tap **Sign in to TikTok** and sign in on TikTok’s own in-app login page. The saved web session uploads through TikTok Studio.
6. **For Remind me:** no TikTok sign-in inside CueFrame is required. You only need notifications and the TikTok app.
7. Add times to the **Posting plan** if you want Next-slot scheduling. Otherwise pick a custom date/time for each post.
8. Pick a video, write or generate a caption, choose audience and mode, then tap **Schedule**. Watch the queue card for progress and the result.

There is **no Buffer API key, no Accessibility service and no overlay permission step**. Install and use the app with just TikTok.

Release details and verification notes: [CueFrame-v2.0.3-release-notes.md](docs/releases/CueFrame-v2.0.3-release-notes.md).

---

## Using CueFrame

### TikTok account

- **Sign in to TikTok** opens TikTok’s own login page in an in-app WebView. CueFrame reads the handle/display name TikTok shows after sign-in and keeps the complete session for Automatic’s TikTok Studio upload. It never creates a password field or sees your password.
- **Automatic requires this sign-in.** The account card, composer hint and Schedule action make that clear. CueFrame checks the signed-in handle again at the due time and stops safely if the account changed.
- **Remind me does not need this sign-in.** It opens TikTok’s share editor and you finish with the TikTok app’s signed-in account.
- **Sign out of TikTok** clears CueFrame’s stored profile and WebView cookies. It does not sign out the TikTok app.

### Phone setup checklist

- The **Keep it on time** card sits under the TikTok account card on the home screen.
- **Notifications** — reminders, results and upload progress. **Allow** opens the Android permission prompt.
- **Alarms & reminders** — exact timing for Automatic and Remind me. **Allow** opens the exact-alarm setting.
- **Battery** — keeps CueFrame running around the due time. When Android shows **Optimized**, **Open** launches the standard “Let app always run in background?” prompt; after allowing it, the card refreshes to **Unrestricted**.
- The badge reads **READY** when all three are satisfied, otherwise **“1 TO FIX”**, **“2 TO FIX”** or **“3 TO FIX”**. Buttons appear only for rows that need action.
- The first-launch walkthrough still prompts notifications, Alarms & reminders and battery automatically. The checklist remains available afterwards if you skip or later change a setting.
- **No Accessibility service, no screen-control permission and no Display-over-other-apps permission are requested.**

### Posting plan

- Pick days (Every day, Weekdays, Weekends, or a single weekday) and a local time, then **Add**. Each time becomes a weekly slot.
- Slots repeat every week in the phone’s local timezone and respect DST. Remove any slot with ×.
- In the composer, **Next slot** chooses the earliest upcoming slot at least two minutes ahead that is not occupied by an active post. The hint shows the next free time. Each slot holds one post.
- **Pick time** keeps a fixed custom time. Changing the plan repacks posts created with Next slot into the new open slots; custom-time posts do not move.
- Removing every slot leaves already-scheduled times untouched. Adding slots again lets future Next-slot posts use them.
- If no slot is free, the composer shows that and asks you to add a slot or pick a custom time.

### Composer and preflight

- **Video:** MP4, MOV, M4V, WebM or AVI, up to 1 GB. CueFrame copies the file privately and records its metadata and SHA-256.
- **Caption:** up to 4,000 characters on both modes. H.264 is highlighted as the fastest, most compatible format; H.265/HEVC and AV1 show a warning.
- **AI Studio:** AI Captioner is a local template-based idea generator (vibes: Surprise me, Chill, Fun, Hype, Aesthetic). AI Tag appends 10 random saved **Mutual friends** handles. You need at least 10 saved handles; add or remove up to 100. No contacts, DMs or follower scraping.
- **Publishing mode:** Automatic or Remind me. The hint and footnote explain exactly what will happen. There is no API-key, Buffer or app-control option.
- **Audience:** Everyone, Friends or Only you; CueFrame sets and verifies this in TikTok Studio for Automatic. For Remind me, finish with the audience setting in TikTok.
- **Timing:** Next slot or custom date/time with +1 hour, +3 hours, tomorrow 9 AM / 7 PM presets. Must be at least two minutes ahead.
- **Save draft:** local only; no alarm.

### Queue states and actions

| State | Meaning | Actions |
|---|---|---|
| **Draft** | Local only. Nothing scheduled. | Edit, Delete |
| **Scheduled** (Automatic) | Exact alarm and foreground service ready. A pre-Post failure may show an automatic retry time. | Edit, Post now, Cancel |
| **Scheduled** (Remind me) | Exact alarm ready; at due time it will cue you and open TikTok. | Edit, Open TikTok, Cancel |
| **Posting to TikTok** | On-device uploader is uploading/writing/verifying/Posting. Live percentage when TikTok reports it. | None — wait |
| **Posted to TikTok** | TikTok Studio confirmed publishing (or its content page). | View on TikTok (if linked), Delete |
| **Couldn’t post** | CueFrame stopped before the irreversible step. Safe to retry. | Retry now, Edit, Delete |
| **Needs review** | Post may have been clicked, or an upload was interrupted. Check TikTok before retrying. | View on TikTok (if linked), Try again (with duplicate warning), Delete |
| **Ready to post** (legacy/fallback) | Manual cue: Android refused a background Automatic start, or legacy entry. | Open TikTok, Snooze 5 min, Edit, Remove |
| **Opened in TikTok** | A Remind me/legacy post was handed to TikTok. CueFrame cannot confirm your final tap. | Open TikTok again, Edit, Remove |
| **Missed** | More than one hour passed before an Automatic/Remind me entry ran. Nothing was published by CueFrame. | Open TikTok / retry, Edit, Delete |

- **Automatic retry:** only before Post, for up to three total attempts: first failure waits 45 seconds, second waits 180 seconds. The card explains that nothing was posted. `not_connected` does not auto-retry.
- **Duplicate safety:** a failure before Post is retried; once Post is clicked, or the process is interrupted while Posting, the entry becomes **Needs review** and is never auto-retried. Manual “Try again” asks for confirmation.
- **Atomic claim:** the service claims a due post from **Scheduled** to **Posting** under the queue lock, so editing the posting plan cannot overwrite an in-flight upload or schedule the same post twice.
- **Delete:** removes only CueFrame’s local entry and copied video. It never deletes anything from TikTok.

---

## Requirements & permissions

| | |
|---|---|
| Phone | Android 8.0 or newer (API 26+) |
| Automatic | TikTok signed in inside CueFrame. Internet at the due time; keep CueFrame running and the phone usable. |
| Remind me | Installed TikTok app to open the editor; notifications allowed. No TikTok web sign-in inside CueFrame needed. |
| Accounts/API keys | **None.** No CueFrame account, no TikTok developer key, no Buffer account or API key. |
| Accessibility / overlay | **None requested.** No Accessibility service, no screen-control permission, no Display over other apps. |
| Notifications | Cue reminders, results and ongoing upload status. |
| Alarms & reminders | Exact timing for Automatic and Remind me. |
| Background | Prompts for battery-optimisation exemption and holds a partial wake lock while uploading. |
| Storage | Only the videos you pick are copied to app-private storage. No broad storage permission. |

Permissions declared: `INTERNET`, `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `USE_FULL_SCREEN_INTENT`, `RECEIVE_BOOT_COMPLETED`, `VIBRATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK`. **No** `SYSTEM_ALERT_WINDOW`, `BIND_ACCESSIBILITY_SERVICE`, contacts, location, storage or account-manager permission. Backup is disabled.

Network endpoints used: **TikTok only** — `www.tiktok.com` and TikTok’s own static/CDN hosts for login, Studio and share flows. CueFrame has no server and contacts no Buffer endpoints.

---

## Limits & honest notes

- **Automatic is UI automation, not a TikTok API.** TikTok can change Studio’s page, require verification, rate-limit uploads or limit posting. If a screen changes, the Studio route can fail. Removing the app-control route means there is no installed-app fallback; **Remind me** remains the reliable manual option and opens TikTok’s share editor with the video and caption ready.
- **Automatic feeds the video to TikTok as an in-page File.** Android WebView blocks the file chooser for scripted clicks, so CueFrame bypasses the system picker: the saved video is streamed to the TikTok Studio page and assigned to its file input. The page must react to `input`/`change` events for the upload to start; the 2.0.3 diagnostics report clearly if it does not. Very large videos are held by the WebView as a page `File` during upload.
- **Remind me is a reminder, not an auto-post.** CueFrame cannot confirm you tapped Post. The card says **Opened in TikTok**, never Posted.
- **No Buffer Cloud or third-party publishing.** The v2.0.0 Buffer experiment was removed in 2.0.1. If you scheduled a post in Buffer using your own account during that release window, manage or cancel it in Buffer directly.
- **No Accessibility or overlay access.** CueFrame cannot read TikTok’s app screens or draw over other apps. It controls only its own TikTok Studio WebView.
- **Account source differs by mode.** Automatic uses CueFrame’s TikTok web sign-in; Remind me opens TikTok’s editor and lets you finish with the app’s account.
- **One video per entry, 1 GB local/copy.** CueFrame does not transcode or split videos. H.264 MP4 under 1080p is the safest, fastest choice.
- **No analytics or view guarantees.** CueFrame does not collect or fetch TikTok analytics and does not promise more reach. Very high-volume or repetitive posting can correlate with low-view posts; aim for original, varied content at a sane cadence.
- **Device/OEM limits still apply.** Aggressive battery savers or OEM task killers can stop scheduled jobs. Use **Post now** after a **Missed** entry.
- **Live end-to-end validation status.** See [Verified behaviour](#verified-behaviour-v203) below.

---

## Security & privacy

- **No API keys or third-party accounts.** The app has no Buffer code, Buffer settings or Buffer network calls in 2.0.3. Only your TikTok session is used.
- **No Accessibility or overlay access.** The Accessibility service and `SYSTEM_ALERT_WINDOW` permission are gone from source and manifest; the app cannot read other apps’ screens or draw over them.
- **Local queue and media.** SharedPreferences in app-private storage plus copied files in app-private `files/videos`. Backup disabled.
- **No CueFrame backend.** No telemetry, ads or accounts. HTTP(S) goes only to TikTok for Automatic/Studio/share. Remind me opens the installed TikTok app.
- **TLS only.** Cleartext traffic is not enabled.
- **Automatic session.** TikTok cookies stay in CueFrame’s own WebView cookie jar. TikTok Studio’s upload document is fetched with those cookies through `TikTokStudioProxy` to add the cross-origin isolation header; rotated cookies are written back.
- **Video hand-off.** The app-private video is exposed only inside the poster WebView on a fixed same-origin path (`/__cueframe_video__`) and only while that preview is running. Other WebViews do not intercept it. No app file paths or arbitrary files are exposed to TikTok.
- **Migration cleanup.** Legacy v2.0.0 Buffer fields are read once to migrate entries and are no longer written back; old Buffer preferences are not used by 2.0.3.
- **Third-party code.** AndroidX WebKit `1.18.0` only (no OkHttp, no Buffer SDK, no analytics SDK).

---

## Build from source (Android)

The Android project is in [`android/`](android/). Requirements: Android SDK compileSdk 37, build-tools 36.0.0, JDK 17, Gradle wrapper 9.9.1.

```powershell
cd android
gradlew.bat assembleDebug
```

For a release build:

```powershell
gradlew.bat assembleRelease
```

The unsigned APK appears in `android/app/build/outputs/apk/release/`. CueFrame’s release key is kept outside the repository; after zipalign and signing with the same key, install/update with ADB or copy to a phone. Version metadata: `versionCode 15`, `versionName 2.0.3`, `minSdk 26`, `targetSdk 33`, dependency `androidx.webkit:webkit:1.18.0`.

### Android source map

| Source | Purpose |
|---|---|
| `MainActivity.java` | Local WebView host/bridge; video picker, metadata/SHA-256 import, destination validation, posting-plan saving/reflow, phone-setup status and settings shortcuts, queue actions, permissions. |
| `LoginActivity.java` | TikTok’s own in-app login WebView; detects handle/nickname and stores session cookies. |
| `TikTokAccountStore.java` | Local handle/nickname storage for the account card and scheduled-account check. |
| `Post.java`, `PostStore.java` | Post model (mode, progress, preflight fields, attempts) and SharedPreferences persistence; weekly plan storage; interrupted-work recovery and legacy Buffer-entry migration; tag storage. |
| `PostingPlan.java` | Weekly recurring slot model and timezone/DST-aware next-available-slot algorithm. |
| `AutoPostService.java` | Foreground `dataSync` worker: atomically claims due Automatic posts and drives the TikTok Studio poster; retries only pre-Post failures; records results and sends notifications. No Accessibility or overlay code. |
| `TikTokAutoPoster.java`, `assets/www/tiktok_auto.js` | Studio WebView automation and DOM steps; same-origin video stream + in-page `File` injection (no file chooser), upload progress, uploadMs, caption/audience verification, Post click, confirmation and best-effort link capture. |
| `TikTokShare.java`, `PostActivity.java`, `CueVideoProvider.java` | Remind me share hand-off, manual cue activity and read-granted video provider. |
| `AlarmScheduler.java`, `ReminderReceiver.java`, `BootReceiver.java`, `NotificationHelper.java` | Exact alarms + watchdogs, due/missed/remind hand-offs, boot/update re-arming, notification channels/results. |
| `TikTokStudioProxy.java`, `WebViewIsolation.java` | Cross-origin isolation header/cookie proxy for TikTok Studio and WebView allowlist. |
| `assets/www/index.html` | Local app UI: TikTok account, Phone setup checklist, posting plan, composer with Automatic/Remind me, preflight and progress, AI Studio, queue. No API-key, Buffer or app-control screen. |
| `res/` | Launcher/notification icons, colors, themes. The former accessibility service config was removed in 2.0.2. |

`BufferClient.java`, `BufferConfig.java` and OkHttp were removed in 2.0.1. `TikTokControlService.java` and `res/xml/tiktok_control_service.xml` were removed in 2.0.2.

---

## Tests

From the repository root with the prepared virtual environment:

```powershell
.venv\Scripts\python.exe -m unittest discover -s tests -v
```

- `tests/test_cueframe.py`: Windows desktop scheduler/UI suite (26 tests).
- `tests/test_mobile_release.py`: static Android 2.0.3 checks (8 tests): version/manifest; no Accessibility service, no overlay permission and no `TikTokControlService`; no Buffer client/key prompt/OkHttp; preflight/retry/post-plan wiring; atomic local claim; legacy migration; Phone setup UI IDs and JavaScript wiring; progress bridge; and the same-origin media stream + `DataTransfer` uploader hand-off (asserting the old file-picker click is gone).
- `tests/test_mobile_ui.py`: headless Chromium interaction tests (8 tests): no Buffer/API/App-control prompt; Phone setup statuses and buttons; Automatic sign-in guard while Remind me schedules without sign-in; Next-slot plan; plan removal; queue progress/actions; and an end-to-end **mock TikTok Studio upload** that proves the script fetches the intercepted video, injects it as a `File` without clicking the file picker, and proceeds through upload status, caption, audience, Post and confirmation. Skips if Playwright/no Chromium is available; the suite locates the installed Playwright Chromium build.
- `tests/test_cloud.py`: CueFrame Cloud tests (12 tests): live-style app routes, registration/login/logout/CSRF, encrypted Buffer key connection, temporary upload deletion (no video in the data directory), caption/extension/size/time validation, Buffer status mapping, uncertain-create review, cancel/delete rules, password change/account deletion, Buffer discovery/error mapping, the GraphQL `createPost` payload, tus upload headers, and no-retry-on-uncertain-mutation.

---

## Verified behaviour (v2.0.3)

Verified on 27 December 2026:

- **Build and signature:** `CueFrame-v2.0.3.apk`, versionName **2.0.3**, versionCode **15**, **1,101,505 bytes**, SHA-256 `6faae47a2dd36c22dc7d61792fa5baebeaeaa3040621f8af12708160f237527a`. Clean release build; `zipalign` + `apksigner` v2/v3 verified.
- **Upload root cause reproduced and fixed:** a debug WebView probe on the API 37 emulator loaded an HTML page with a hidden `input[type=file]` and a scripted `.click()`. Chromium logged `File chooser dialog can only be shown with a user activation.`, `onShowFileChooser` was **not** called and `filesAfterClick` stayed `0`. A real tap on the page button did call `onShowFileChooser`. Assigning a `File` via `DataTransfer` produced `files=1` and a `change` event; a same-origin intercepted fetch returned a 250,000-byte video blob as `injected.mp4` (`video/mp4`, size 250,000). The release uploader no longer clicks TikTok’s file input; it uses this verified injection path.
- **No Accessibility or overlay dependency:** the APK manifest declares only `AutoPostService` as a service and requests no `BIND_ACCESSIBILITY_SERVICE` or `SYSTEM_ALERT_WINDOW`; the installed package reports neither permission and `enabled_accessibility_services` remains `null`. `TikTokControlService.java` and its XML config are absent.
- **No Buffer dependency:** source and APK contain no `BufferClient`/`BufferConfig`, no OkHttp, and the UI contains no Buffer option, card, API-key field or prompt.
- **Automated tests:** **42 tests pass** (`python -m unittest discover -s tests`): 26 Windows desktop scheduler/UI tests, 8 Android static release checks and 8 headless-Chromium UI tests. The UI tests now include a full mock upload through TikTok’s file-input/change, upload-status, caption, visibility, Post and confirmation steps without ever clicking the file picker. The script test also confirms the old `Select videos` click is gone.
- **Current whole-repository suite (includes CueFrame Cloud):** **54 tests pass** — 26 Windows desktop, 8 Android static release, 8 headless UI and 12 CueFrame Cloud tests.
- **JVM posting-plan smoke checks:** next slot, occupied-slot skip, excluded-post reuse, weekly rollover, empty plan, passed-slot rollover and a US DST transition pass.
- **Signed APK on API 37 emulator:** installed and launched on the API 37 emulator (AVD `Medium_Phone_API_37.0`); package reports `versionCode 15`, `versionName 2.0.3`. The release APK contains the new `/__cueframe_video__`/`DataTransfer` uploader and no debug probe. The 2.0.2 UI verification (Phone setup checklist, no Accessibility/overlay, only Automatic + Remind me) still applies; it was run on 27 December 2026 with the `READY` battery flow described in the 2.0.2 notes.

**Not live-tested in this pass:** a real end-to-end upload to a signed-in TikTok account. The exact failure you reported — stuck around 1%, then “TikTok did not finish receiving the video in time” — is explained and fixed at the WebView mechanism level, and the full script passes against a mocked Studio page. TikTok’s live page can still change or challenge uploads; if the first real post fails, the new stage message/logcat lines identify where, and **Remind me** remains available.

---

## Buffer research archive

The research that inspired CueFrame’s next-slot queue, automatic/remind-me split, local media preflight and safe pre-Post retries is kept in [docs/BUFFER_STUDY.md](docs/BUFFER_STUDY.md), with REA 6.10.1 public-frontend evidence in [docs/rea](docs/rea/). **This is research history only:** CueFrame 2.0.3 does not integrate with Buffer, require a Buffer account or API key, or send any data to Buffer.

---

## Windows desktop source

The original **Windows 10/11** app is still in this repository: `app.py`, `scheduler.py`, `tiktok_poster.py`, `templates/`, `static/` and `setup.bat` / `CueFrame.bat`. It is a local Flask UI that drives TikTok Studio through Chrome/Playwright at the due time. It is source-only next to the Android release; the v2.0.3 Android features (posting plan, modes/preflight/progress, Phone setup checklist, in-page video injection) are implemented in the Android app. Desktop source and tests remain valid.

---

## Project map

| Path | Purpose |
|---|---|
| `android/` | Android APK source, Gradle wrapper, WebView UI and automation scripts. |
| `cloud/` | CueFrame Cloud: Flask web app, Buffer client, SQLite, Dockerfile, Fly.io config, cloud README/tests. |
| `docs/index.html` | Public GitHub Pages landing/download site for the APK. |
| `docs/BUFFER_STUDY.md`, `docs/rea/` | Research archive and REA evidence (not a runtime dependency). |
| `docs/releases/` | Per-version release notes. |
| `docs/android-hero.png`, `docs/android-ai.png`, `docs/android-queue.png` | Android app screenshots. |
| `docs/screenshot.png` | Windows desktop source screenshot. |
| `app.py`, `scheduler.py`, `tiktok_poster.py` | Windows desktop app (Chrome/TikTok Studio automation). |
| `templates/`, `static/` | Windows desktop web UI. |
| `tests/` | Windows suite, Android static/headless tests, fakes. |
| `setup.bat`, `CueFrame.bat`, `run_tests.bat` | Windows launchers. |

## Public website

The landing/download page lives in [`docs/index.html`](docs/index.html), published with GitHub Pages from `docs/` on `main`:

**<https://kelechiomeje02-ai.github.io/CueFrame/>**

It is static HTML/CSS (no build step, no tracking, no external fonts) and links to the APK release asset.

The hosted web app lives at **<https://cueframe-cloud.fly.dev/>** and its source/deploy notes are in [`cloud/`](cloud/README.md).
