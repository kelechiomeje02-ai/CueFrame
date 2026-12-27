# CueFrame

**Post on cue.** CueFrame is a free **Android app** that schedules TikTok videos with **no API keys, no Buffer account and no third-party scheduler**. Choose **Automatic** to post from your phone at the due time, or **Remind me** to get a cue and finish in TikTok with native audio or polls. A weekly **next-slot posting plan**, live upload progress, media preflight and safe retries make scheduling faster and more reliable — all from your phone.

Version **2.0.1** removes the Buffer Cloud/API-key experiment from 2.0.0. CueFrame works out of the box with your own TikTok sign-in or TikTok app — nothing else to sign up for.

**Website & download:** <https://kelechiomeje02-ai.github.io/CueFrame/>
**Download APK (v2.0.1):** <https://github.com/kelechiomeje02-ai/CueFrame/releases/download/v2.0.1/CueFrame-v2.0.1.apk>
**Source:** <https://github.com/kelechiomeje02-ai/CueFrame>

![CueFrame 2.0.1 for Android — weekly posting plan and local composer](docs/android-hero.png)

> **No API key needed. Ever.** CueFrame has no Buffer integration and does not ask for a Buffer key. It schedules and posts through TikTok's own surfaces with your own account. There is no CueFrame server. Not affiliated with TikTok or Buffer.

---

## What’s new in 2.0.1

- **Buffer API requirement removed completely.** The Buffer Cloud card, API-key field, Buffer-only publishing option, Buffer client and Buffer config storage are gone. CueFrame no longer ships OkHttp or contacts `api.buffer.com` / `uploads.buffer.com`.
- **Two clear modes only.** Pick **Automatic — post from this phone** or **Remind me — finish in TikTok**. Both work with your TikTok account; Remind me needs no web sign-in inside CueFrame.
- **Smaller APK.** Removing the Buffer client and dependency reduces the download from 1.54 MB to **1.06 MB** (1,109,753 bytes).
- **Clean migration for 2.0.0 test entries.** Any local Buffer Cloud entries are migrated safely: an in-progress staging entry becomes **Couldn't post** (nothing was scheduled remotely), a scheduled entry becomes **Needs review** with a note to check Buffer, and other old entries switch to Automatic. Legacy Buffer fields are cleared and no old key is used. If you ever scheduled a post in Buffer with your own account, manage or cancel it in Buffer directly.
- **Kept and polished:** next-slot weekly posting plan, Automatic/Remind me, live upload progress and upload time, media metadata and SHA-256 preflight, safe retries before Post, exact alarms + watchdog, TikTok app control and AI Studio.
- **No signup wall.** Install, sign in to TikTok if you want Automatic (or use Remind me), add a video and schedule. No Buffer account, no API key, no paid scheduler.

---

## Publishing modes

| Mode | How it publishes | Account used | Phone at due time | Best for |
|---|---|---|---|---|
| **Automatic** | Exact alarm → foreground service → TikTok app (if app control is ON) or TikTok Studio WebView → caption → audience → Post | TikTok signed in inside CueFrame, or the account in the installed TikTok app on the app-control route | Online, awake and CueFrame running | Hands-off scheduled posting |
| **Remind me** | Notification and share intent at due time; **you** finish and tap Post in TikTok | Whatever account is signed in to the TikTok app | You open the cue | Trending audio, polls, covers, other native-only TikTok options, longer videos |

No third option and no API key are required. The local queue, posting plan, videos and tag list stay on your phone.

---

## How it works

### Automatic — on this phone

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
     TikTok app control ON? ──yes──► TikTok app     Open TikTok share editor
              │ no                        │                │
              ▼                           ▼                ▼
      TikTok Studio WebView          tap Post       you add audio/options,
      upload → caption → audience → Post         tap Post yourself
                     │                                    │
              result: Posted /                    result: Opened in TikTok
              Couldn't post / Needs review        (final result is on TikTok)
```

1. **Import.** Android’s document picker returns a video. CueFrame copies it into app-private storage and reads its duration, size, dimensions, codec, frame rate, bitrate and SHA-256. The copy keeps working if the original file moves.
2. **Compose.** Write a caption (up to 4,000 characters), optionally use AI Captioner, add 10 random mutual friends with AI Tag, choose Everyone / Friends / Only you, then choose a time (Next slot or custom) and **Automatic** or **Remind me**.
3. **Schedule.** CueFrame persists the entry before any network work. It registers exact `AlarmManager` alarms (`setAlarmClock` + 30-second watchdog) and starts a low-priority foreground service to wait when Automatic work exists.
4. **Automatic at the due time.** A partial wake lock is held while uploading. If **TikTok app control** is enabled and the TikTok app is installed, CueFrame uses its TikTok-only Accessibility service to fill the app’s caption/audience and tap Post. If that route stops before Post, it falls back to TikTok Studio. Otherwise CueFrame loads TikTok Studio in an app-owned WebView using the signed-in web session, supplies the video via `onShowFileChooser`, writes the caption through Draft.js, selects and verifies the audience, verifies the caption, presses Studio’s real Post button, and waits for its confirmation. Live upload percentage is shown on the card.
5. **Result.** If TikTok Studio confirms **Video published** (or the content page), CueFrame records **Posted to TikTok** and captures a link when the new row can be matched. A failure before Post is **Couldn’t post** and safe to retry. If Post was clicked and confirmation is missing, or the process is interrupted mid-post, the entry becomes **Needs review**.
6. **Remind me.** At the due time the entry becomes **Ready to post**, a high-priority notification appears and tapping it opens TikTok’s share editor with the video and caption. PostActivity copies the caption to the clipboard, cancels the alarm, and marks the entry **Opened in TikTok** — it does not claim the post went live.

---

## Download & install

[**Download CueFrame-v2.0.1.apk**](https://github.com/kelechiomeje02-ai/CueFrame/releases/download/v2.0.1/CueFrame-v2.0.1.apk) — **1,109,753 bytes** (about 1.06 MB), Android 8.0+ (API 26+).

**SHA-256:** `6a7a2a4b392874b230246f2ac9a96c65303655c1523d908f2fe057f58465a29f`

1. Open the download on your Android phone and tap the APK.
2. If asked, allow your browser or file manager to install unknown apps, then confirm.
3. Open **CueFrame** and approve the notification, **Alarms & reminders**, and battery-optimisation prompts.
4. **For Automatic:** tap **Sign in to TikTok** and sign in on TikTok’s own in-app login page. The saved web session uploads through TikTok Studio. Optionally enable **TikTok app control** for the installed-app route.
5. **For Remind me:** no TikTok sign-in inside CueFrame is required. You can schedule immediately once notifications are allowed.
6. Add times to the **Posting plan** if you want Next-slot scheduling. Otherwise pick a custom date/time for each post.
7. Pick a video, write or generate a caption, choose audience and mode, then tap **Schedule**. Watch the queue card for progress and the result.

There is **no Buffer API key step**. Install and use the app without connecting any third-party service.

Release details and verification notes: [CueFrame-v2.0.1-release-notes.md](docs/releases/CueFrame-v2.0.1-release-notes.md).

---

## Using CueFrame

### TikTok account and TikTok app control

- **Sign in to TikTok** opens TikTok’s own login page in an in-app WebView. CueFrame reads the handle/display name TikTok shows after sign-in and keeps the complete session for the Automatic/TikTok Studio route. It never creates a password field or sees your password.
- **Sign out of TikTok** clears CueFrame’s stored profile and WebView cookies. It does not sign out the TikTok app.
- **TikTok app control** is the optional Automatic fast route. It requires the installed TikTok app, CueFrame’s TikTok-only Accessibility service and Display over other apps. The service only scans while a CueFrame post job is active, never handles Android permission dialogs and cannot read other apps. Posts on this route use the TikTok account signed in to the installed app. If it fails before Post, CueFrame falls back to TikTok Studio.
- **Remind me does not use this web session.** It opens TikTok’s share editor and you finish with the TikTok app’s signed-in account.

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
- **Publishing mode:** Automatic or Remind me. The hint and footnote explain exactly what will happen. There is no API-key or Buffer option.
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
| Automatic | TikTok signed in inside CueFrame (web session). Optional installed TikTok app + TikTok app control permissions. Internet at the due time; keep CueFrame running and phone usable. |
| Remind me | Installed TikTok app to open the editor; notifications allowed. No TikTok web sign-in inside CueFrame needed. |
| Accounts/API keys | **None.** No CueFrame account, no TikTok developer key, no Buffer account or API key. |
| Notifications | Cue reminders, results and ongoing upload status. |
| Alarms & reminders | Exact timing for Automatic and Remind me. |
| Background | Prompts for battery-optimisation exemption and holds a partial wake lock while uploading. |
| TikTok app control (optional) | CueFrame TikTok-only Accessibility service + Display over other apps. Restricted to TikTok packages and active while a CueFrame post job runs. |
| Storage | Only the videos you pick are copied to app-private storage. No broad storage permission. |

Permissions declared: `INTERNET`, `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `USE_FULL_SCREEN_INTENT`, `RECEIVE_BOOT_COMPLETED`, `VIBRATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK`, `SYSTEM_ALERT_WINDOW` (only TikTok app control). No contacts, location, storage or account-manager permission. Backup is disabled.

Network endpoints used: **TikTok only** — `www.tiktok.com` and TikTok’s own static/CDN hosts for login, Studio and share flows. CueFrame has no server and contacts no Buffer endpoints.

---

## Limits & honest notes

- **Automatic is UI automation, not a TikTok API.** TikTok can change Studio’s page or the app’s screens, require verification, rate-limit uploads or limit posting. If a screen changes, a route can fail. Automatic’s result is based on TikTok Studio/confirmation; a direct link is best-effort.
- **Remind me is a reminder, not an auto-post.** CueFrame cannot confirm you tapped Post. The card says **Opened in TikTok**, never Posted.
- **No Buffer Cloud or third-party publishing.** The v2.0.0 Buffer experiment was removed in 2.0.1. If you scheduled a post in Buffer using your own account during that release window, manage or cancel it in Buffer; CueFrame no longer has access to it and never stores a Buffer key.
- **Account source differs by mode.** Automatic uses CueFrame’s TikTok web sign-in (or installed-app account when app control is ON). Remind me opens TikTok’s editor and lets you finish with the app’s account. CueFrame stops an Automatic Studio schedule if the CueFrame account switches.
- **One video per entry, 1 GB local/copy.** CueFrame does not transcode or split videos. H.264 MP4 under 1080p is the safest, fastest choice.
- **No analytics or view guarantees.** CueFrame does not collect or fetch TikTok analytics and does not promise more reach. Very high-volume or repetitive posting can correlate with low-view posts; aim for original, varied content at a sane cadence.
- **Device/OEM limits still apply.** Aggressive battery savers or OEM task killers can stop scheduled jobs. Use **Post now** after a **Missed** entry.
- **Live end-to-end validation status.** See [Verified behaviour](#verified-behaviour-v201) below.

---

## Security & privacy

- **No API keys or third-party accounts.** The app has no Buffer code, Buffer settings or Buffer network calls in 2.0.1. Only your TikTok session is used.
- **Local queue and media.** SharedPreferences in app-private storage plus copied files in app-private `files/videos`. Backup disabled.
- **No CueFrame backend.** No telemetry, ads or accounts. HTTP(S) goes only to TikTok for Automatic/Studio/share. Remind me opens the installed TikTok app.
- **TLS only.** Cleartext traffic is not enabled.
- **Automatic session.** TikTok cookies stay in CueFrame’s own WebView cookie jar. TikTok Studio’s upload document is fetched with those cookies through `TikTokStudioProxy` to add the cross-origin isolation header; rotated cookies are written back.
- **TikTok app control.** Accessibility is restricted to TikTok packages, scans only during a CueFrame job, and does not handle Android permission dialogs. It uses the TikTok app’s signed-in account.
- **Migration cleanup.** Legacy v2.0.0 Buffer fields are read once to migrate entries and are no longer written back; old Buffer preferences are not used by 2.0.1.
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

The unsigned APK appears in `android/app/build/outputs/apk/release/`. CueFrame’s release key is kept outside the repository; after zipalign and signing with the same key, install/update with ADB or copy to a phone. Version metadata: `versionCode 13`, `versionName 2.0.1`, `minSdk 26`, `targetSdk 33`, dependency `androidx.webkit:webkit:1.18.0`.

### Android source map

| Source | Purpose |
|---|---|
| `MainActivity.java` | Local WebView host/bridge; video picker, metadata/SHA-256 import, destination validation, posting-plan saving/reflow, queue actions, permissions. |
| `LoginActivity.java` | TikTok’s own in-app login WebView; detects handle/nickname and stores session cookies. |
| `TikTokAccountStore.java` | Local handle/nickname storage for the account card and scheduled-account check. |
| `Post.java`, `PostStore.java` | Post model (mode, progress, preflight fields, attempts) and SharedPreferences persistence; weekly plan storage; interrupted-work recovery and legacy Buffer-entry migration; tag storage. |
| `PostingPlan.java` | Weekly recurring slot model and timezone/DST-aware next-available-slot algorithm. |
| `AutoPostService.java` | Foreground `dataSync` worker: atomically claims due Automatic posts, drives the TikTok app/Studio, retries only pre-Post failures, records results, sends notifications. |
| `TikTokAutoPoster.java`, `assets/www/tiktok_auto.js` | Studio WebView automation and DOM steps; upload progress, uploadMs, caption/audience verification, Post click, confirmation and best-effort link capture. |
| `TikTokControlService.java`, `TikTokShare.java`, `PostActivity.java`, `CueVideoProvider.java` | Optional TikTok-app Accessibility controller, read-granted video provider, share hand-off and manual Remind me activity. |
| `AlarmScheduler.java`, `ReminderReceiver.java`, `BootReceiver.java`, `NotificationHelper.java` | Exact alarms + watchdogs, due/missed/remind hand-offs, boot/update re-arming, notification channels/results. |
| `TikTokStudioProxy.java`, `WebViewIsolation.java` | Cross-origin isolation header/cookie proxy for TikTok Studio and WebView allowlist. |
| `assets/www/index.html` | Local app UI: TikTok account, TikTok app control, posting plan, composer with Automatic/Remind me, preflight and progress, AI Studio, queue. No API-key or Buffer screen. |
| `res/` | Launcher/notification icons, colors, strings, themes, Accessibility config. |

`BufferClient.java`, `BufferConfig.java` and OkHttp were removed in 2.0.1.

---

## Tests

From the repository root with the prepared virtual environment:

```powershell
.venv\Scripts\python.exe -m unittest discover -s tests -v
```

- `tests/test_cueframe.py`: Windows desktop scheduler/UI suite.
- `tests/test_mobile_release.py`: static Android 2.0.1 checks (version, manifest, no Buffer client/key prompt/OkHttp, preflight/retry/post-plan wiring, atomic local claim, legacy migration, UI IDs, JS progress bridge).
- `tests/test_mobile_ui.py`: headless Chromium interaction tests against the Android HTML with a stubbed native bridge (no Buffer/API prompt, Next-slot plan, plan removal, Automatic payload/preflight, Remind me scheduling, queue progress/actions). Skips if Playwright/no Chromium is available; the suite locates the installed Playwright Chromium build.

---

## Verified behaviour (v2.0.1)

Verified on 27 December 2026:

- **Build and signature:** `CueFrame-v2.0.1.apk`, versionName **2.0.1**, versionCode **13**, **1,109,753 bytes**, SHA-256 `6a7a2a4b392874b230246f2ac9a96c65303655c1523d908f2fe057f58465a29f`. `zipalign` + `apksigner` v2/v3 verified.
- **No Buffer dependency:** source and APK contain no `BufferClient`/`BufferConfig`, no OkHttp, and the UI contains no Buffer option, card, API-key field or prompt.
- **Automated tests:** **37 tests pass** (`python -m unittest discover -s tests`): 26 Windows desktop scheduler/UI tests, 6 Android static release checks and 5 headless-Chromium UI tests. The UI tests verify Automatic and Remind me, next-slot plan addition/removal, media metadata, progress and queue actions.
- **JVM posting-plan smoke checks:** next slot, occupied-slot skip, excluded-post reuse, weekly rollover, empty plan, passed-slot rollover and a US DST transition pass.
- **Signed APK on API 37 emulator:** installed and launched on the API 37 emulator (AVD `Medium_Phone_API_37.0`). The home screen renders the new “No API keys, no third-party scheduler” copy with no Buffer card, and the composer’s Publishing mode selector offers only Automatic and Remind me. Next-slot timing resolves against the posting plan. No Buffer key or live TikTok session is used by the app.

**Not live-tested in this pass:** a new end-to-end Automatic TikTok publish from a valid session, a live native TikTok-app post, and actual view counts/latency. Treat Automatic as best-effort UI automation of TikTok’s current surfaces until you complete a supervised test post with your own account.

---

## Buffer research archive

The research that inspired CueFrame’s next-slot queue, automatic/remind-me split, local media preflight and safe pre-Post retries is kept in [docs/BUFFER_STUDY.md](docs/BUFFER_STUDY.md), with REA 6.10.1 public-frontend evidence in [docs/rea](docs/rea/). **This is research history only:** CueFrame 2.0.1 does not integrate with Buffer, require a Buffer account or API key, or send any data to Buffer.

---

## Windows desktop source

The original **Windows 10/11** app is still in this repository: `app.py`, `scheduler.py`, `tiktok_poster.py`, `templates/`, `static/` and `setup.bat` / `CueFrame.bat`. It is a local Flask UI that drives TikTok Studio through Chrome/Playwright at the due time. It is source-only next to the Android release; the v2.0.1 Android features (posting plan, modes/preflight/progress) are implemented in the Android app. Desktop source and tests remain available.

---

## Project map

| Path | Purpose |
|---|---|
| `android/` | Android APK source, Gradle wrapper, WebView UI and automation scripts. |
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
