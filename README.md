# CueFrame

**Post on cue.** CueFrame is a free **Android app** that schedules TikTok videos and gives you three honest ways to publish them: **Automatic** on your phone, **Remind me** to finish in TikTok, or optional **Buffer Cloud** that uploads your video ahead of time and lets Buffer publish to your linked TikTok channel — even if your phone is offline at the due time.

Version **2.0.0** is a ground-up publishing-pipeline upgrade based on a study of Buffer’s public help centre, API documentation and engineering notes. It adds an upload-first cloud route, a Buffer-style next-slot posting plan, upload progress, richer preflight checks, safe retries before Post, and more truthful queue states. See [the Buffer study](docs/BUFFER_STUDY.md) for the research and source links.

**Website & download:** <https://kelechiomeje02-ai.github.io/CueFrame/>
**Download APK (v2.0.0):** <https://github.com/kelechiomeje02-ai/CueFrame/releases/download/v2.0.0/CueFrame-v2.0.0.apk>
**Source:** <https://github.com/kelechiomeje02-ai/CueFrame>

![CueFrame 2.0 for Android — Buffer Cloud connection, weekly posting plan and composer](docs/android-hero.png)

> **Three routes, three account sources.** Automatic uses the TikTok session signed in inside CueFrame (or the account signed in to the installed TikTok app when app control is ON). Remind me hands the video to TikTok’s share editor for your final tap. Buffer Cloud uses the TikTok channel connected to your own Buffer workspace and requires your own Buffer API key. CueFrame has no server and is not a TikTok API integration. Not affiliated with TikTok or Buffer.

---

## What’s new in 2.0.0

- **Buffer Cloud — optional upload-first fast lane.** Connect your own Buffer API key and choose a TikTok channel that is already connected in Buffer. When you schedule a Buffer Cloud post, CueFrame immediately uploads the video to Buffer’s tus upload service in resumable 48 MB parts (smaller videos in one request), verifies the ready asset, and creates the scheduled post with Buffer’s GraphQL API. Buffer then publishes at the due time on its own servers.
- **Next-slot weekly posting plan.** Add recurring daily, weekday, weekend or day-specific times. **Next slot** fills the earliest open time, one post per slot. Overlapping or past slots roll forward automatically; custom date/time posts stay pinned. Changing the plan repacks queued local posts into the new open slots.
- **Publish routes in the composer.** Choose **Automatic**, **Remind me**, or **Buffer Cloud**. Remind me is first-class and does not need a TikTok web sign-in: at the due time CueFrame raises a notification and opens TikTok’s share editor so you can use trending audio, polls or other native features before your final tap.
- **Upload progress and timing.** Queue cards show route badges, a live upload progress bar and percentage, and how long the upload took. Buffer Cloud also shows the remote status and lets you sync/cancel it.
- **Buffer-grade media preflight.** Import reads duration, display dimensions, video/audio codec, frame rate, bitrate and SHA-256 locally. CueFrame checks Buffer’s TikTok limits before uploading: 1 GB, 3 seconds–10 minutes, at least 360 × 360 px, 2,200 caption characters and five hashtags. It warns about H.265/HEVC, AV1, above 15 Mbps, above 1080p and above 60 fps.
- **Safer local uploads.** A failure **before** Post is clicked is retried automatically with 45-second and 180-second delays (maximum three attempts total). Once Post is clicked, CueFrame never retries automatically; uncertain outcomes become **Needs review**. Account/sign-in failures do not auto-retry.
- **Interruption-safe Buffer staging.** A new Buffer upload has its own persisted **Uploading to Buffer** state. If the process dies before any asset is ready, it becomes **Couldn't post** and is safe to retry. If it dies after the asset ID is saved (while Buffer may have created the remote post), it becomes **Needs review** so you check Buffer before retrying.
- **Remote status checks.** Buffer Cloud posts schedule a local check at the due time and poll Buffer’s post status (60-second then 5-minute rechecks while pending). **Posted to TikTok** for a Cloud post means Buffer reported it **sent to TikTok**; give TikTok a moment if it is not visible yet.
- **Better cancellation and account safety.** Cancelling a scheduled Buffer Cloud post deletes the remote Buffer post first and only then returns the local entry to Drafts. CueFrame refuses to edit a live Buffer schedule until it is cancelled, and refuses to delete a scheduled remote post without cancelling it first.
- **Everything from 1.5.0 remains:** in-app TikTok sign-in, TikTok app control fast route, exact alarms, alarm-clock priority, watchdog and overdue recovery, refresh, AI Captioner, AI Tag (10 random saved mutual friends), drafts, audience selector, notifications and locally stored queue/tag list.

---

## Publishing routes

| Route | How it publishes | Account used | Phone at due time | Best for |
|---|---|---|---|---|
| **Automatic** | Exact alarm → foreground service → TikTok app (if app control is ON) or TikTok Studio WebView → caption → audience → Post | TikTok signed in inside CueFrame, or the account in the installed TikTok app on the app-control route | Online, awake and CueFrame running | Hands-off scheduled posting |
| **Remind me** | Notification and share intent at due time; **you** finish and tap Post in TikTok | Whatever account is signed in to the TikTok app | You open the cue | Trending audio, polls, covers, other native-only TikTok options, longer videos |
| **Buffer Cloud** | CueFrame uploads now in resumable parts → `createPost` with exact UTC time → Buffer publishes from its servers | TikTok channel connected in your Buffer workspace | Not required once Buffer confirms the schedule | Uploading ahead of time and publishing even when the phone is offline |

Buffer Cloud is **optional**. Its API key is stored only in CueFrame’s private app storage. If you disconnect Buffer, already-scheduled Buffer posts keep publishing remotely; CueFrame simply stops seeing their status and cannot cancel them locally.

---

## How it works

### Automatic and Remind me — on this phone

```
 pick video ─► copy privately + read metadata/SHA-256 ─► local queue
                                                           │
                             composer: caption, audience, plan/date, route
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

1. **Import.** Android’s document picker returns a video. CueFrame copies it into app-private storage and reads its metadata. The copy keeps working if the original file moves.
2. **Compose.** Write a caption (up to 4,000 characters for on-device routes), optionally use AI Captioner, add 10 random mutual friends with AI Tag, choose Everyone / Friends / Only you, then choose a time (Next slot or custom) and a publish route.
3. **Schedule.** CueFrame persists the entry before any network work. Automatic and Remind me use exact `AlarmManager` alarms (`setAlarmClock` + 30-second watchdog) and a foreground waiting service. Buffer Cloud is described below.
4. **Automatic at the due time.** A partial wake lock is held while uploading. If **TikTok app control** is enabled and the TikTok app is installed, CueFrame uses its TikTok-only Accessibility service to fill the app’s caption/audience and tap Post. If that route stops before Post, it falls back to TikTok Studio. Otherwise CueFrame loads TikTok Studio in an app-owned WebView using the signed-in web session, supplies the video via `onShowFileChooser`, writes the caption through Draft.js, selects and verifies the audience, verifies the caption, presses Studio’s real Post button, and waits for its confirmation.
5. **Result.** If TikTok Studio confirms **Video published** (or the content page), CueFrame records **Posted to TikTok** and captures a link when the new row can be matched. A failure before Post is **Couldn’t post** and safe to retry. If Post was clicked and confirmation is missing, or the process is interrupted mid-post, the entry becomes **Needs review**.
6. **Remind me.** At the due time the entry becomes **Ready to post**, a high-priority notification appears and tapping it opens TikTok’s share editor with the video and caption. PostActivity copies the caption to the clipboard, cancels the alarm, and marks the entry **Opened in TikTok** — it does not claim the post went live.

### Buffer Cloud — upload now, publish later

```
 pick video + Buffer route ─► media preflight ─► local entry: staging
                                                     │
                                  foreground worker: Buffer tus upload
                                  ≤48 MB one POST; larger files in 48 MB parts
                                  drops resume from HEAD Upload-Offset
                                                     │
                                           ready asset id returned
                                                     │
                         Buffer GraphQL createPost(customScheduled, UTC dueAt)
                                                     │
                               Buffer confirms: scheduled (or sending)
                                                     │
                         local entry: Scheduled via Buffer (phone can go offline)
                                                     │
                                  Buffer’s servers publish at due time
                                                     │
                                  local check: Buffer sent → Posted to TikTok
```

1. **Connect Buffer (once).** In Buffer, connect your TikTok channel. In Buffer’s API settings create an API key with `account:read`, `posts:read`, `posts:write` and `assets:write`. Paste it into CueFrame’s **Buffer Cloud** card and tap Connect Buffer. CueFrame reads your workspaces and TikTok channels; if there is one healthy channel it links it, otherwise you choose.
2. **Upload immediately.** Scheduling a Buffer Cloud post validates the caption/hashtags/video against Buffer’s TikTok rules, saves the entry as **Uploading to Buffer**, and starts a foreground upload worker. The card shows progress.
3. **Store, then schedule.** A video of 48 MB or less goes with one tus POST. Larger videos are initialized and uploaded in 48 MB PATCH parts; if a connection drops, CueFrame queries `HEAD Upload-Offset` and continues from Buffer’s offset. Upload transfers/reads use bounded backoff for 429/5xx. Only after Buffer returns a ready video asset does CueFrame create the scheduled post by asset ID — never by a temporary file link. If the upload finishes less than two minutes before the chosen time, CueFrame stops before `createPost` and asks you to edit the post and choose a new time; it does not send an expired schedule.
4. **Remote publish.** Buffer receives `mode: customScheduled`, `schedulingType: automatic`, the UTC due time, caption, video asset ID and TikTok disclosure metadata. Once confirmed, the local card becomes **Scheduled** and Buffer owns the due-time publishing. CueFrame schedules a local status check, not a local upload.
5. **Status and duplicate safety.** At/after the due time CueFrame asks Buffer for the post status. Buffer’s `sent` becomes **Posted to TikTok** with the message that TikTok may still be processing visibility. Buffer `error` becomes **Couldn’t post** with Buffer’s reason. A network hiccup checking status leaves the post Scheduled and retries later. Buffer’s `createPost` and cancellation mutations have no idempotency key, so CueFrame never resends one after an ambiguous network/5xx outcome: an unknown create becomes **Needs review**, and an unknown cancel asks you to Sync result and check Buffer. A post deleted in Buffer (NOT_FOUND) becomes **Needs review** locally so you can safely delete the stale entry.

Full details, Buffer sources and the feature-by-feature mapping: [docs/BUFFER_STUDY.md](docs/BUFFER_STUDY.md).

We also ran the **REA 6.10.1** CLI (`analyze-web-bundle`) against Buffer’s public homepage and login redirect. It parsed 21 and 49 public scripts respectively; the auth client was partial due to a large-script timeout, and the inspected endpoint views were empty. This was a bounded inspection of public front ends only — not a backend decompilation and not an authenticated bypass. The Evidence JSON is kept in [`docs/rea/`](docs/rea/), and the limits are documented in the study.

---

## Download & install

[**Download CueFrame-v2.0.0.apk**](https://github.com/kelechiomeje02-ai/CueFrame/releases/download/v2.0.0/CueFrame-v2.0.0.apk) — **1,540,008 bytes**, Android 8.0+ (API 26+).

**SHA-256:** `79274fbff7035820e56167a83c15aa4e561268c8798bc8acc3db65724162f42c`

1. Open the download on your Android phone and tap the APK.
2. If asked, allow your browser or file manager to install unknown apps, then confirm.
3. Open **CueFrame** and approve the notification, **Alarms & reminders**, and battery-optimisation prompts. They are needed for **Automatic** posts. Remind me needs notifications; Buffer Cloud publishes remotely but notifications show upload/schedule confirmation.
4. **For Automatic only:** tap **Sign in to TikTok** and sign in on TikTok’s own in-app login page. The saved web session uploads through TikTok Studio. Optionally enable **TikTok app control** for the installed-app route.
5. **For Remind me:** no TikTok sign-in inside CueFrame is required. You can schedule immediately once notifications are allowed.
6. **For Buffer Cloud (optional):** connect TikTok in Buffer, create an API key with `account:read`, `posts:read`, `posts:write` and `assets:write`, then enter it in the Buffer Cloud card. CueFrame does not create a Buffer account or connect your TikTok to Buffer for you.
7. Add times to the **Posting plan** if you want Next-slot scheduling. Otherwise pick a custom date/time for each post.
8. Pick a video, write or generate a caption, choose audience if applicable, choose a route, then tap **Schedule**. Watch the queue card for progress and the result.

Release details and verification notes: [CueFrame-v2.0.0-release-notes.md](docs/releases/CueFrame-v2.0.0-release-notes.md).

---

## Using CueFrame

### TikTok account and TikTok app control

- **Sign in to TikTok** opens TikTok’s own login page in an in-app WebView. CueFrame reads the handle/display name TikTok shows after sign-in and keeps the complete session for the Automatic/TikTok Studio route. It never creates a password field or sees your password.
- **Sign out of TikTok** clears CueFrame’s stored profile and WebView cookies. It does not sign out the TikTok app.
- **TikTok app control** is the optional Automatic fast route. It requires the installed TikTok app, CueFrame’s TikTok-only Accessibility service and Display over other apps. The service only scans while a CueFrame post job is active, never handles Android permission dialogs and cannot read other apps. Posts on this route use the TikTok account signed in to the installed app. If it fails before Post, CueFrame falls back to TikTok Studio.
- **Remind me and Buffer Cloud do not use this web session.** Each route’s account source is shown in the route description.

### Buffer Cloud card

- Paste a Buffer personal API key (not your password). CueFrame checks the key only by reading workspaces/channels and then links a TikTok channel.
- API key scopes needed: `account:read` for workspaces and channels, `posts:read` for Buffer status checks, `posts:write` for scheduling/cancellation, and `assets:write` for uploads. The key is account-wide in Buffer; CueFrame shows only workspaces/TikTok channels returned by your key.
- Multi-channel accounts show a radio list. Channels needing reconnect, locked channels, paused queues or channels your Buffer user cannot schedule for are marked with the issue and cannot be selected.
- **Disconnect Buffer** deletes the stored key and link. Remote Buffer posts already created are not deleted and keep publishing. To cancel one, reconnect and use Cancel, or cancel it inside Buffer.

### Posting plan

- Pick days (Every day, Weekdays, Weekends, or a single weekday) and a local time, then **Add**. Each time becomes a weekly slot.
- Slots repeat every week in the phone’s local timezone and respect DST. Remove any slot with ×.
- In the composer, **Next slot** chooses the earliest upcoming slot at least two minutes ahead that is not occupied by an active post. The hint shows the next free time. Each slot holds one post.
- **Pick time** keeps a fixed custom time. Changing the plan repacks posts created with Next slot into the new open slots; custom-time posts do not move.
- Removing every slot leaves already-scheduled times untouched. Adding slots again lets future Next-slot posts use them.
- If no slot is free, the composer shows that and asks you to add a slot or pick a custom time.

### Composer and preflight

- **Video:** MP4, MOV, M4V, WebM or AVI, up to 1 GB. CueFrame copies the file privately and records its metadata and SHA-256.
- **Caption:** up to 4,000 characters for Automatic/Remind me. Buffer Cloud limits the caption to 2,200 characters and five hashtags; the counter and helper text switch to those limits when you select the Buffer route.
- **AI Studio:** AI Captioner is a local template-based idea generator (vibes: Surprise me, Chill, Fun, Hype, Aesthetic). AI Tag appends 10 random saved **Mutual friends** handles. You need at least 10 saved handles; add or remove up to 100. No contacts, DMs or follower scraping.
- **Publish route:** Automatic, Remind me or Buffer Cloud. The footnote and schedule button label explain exactly what will happen for the selected route.
- **Audience:** Everyone, Friends or Only you for routes that set it in TikTok Studio. Buffer Cloud uses Buffer’s TikTok defaults and only sends caption, video, due time and disclosure defaults.
- **Timing:** Next slot or custom date/time with +1 hour, +3 hours, tomorrow 9 AM / 7 PM presets. Must be at least two minutes ahead.
- **Save draft:** local only; no alarm or upload.

### Queue states and actions

| State | Meaning | Actions |
|---|---|---|
| **Draft** | Local only. Nothing scheduled or uploaded. | Edit, Delete |
| **Uploading to Buffer** (`staging`) | CueFrame is uploading to Buffer, or has uploaded the asset and is waiting for Buffer to confirm the scheduled post. Shows progress. | None while working |
| **Scheduled** (Automatic) | Exact alarm and foreground service ready. A pre-Post failure may show an automatic retry time. | Edit, Post now, Cancel |
| **Scheduled** (Remind me) | Exact alarm ready; at due time it will cue you and open TikTok. | Edit, Open TikTok, Cancel |
| **Scheduled** (Buffer Cloud) | Buffer confirmed the remote schedule. Phone may be offline later. | Sync result, Cancel |
| **Posting to TikTok** | On-device uploader is uploading/writing/verifying/POSTING. Live percentage when TikTok reports it. | None — wait |
| **Posted to TikTok** | Automatic: TikTok Studio confirmed publishing. Buffer Cloud: Buffer reported **sent** to TikTok. | View on TikTok (if linked), Delete |
| **Couldn’t post** | CueFrame stopped before the irreversible step. Safe to retry unless the card says it will retry automatically. Buffer Cloud entries that never created a remote post can Retry now; Buffer failures after publish require editing/rescheduling. | Retry now, Edit, Delete (route-dependent) |
| **Needs review** | Post may have been clicked, an upload was interrupted, or Buffer may have received a schedule request without confirmation. | View/Check Buffer, Try again (Automatic only, with duplicate warning), Delete |
| **Ready to post** (legacy/fallback) | Manual cue: Android refused a background Automatic start or legacy entry. | Open TikTok, Snooze 5 min, Edit, Remove |
| **Opened in TikTok** | A Remind me/legacy post was handed to TikTok. CueFrame cannot confirm your final tap. | Open TikTok again, Edit, Remove |
| **Missed** | More than one hour passed before an Automatic/Remind me entry ran. Nothing was published by CueFrame. | Open TikTok / retry, Edit, Delete |

- **Automatic retry:** only before Post, for up to three total attempts: first failure waits 45 seconds, second waits 180 seconds. The card explains that nothing was posted. `not_connected` does not auto-retry.
- **Buffer Cloud uncertainty:** if `createPost` times out or returns an unexpected server/proxy error after being sent, the entry becomes **Needs review**; CueFrame will not retry and risk a duplicate remote post. Check Buffer first.
- **Delete:** local entries and CueFrame’s video copy only. It never deletes a published TikTok video. A scheduled Buffer Cloud post must be cancelled first so the remote post is removed too.

---

## Requirements & permissions

| | |
|---|---|
| Phone | Android 8.0 or newer (API 26+) |
| Automatic | TikTok signed in inside CueFrame (web session). Optional installed TikTok app + TikTok app control permissions. Internet at the due time; keep CueFrame running and phone usable. |
| Remind me | Installed TikTok app to open the editor; notifications allowed. No TikTok web sign-in inside CueFrame needed. |
| Buffer Cloud (optional) | Your own Buffer account with a TikTok channel connected in Buffer and an API key having `account:read`, `posts:read`, `posts:write` and `assets:write`. Internet for upload/schedule/status checks. Phone can be offline after Buffer confirms the schedule. |
| Notifications | Upload/schedule confirmation, cue reminders, results, ongoing upload status. |
| Alarms & reminders | Exact timing for Automatic and Remind me. Buffer Cloud only uses an inexact local status check; it does not need exact alarms to publish. |
| Background | Automatic prompts for battery-optimisation exemption and holds a partial wake lock while uploading. Buffer Cloud runs its upload in a foreground service with a wake lock while active. |
| TikTok app control (optional) | CueFrame TikTok-only Accessibility service + Display over other apps. Restricted to TikTok packages and active while a CueFrame post job runs. |
| Storage | Only the videos you pick are copied to app-private storage. No broad storage permission. |

Permissions declared: `INTERNET`, `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `USE_FULL_SCREEN_INTENT`, `RECEIVE_BOOT_COMPLETED`, `VIBRATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK`, `SYSTEM_ALERT_WINDOW` (only TikTok app control). No contacts, location, storage or account-manager permission. Backup is disabled.

Network endpoints used:
- `www.tiktok.com` and TikTok’s own static/CDN hosts for Automatic/Remind me login, Studio and share flows.
- `api.buffer.com`, `uploads.buffer.com` and other Buffer hosts only when you connect Buffer Cloud. CueFrame does not load Buffer pages in a WebView or send your key to TikTok.

---

## Limits & honest notes

- **Automatic is UI automation, not a TikTok API.** TikTok can change Studio’s page or the app’s screens, require verification, rate-limit uploads or limit posting. If a screen changes, a route can fail. Automatic’s result is based on TikTok Studio/confirmation; a direct link is best-effort.
- **Remind me is a reminder, not an auto-post.** CueFrame cannot confirm you tapped Post. The card says **Opened in TikTok**, never Posted.
- **Buffer Cloud is an optional third-party integration.** It uses Buffer’s public API; it requires your own Buffer account/key and a TikTok channel connected in Buffer. Buffer can change its API, require additional scopes or fail to publish for reasons on its side. Buffer’s API docs currently say uploads should be called from a server; CueFrame is a native app making the request directly (no browser CORS restriction), but this is still the user’s own client rather than a CueFrame service.
- **Buffer limits implemented in preflight:** 1 GB, 3 seconds–10 minutes, at least 360 × 360 px, one supported video file, 2,200 caption characters, 5 hashtags. Buffer’s help also recommends H.264/AAC MP4, 1080p or lower (720p fastest) and under 15 Mbps; CueFrame warns but does not transcode. High frame rates are Buffer/TikTok-side conversion.
- **Account source differs by route.** Automatic uses CueFrame’s TikTok web sign-in (or installed-app account when app control is ON); Buffer Cloud uses the channel connected in Buffer. Make sure they are the account you intend. CueFrame stops an Automatic Studio schedule if the CueFrame account switches.
- **Cloud status semantics.** Buffer’s `sent` means it handed the post to TikTok; it does not guarantee public visibility yet. Check your TikTok profile if a post is not visible when CueFrame says **Posted to TikTok** via Buffer.
- **One video per entry, 1 GB local/copy.** CueFrame does not transcode or split videos. Videos larger than Buffer’s limits must use Automatic or Remind me; buffer preflight rejects them for Cloud.
- **No analytics or view guarantees.** CueFrame does not collect or fetch TikTok analytics and does not promise more reach. Buffer itself notes that posting automation does not reduce reach, while very high-volume or repetitive posting can correlate with low-view posts. Aim for original, varied content at a sane cadence.
- **Device/OEM limits still apply.** Aggressive battery savers or OEM task killers can stop Automatic jobs. Use **Post now** after a **Missed** entry. Buffer Cloud uploads need the phone online while uploading; once confirmed, remote publishing is independent of the phone.
- **Live end-to-end validation status.** See [Verification](#verified-behaviour-v200) below. In particular, a valid Buffer key was not available for this pass, so authenticated tus upload/createPost and a live Buffer→TikTok publish remain unverified on this build.

---

## Security & privacy

- **Local queue and media.** SharedPreferences in app-private storage plus copied files in app-private `files/videos`. Backup disabled.
- **Buffer API key.** Stored only in CueFrame’s private SharedPreferences (`cueframe_buffer_v1`), committed locally, never returned by `getState`, never put in a post, log, video file or WebView DOM. Token values are redacted from surfaced API errors. The token field is a password input.
- **No CueFrame backend.** No telemetry, ads or accounts. HTTP(S) goes to TikTok for on-device routes, and to Buffer only after you connect Buffer Cloud.
- **TLS only.** Buffer API/upload URLs are HTTPS; cleartext traffic is not enabled. OkHttp validates TLS normally.
- **Automatic session.** TikTok cookies stay in CueFrame’s own WebView cookie jar. TikTok Studio’s upload document is fetched with those cookies through `TikTokStudioProxy` to add the cross-origin isolation header; rotated cookies are written back.
- **TikTok app control.** Accessibility is restricted to TikTok packages, scans only during a CueFrame job, and does not handle Android permission dialogs. It uses the TikTok app’s signed-in account.
- **Buffer scopes.** Use a Buffer API key with only the scopes CueFrame needs (`account:read`, `posts:read`, `posts:write`, `assets:write`). Revoke/rotate it in Buffer and reconnect here if compromised. Disconnect Buffer in CueFrame clears the stored local key.
- **Third-party code.** AndroidX WebKit `1.18.0` and OkHttp `4.12.0` (plus its Kotlin/Okio runtime dependencies). No analytics SDK.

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

The unsigned APK appears in `android/app/build/outputs/apk/release/`. CueFrame’s release key is kept outside the repository; after zipalign and signing with the same key, install/update with ADB or copy to a phone. Version metadata: `versionCode 12`, `versionName 2.0.0`, `minSdk 26`, `targetSdk 33`, dependencies `androidx.webkit:webkit:1.18.0` and `com.squareup.okhttp3:okhttp:4.12.0`.

### Android source map

| Source | Purpose |
|---|---|
| `MainActivity.java` | Local WebView host/bridge; video picker, metadata/SHA-256 import, destination validation, Buffer link/discovery/adapter UI, posting-plan saving/reflow, queue actions, permissions. |
| `LoginActivity.java` | TikTok’s own in-app login WebView; detects handle/nickname and stores session cookies. |
| `TikTokAccountStore.java` | Local handle/nickname storage for the account card and scheduled-account check. |
| `Post.java`, `PostStore.java` | Post model (route, progress, preflight fields, attempts, Buffer IDs, remote status) and SharedPreferences persistence; weekly plan storage; interrupted-work recovery; tag storage. |
| `PostingPlan.java` | Weekly recurring slot model and timezone/DST-aware next-available-slot algorithm. |
| `BufferConfig.java` | Private storage of the optional Buffer API key, workspace and linked TikTok channel; never exposes the key in UI state. |
| `BufferClient.java` | OkHttp client for Buffer discovery, tus single/resumable upload, GraphQL createPost/status/cancel, 429/5xx backoff and safe error messages. |
| `AutoPostService.java` | Foreground `dataSync` worker: claims local posts, drives TikTok app/Studio, stages/upload/sync/cancels Buffer Cloud posts, retries only pre-Post failures, records results, sends notifications. |
| `TikTokAutoPoster.java`, `assets/www/tiktok_auto.js` | Studio WebView automation and DOM steps; upload progress, uploadMs, caption/audience verification, Post click, confirmation and best-effort link capture. |
| `TikTokControlService.java`, `TikTokShare.java`, `PostActivity.java`, `CueVideoProvider.java` | Optional TikTok-app Accessibility controller, read-granted video provider, share hand-off and manual Remind me activity. |
| `AlarmScheduler.java`, `ReminderReceiver.java`, `BootReceiver.java`, `NotificationHelper.java` | Exact alarms + watchdogs, Buffer status-check alarms, due/missed/remind hand-offs, boot/update re-arming, notification channels/results. |
| `TikTokStudioProxy.java`, `WebViewIsolation.java` | Cross-origin isolation header/cookie proxy for TikTok Studio and WebView allowlist. |
| `assets/www/index.html` | Local app UI: TikTok account, TikTok app control, Buffer Cloud card, posting plan, composer with routes/preflight/progress, AI Studio, queue. |
| `res/` | Launcher/notification icons, colors, strings, themes, Accessibility config. |

---

## Tests

From the repository root with the prepared virtual environment (or any Python with the requirements):

```powershell
.venv\Scripts\python.exe -m unittest discover -s tests -v
```

- `tests/test_cueframe.py`: Windows desktop scheduler/UI suite.
- `tests/test_mobile_release.py`: static Android 2.0 checks (version, manifest, key privacy, Buffer API/tus contracts, preflight rules, plan/pipeline wiring, UI IDs, JS progress bridge, interruption recovery).
- `tests/test_mobile_ui.py`: headless Chromium interaction tests against the Android HTML with a stubbed native bridge (Next-slot plan, Buffer route validation, queue progress/actions, channel selection). Skips if Playwright/no Chromium is available; the suite locates the installed Playwright Chromium build.
- `tests/test_buffer_contract.py`: optional Buffer API smoke test; makes **read-only** calls and is skipped unless `BUFFER_CONTRACT_TOKEN` is set. Never commit a key.

For a quick Buffer connectivity check without an account, entering any invalid token in the app should show Buffer’s rejection message and not create anything.

---

## Verified behaviour (v2.0.0)

Verified on 27 December 2026:

- **Build and signature:** `CueFrame-v2.0.0.apk`, versionName **2.0.0**, versionCode **12**, **1,540,008 bytes**, SHA-256 `79274fbff7035820e56167a83c15aa4e561268c8798bc8acc3db65724162f42c`. `zipalign` + `apksigner` v2/v3 verified.
- **Automated Android checks:** 9 static release checks pass; 4 headless Chromium UI tests pass. Full suite: **40 tests discovered — 39 pass, 1 optional live-token check skipped**; Windows desktop suite remains passing.
- **JVM posting-plan smoke checks:** next slot, occupied-slot skip, edit-slot exclusion, weekly rollover, empty plan, passed-slot rollover and a US DST transition all pass.
- **Signed APK on API 37 emulator:** installed and showed version 2.0.0/versionCode 12. The real WebView displayed the TikTok account card, TikTok app control, Buffer Cloud card (Not connected), weekly posting plan, composer and footer. Time-field layout was checked after the final CSS adjustment.
- **Native import:** `tests/fixtures/sample.mp4` was picked through Android DocumentsUI; CueFrame reported `0:02 · 50 KB · 320×240 · H.264` and the H.264 preflight message. (Its 320 px width is intentionally below Buffer Cloud’s 360 px minimum, so it would be rejected for Cloud and is fine for on-device routes.)
- **Native posting plan:** adding Every day at 09:00 through the real WebView persisted 7 slots, showed the next open slot, and later advanced the composer to the next day after a reminder took today’s slot.
- **Native Remind me scheduling:** a real video + caption was scheduled through Remind me without any TikTok sign-in. The queue card showed **Scheduled**, **Remind me**, Edit / Open TikTok / Cancel. Android `dumpsys alarm` showed the due alarm and 30-second watchdog.
- **Real Buffer endpoint error handling:** with a deliberately invalid key, the final OkHttp build reached `api.buffer.com`, showed Buffer’s **“Access token is not valid”** in the Buffer Cloud card, and remained stable. No token was logged or reflected.
- **Headless queue UI:** Buffer upload staging (42% progress), Remind me, scheduled Buffer Cloud (upload 4.3s, Sync/Cancel) and Posted Automatic cards rendered correctly.

**Not verified live in this pass:**
- A valid Buffer API key connecting real workspaces/TikTok channels, authenticated tus upload (single or segmented), `createPost`, remote status polling, cancellation or a Buffer-published TikTok post. Implementation follows Buffer’s public API docs (see [BUFFER_STUDY.md](docs/BUFFER_STUDY.md)); no live credential was available in this environment.
- A new end-to-end Automatic TikTok publish from a valid session. The test account’s web session was expired. The v1.5.0 notes documented the earlier live TikTok Studio prototype and expired-session foreground-service test; the new service queue/retry refactor was not live-post-tested against a valid TikTok session.
- A live native TikTok-app post; the emulator has only a stub TikTok package, not the real app.
- Actual TikTok view counts, reach or publication latency; these depend on TikTok, account standing, network and content.

Treat Automatic/TikTok app routes as best-effort UI automation of TikTok surfaces and Buffer Cloud as an integration against Buffer’s documented API until you complete a live post with your own accounts. Review the queue state and TikTok profile after your first real scheduled post.

---

## Windows desktop source

The original **Windows 10/11** app is still in this repository: `app.py`, `scheduler.py`, `tiktok_poster.py`, `templates/`, `static/` and `setup.bat` / `CueFrame.bat`. It is a local Flask UI that drives TikTok Studio through Chrome/Playwright at the due time. It is source-only next to the Android release; the v2.0.0 Android features (Buffer Cloud, posting plan, routes/preflight) are implemented in the Android app. The Windows source and desktop tests are unchanged from 1.5.0 and remain available.

---

## Project map

| Path | Purpose |
|---|---|
| `android/` | Android APK source, Gradle wrapper, WebView UI, automation scripts and Buffer client. |
| `docs/index.html` | Public GitHub Pages landing/download site for the APK. |
| `docs/BUFFER_STUDY.md` | Buffer research notes and CueFrame mapping. |
| `docs/android-hero.png`, `docs/android-ai.png`, `docs/android-queue.png` | Android app screenshots (hero/queue updated for 2.0; demo queue entries). |
| `docs/screenshot.png` | Windows desktop source screenshot. |
| `app.py`, `scheduler.py`, `tiktok_poster.py` | Windows desktop app (Chrome/TikTok Studio automation). |
| `templates/`, `static/` | Windows desktop web UI. |
| `tests/` | Windows suite, Android static/headless tests, optional Buffer contract test, fakes. |
| `setup.bat`, `CueFrame.bat`, `run_tests.bat` | Windows launchers. |

## Public website

The landing/download page lives in [`docs/index.html`](docs/index.html), published with GitHub Pages from `docs/` on `main`:

**<https://kelechiomeje02-ai.github.io/CueFrame/>**

It is static HTML/CSS (no build step, no tracking, no external fonts) and links to the APK release asset.
