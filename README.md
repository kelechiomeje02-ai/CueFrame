# CueFrame

**Post on cue.** CueFrame is a free **Android app** that schedules TikTok videos from your phone — and **posts them for you**. Pick a video, write a caption, choose who can see it and a time. At that moment CueFrame's foreground service opens **TikTok Studio's web uploader** in an app-owned WebView, uploads the video, writes the caption, sets the audience and presses **Post**. The queue shows what TikTok reported.

Version 1.3 adds unattended posting, an audience selector (**Everyone / Friends / Only you**), foreground posting progress, result notifications and **Posted / Couldn't post / Needs review** results.

**Website & download:** <https://kelechiomeje02-ai.github.io/CueFrame/>
**Download APK (v1.5.0):** <https://github.com/kelechiomeje02-ai/CueFrame/releases/download/v1.5.0/CueFrame-v1.5.0.apk>
**Source:** <https://github.com/kelechiomeje02-ai/CueFrame>

![CueFrame for Android — automatic posting composer and queue](docs/android-hero.png)

> The screenshots are from development builds (the queue shows test entries). CueFrame drives **TikTok Studio**, TikTok's own web uploader, using the session from TikTok's own web sign-in. This is **not a TikTok API integration**, and TikTok can change or challenge Studio at any time. **Sign in to TikTok inside CueFrame before scheduling**; that web session is what uploads the post. The original Windows desktop app is still in this repository (see [Windows desktop source](#windows-desktop-source)).

---

## What's new in 1.5.0

- **TikTok app control — a faster route for scheduled posts.** A new **TikTok app control** card walks through an explicit confirmation and Android's two permissions: CueFrame's TikTok-only **Accessibility** service and **Display over other apps**. With it ON, scheduled posts open the installed TikTok app with the video, fill the caption/audience and tap **Post**, then report success. If the app route doesn't finish before Post, CueFrame falls back to TikTok Studio.
- **TikTok only, and only during a post.** The accessibility service is restricted to TikTok's packages, scans only while a scheduled CueFrame job is active, never handles Android permission dialogs, and can't read other apps or your password. Native app posts use the TikTok account signed in to the app. If TikTok isn't installed or control isn't enabled, CueFrame uses the Studio WebView route as before.
- **Scheduled-posting reliability (1.4.2).** Scheduling now requires exact alarms (the system screen opens automatically if off). Alarms use Android's top-priority **alarm clock** plus a 30-second watchdog, late alarms up to one hour still post, and overdue scheduled posts are recovered when CueFrame's service starts.
- **Refreshable.** Use the top-bar **↻ Refresh** button or pull down at the top of the page to immediately re-read the native queue, account, permissions and results.
- **Faster scheduled posting.** TikTok Studio polling is about 3–4× faster across upload, caption, visibility and Post confirmation; the optional link lookup is capped at 2.5 seconds instead of 15 so **Posted** arrives promptly.
- **Posted / Unsuccessful counters.** The queue shows how many posts succeeded and how many were unsuccessful, plus a **Needs review** count when any exist.
- **AI Studio beside the caption.** AI Captioner, AI Tag and the mutual-friends list now sit directly below the video's caption field, before Audience and Timing.
- **AI Tag picks 10 mutual friends at random** from your saved **Mutual friends** list (at least 10 must be saved). CueFrame cannot read TikTok's friend graph; add the people you follow each other with.
- **Sign-in fix (1.4.1).** **Sign in to TikTok** opens TikTok's own login page directly inside CueFrame again, without an automatic app or browser jump. Sign in there (phone/email/username, TikTok's **Use TikTok app** option, or another option TikTok shows); CueFrame saves your handle and the complete WebView session and uses it for posting.
- **TikTok app handoff and automatic first-launch permission prompts** from 1.3 remain.
- **Automatic posting.** At the scheduled moment CueFrame starts a foreground service and drives TikTok Studio end to end: upload video → caption → audience → **Post** → confirmation.
- **Audience in the composer.** Choose **Everyone**, **Friends** or **Only you** before scheduling; CueFrame selects the matching “Who can see this post” option in TikTok Studio.
- **New queue states and results.** Draft → Scheduled → Posting to TikTok → **Posted to TikTok**, with clear **Couldn't post** and **Needs review** outcomes, result notifications, and **View on TikTok** when a link can be captured.
- **Recovery built in.** **Post now** / **Retry now** hand a post to the uploader immediately. A post interrupted mid-upload becomes **Needs review** instead of being silently retried. Retrying a Needs review post asks for confirmation so you can avoid duplicates.
- **Account safety.** Scheduling requires a TikTok web sign-in. A scheduled post remembers which handle it was created for; if you switch TikTok accounts before it fires, CueFrame stops and asks you to fix it rather than posting to the wrong account.
- **Background reliability.** Exact alarms, a persistent “Posting status” notification, a short partial wake lock while an upload is in flight, and boot re-arming. Posts already left mid-upload by a killed process are recovered on the next launch.
- Everything from 1.2 remains: **TikTok account card**, **AI Captioner**, randomized **AI Tag**, tag-list manager, drafts, AI Studio and the local queue.

---

## What it does

- **Choose a video** from your phone: MP4, MOV, WebM, M4V or AVI, up to 1 GB. CueFrame copies it into its own private storage so the scheduled upload still works if the original file moves.
- **TikTok account** — tap **Sign in to TikTok** to open TikTok's own login page inside CueFrame and sign in there (phone/email/username, TikTok's **Use TikTok app** option, or another option TikTok shows). Once TikTok finishes, CueFrame saves your handle and the complete WebView session used for automatic Studio posting. CueFrame never sees your password. **Sign out of TikTok** clears the stored profile and CueFrame's WebView cookies.
- **Write the caption** with a live counter (up to 4,000 characters). Before pressing Post, CueFrame checks that TikTok's editor contains the caption it wrote.
- **Audience** — choose **Everyone**, **Friends** or **Only you**. CueFrame sets TikTok Studio's visibility control and verifies the selected value before posting.
- **AI Captioner** — choose a vibe (*Surprise me, Chill, Fun, Hype, Aesthetic*), optionally enter a topic, and press **AI Captioner**. It builds a caption from local templates and your words, then adds three hashtags. No language model, API key or upload.
- **AI Tag** — press it to append 10 random `@handles` from your own saved **Mutual friends** list. Press again for a different mix.
- **Choose the moment** with a local date-and-time picker or quick presets: +1 hour, +3 hours, tomorrow 9 AM or 7 PM. At least two minutes ahead.
- **Save drafts** that stay on the phone until you schedule them.
- **A local queue** with honest states: Draft, Scheduled, Posting to TikTok, Posted to TikTok, Couldn't post, Needs review, Missed (plus Ready to post / Opened in TikTok for the legacy manual fallback).
- **Posting status and results.** A low-priority ongoing notification shows that CueFrame is ready to post or uploading. A high-priority notification tells you **Posted to TikTok** or **CueFrame couldn't post**; when a link was captured, a success notification includes **View on TikTok**.
- **Post now / Retry now.** Schedule it, or hand a Scheduled / Couldn't post / Missed / Needs review entry to the uploader immediately. Drafts can be edited and scheduled at any time.

---

## How it works

```
 TikTok web login (inside the app) ─► handle + display name + WebView cookies
                                              │
 pick video ─► copy into private storage ─► local queue (Draft)
 write caption, audience, time ─► Schedule post ─► exact AlarmManager alarm
                                              │   + foreground service waits, showing "Posting status"
                                              ▼
                                  CueFrame AutoPostService (foreground)
                                              │
                    TikTok Studio in an app-owned WebView (desktop layout, same cookies)
                                              │
                 upload video → write caption → choose audience → press Post
                                              │
                     TikTok Studio confirms "Video published" (or reports an error)
                                              ▼
                 Posted to TikTok · Couldn't post · Needs review
```

1. **Sign in to TikTok inside CueFrame.** The account card opens TikTok's own `tiktok.com/login` page in an in-app WebView. CueFrame reads the handle/display name TikTok displays and keeps TikTok's cookies in its own WebView cookie jar. This is required before scheduling an automatic post.
2. **Import.** Android's document picker returns a video; CueFrame copies it to app-private storage, reads its size/duration and shows it in the composer.
3. **Compose.** Type a caption or use **AI Captioner**, optionally add **AI Tag** handles, choose **Audience** (Everyone / Friends / Only you), and pick a time at least two minutes ahead. Scheduling also stores the expected account handle.
4. **Schedule.** CueFrame saves the post, registers an exact `AlarmManager` alarm, and starts its low-priority foreground service so Android keeps the app ready and shows *Ready to post your next video at …*.
5. **At the due time.** While the phone is in use (CueFrame can be in the background), the alarm wakes the service. The post changes to **Posting to TikTok** and CueFrame acquires a partial wake lock for the upload.
6. **Upload to TikTok Studio.** The service creates a WebView, gives TikTok Studio's upload page the `Document-Isolation-Policy` response header it needs for cross-origin isolation, sets a desktop user agent, and opens TikTok's real `/tiktokstudio/upload` page using the signed-in cookies. CueFrame's `onShowFileChooser` returns a read-granted app `content://` URI for the post's video — a real file chooser with the video already attached.
7. **Caption and audience.** An injected script waits for TikTok's editor, writes the caption through Draft.js's editor, selects the requested visibility option, and verifies both before continuing.
8. **Press Post.** The script clicks TikTok Studio's real **Post** button. CueFrame records the point at which Post was clicked: if it cannot confirm the result after that point, the post is marked **Needs review**, not “failed”, so you check your profile before retrying.
9. **Result.** When TikTok Studio navigates to its content page or shows *Video published*, CueFrame marks **Posted to TikTok** (and saves a link if the new row can be matched to the caption). Otherwise it marks **Couldn't post** with TikTok's/network's reason. The service posts a result notification and stops when there is no more scheduled work.
10. **Retry / recovery.** **Post now**, **Retry now** and **Try again** send a post back through the same service. If the process was killed mid-upload, the next launch converts `Posting` to **Needs review**. If Android refuses a background service start at the due time, CueFrame falls back to the legacy manual cue notification.

If the due time passed by more than one hour while the phone was off, the entry becomes **Missed** and is not posted automatically later; use **Post now** after checking the time.

---

## Download & install

[**Download CueFrame-v1.5.0.apk**](https://github.com/kelechiomeje02-ai/CueFrame/releases/download/v1.5.0/CueFrame-v1.5.0.apk) (1,089,217 bytes, Android 8.0+).

SHA-256: `d0d47600d6b2f61dd095acde73c1e91e14515c957dc70d1c662eb23ec5ca6cea`

1. Open the download on your Android phone and tap the APK.
2. If asked, allow your browser or file manager to install unknown apps, then confirm the install.
3. Open **CueFrame**. Tap **Sign in to TikTok** and sign in on TikTok's own page (use *phone / email / username*; decline TikTok's “Get the full app experience” sheet with **Not now**). CueFrame detects your handle when TikTok finishes signing in. **You must stay signed in here** — this web session uploads the post.
4. When the banner offers **Allow** for notifications, accept it. The ongoing "Posting status" notification and the result notifications need this.
5. On Android 12+, also allow **Alarms & reminders** when the banner offers **Enable**. Without it Android may deliver the alarm late.
6. Keep the phone on and connected to the internet around the due time. For best results, allow CueFrame to run in the background / exclude it from battery optimisation, and do not force-stop it while a post is Posting.
7. After the card says **Posted to TikTok**, check your TikTok profile. CueFrame's evidence is TikTok Studio's own *Video published* confirmation.

You can also install from a computer with ADB: `adb install CueFrame-v1.5.0.apk`. If Android refuses to update an older build because of a signature mismatch, uninstall the old version first (that deletes CueFrame's local queue and copied videos, not anything on TikTok).

---

## Using CueFrame

### TikTok account card

The card at the top shows either **Not signed in** with **Sign in to TikTok**, or **@yourhandle** with your display name and **Sign out of TikTok**.

- **Sign in** opens TikTok's own login page inside CueFrame (no automatic jump to the browser or TikTok app). Sign in there using phone/email/username, TikTok's own **Use TikTok app** option, or another option TikTok shows; the login page renders normally so you can choose.
- When TikTok finishes signing in, CueFrame reads your handle/display name, stores the session and returns to the account card showing **@yourhandle**. The same complete session is what automatic posting uses. CueFrame never sees your password.
- TikTok's web login may show a *Get the full app experience* sheet — tap **Not now** to reach the login options. Use **Use phone / email / username**; social sign-in inside an embedded browser was not verified.
- CueFrame reads the handle and display name TikTok embeds in the signed-in page and stores them locally. TikTok's cookies stay in CueFrame's own WebView cookie jar.
- **This sign-in is now the posting account.** CueFrame uses the same cookies to open TikTok Studio and upload scheduled videos. It does not use the TikTok app's signed-in account for automatic posts.
- **Sign out** clears the stored handle/name and removes CueFrame's WebView cookies. It does not sign you out of the TikTok app or touch your queue/list. Scheduled posts then fail safely because they need a signed-in account.
- CueFrame does **not** use TikTok's official Login Kit or developer API, and does not access DMs, contacts or followers.

### AI Studio

- **Caption topic (optional)** — a short phrase such as `morning coffee`. If blank, CueFrame uses the current caption (when not just generated), then the video filename, then `today`.
- **Vibe** — *Surprise me* picks a random template family; or choose *Chill*, *Fun*, *Hype* or *Aesthetic*.
- **AI Captioner** — builds a caption from 16 local templates, your topic, an emoji and three hashtags. Press repeatedly for variations; edit freely before saving.
- **AI Tag** — picks **10 random mutual friends** from your saved list and appends their `@handles`. Pressing again replaces the previous auto-tag block with a different mix. You need at least 10 saved; otherwise the list manager opens. CueFrame cannot read TikTok's real friend graph — you add the people you mutually follow.
- **Mutual friends / Edit list** — type a TikTok username (with or without `@`), then **Add**. Handles are validated (2–24 letters, numbers, `.` or `_`), de-duplicated case-insensitively, limited to 100. Stored only on the phone.
- **AI Captioner is template-based, not a large language model.** **AI Tag only uses your list** — no contacts, DMs or follower scraping.

### Composer

- **01 Video** — *Choose a video*. The copy is stored in CueFrame's app-private `files/videos` folder. Formats: `.mp4`, `.mov`, `.m4v`, `.webm`, `.avi`; maximum 1 GB. H.264 MP4 is the safest choice.
- **02 Caption** — up to 4,000 characters with a live counter. **AI Studio** (AI Captioner, AI Tag, mutual friends) sits directly below the caption field in this step. CueFrame writes the caption into TikTok Studio's editor and verifies the text before posting.
- **03 Audience** — **Everyone**, **Friends** (Friends / followers you follow back in TikTok Studio) or **Only you**. CueFrame sets TikTok Studio's “Who can see this post” dropdown and verifies the value.
- **04 Timing** — local date/time picker and presets. Scheduling requires a time at least two minutes ahead and a signed-in TikTok account.
- **Schedule post** — stores the post, remembers the current TikTok handle, registers the alarm and starts the waiting service. **Posting now uses the data connection**: the video is uploaded to TikTok Studio at the due time.
- **Save draft** — stores the post on the phone only; no alarm is set.

### Queue

Tabs: **All / Drafts / Scheduled / Done** with live counts. Above them, **Posted** and **Unsuccessful** counters summarise results (plus **Needs review** when any exist). The **Done** tab holds published, failed and needs-review results (and legacy opened posts). Each card shows its state, time, caption, filename, duration/size and audience where available. Use the top-bar **↻ Refresh** button or pull down at the top to refresh immediately.

| State | Meaning | Actions |
|---|---|---|
| **Draft** | Saved on this phone only. Nothing was sent to TikTok. | Edit, Delete |
| **Scheduled** | Waiting for its exact alarm; the foreground service is ready. | Edit, Post now, Cancel |
| **Posting to TikTok** | CueFrame is uploading/writing/pressing Post. You cannot edit or cancel this state. | *(none — wait for a result)* |
| **Posted to TikTok** | TikTok Studio confirmed *Video published*. | View on TikTok (if a link was captured), Delete |
| **Couldn't post** | CueFrame stopped before pressing Post — e.g. not signed in, no connection, TikTok changed the page, or the upload failed. Nothing was published, so retrying is safe. | Retry now, Edit, Delete |
| **Needs review** | Post was clicked but CueFrame could not confirm the result, or the app was killed mid-post. Check your TikTok profile before trying again. | View on TikTok (if linked), Try again (with a duplicate warning), Delete |
| **Ready to post** (fallback / legacy) | The manual-cue path: Android refused the background uploader start, or an old v1.2 entry. | Open TikTok, Snooze 5 min, Edit, Remove |
| **Opened in TikTok** (legacy) | A v1.2 entry was handed to the TikTok app; CueFrame could not confirm the final tap. | Open TikTok again, Edit, Remove |
| **Missed** | The due moment was more than one hour ago while CueFrame could not run. Nothing was posted. | Post now, Open TikTok (legacy), Edit, Remove |

- **Cancel** on a Scheduled card returns it to Drafts and removes the alarm; nothing is sent to TikTok. It is blocked while Posting.
- **Post now** / **Retry now** sends the entry to the uploader immediately (cancels its old alarm). Scheduling or retrying requires a signed-in TikTok account.
- **Try again** on **Needs review** first confirms: *“CueFrame couldn't confirm the last attempt. Check your TikTok profile first — retrying might create a duplicate post.”*
- **Delete / Remove** deletes only CueFrame's local entry and copied video. It never deletes anything from TikTok, and is blocked while Posting.
- **Scheduling keeps CueFrame's foreground service alive** with a persistent *Posting status* notification until the due time (and while posting). Android requires this to treat the upload as a user-visible task. A partial wake lock is held **only during the upload**.
- **Posted to TikTok** is based on TikTok Studio's own confirmation (*Video published* / its content page). A direct video link is saved only when the new Studio row can be matched to the caption; otherwise the card still says Posted. Check your TikTok profile for the final word. TikTok may place a new post “under review”.

---

## Requirements & permissions

| | |
|---|---|
| Phone | Android 8.0 or newer (API 26+) |
| TikTok account | **Sign in to TikTok inside CueFrame before scheduling.** This web session is the account that uploads to TikTok Studio. The installed TikTok app is optional: with **TikTok app control** enabled, scheduled posts use the app's share editor first (with the TikTok app's own signed-in account); otherwise CueFrame uses TikTok Studio. |
| Internet | Required for TikTok sign-in and for uploading the video to TikTok Studio at the due time. Nothing in the queue, tag list or AI Studio is sent to a CueFrame server. |
| Notifications | Allowed for CueFrame, for the ongoing Posting status, the result notification, and the legacy manual cue. |
| Alarms & reminders | Allowed for minute-accurate scheduling; otherwise Android may run late. |
| Background | CueFrame prompts for battery-optimisation exemption on first launch; keep it running around the due time and don't force-stop it while posting. |
| TikTok app control (optional fast route) | Enable CueFrame's **TikTok-only Accessibility service** and **Display over other apps** in Android Settings through the in-app confirmation card. Restricted to TikTok packages, active only during a scheduled CueFrame post. |
| Download | A browser or file manager that can install an APK |

Permissions requested by the Android app:

| Permission | Why |
|---|---|
| `INTERNET` | Loads TikTok's own login page and TikTok Studio inside CueFrame's WebView, and uploads scheduled videos/posts to the signed-in TikTok account. CueFrame has no backend. |
| `POST_NOTIFICATIONS` | Ongoing posting status, result notifications and the legacy manual cue. |
| `SCHEDULE_EXACT_ALARM` | To fire at the minute you chose. Scheduling asks you to allow Alarms & reminders until this is on. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Lets CueFrame show Android's battery-optimisation exemption dialog on first launch so the scheduled uploader can keep running. |
| `USE_FULL_SCREEN_INTENT` | Lets Android show the legacy manual cue on a locked/off screen where policy allows. |
| `RECEIVE_BOOT_COMPLETED` | Re-arms future alarms and restarts waiting for scheduled posts after a reboot or app update. |
| `VIBRATE` | Vibrates the high-priority cue/result notifications. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC` | Runs the scheduled uploader as a user-visible `dataSync` foreground service while waiting and posting. |
| `WAKE_LOCK` | Holds a partial wake lock only while an upload is in flight so the CPU does not sleep through the upload. |
| `SYSTEM_ALERT_WINDOW` | Used only by the optional TikTok app fast route, to bring TikTok to the front at the due time. |

CueFrame does **not** request contacts, storage, location or account-manager access. Its network traffic goes to `www.tiktok.com` (login and Studio) and TikTok's own CDN/static hosts loaded by those pages. The manifest filters package lookups to TikTok (`<queries>`) for the legacy share path.

---

## Limits & honest notes

- **This is UI automation of TikTok Studio, not a TikTok API.** CueFrame loads TikTok's real Studio page in a WebView, puts the video into its real file input, writes the caption through its editor, selects its real visibility option and clicks its real **Post** button. TikTok can change the page, require verification, rate-limit uploads or block automated sessions at any time. If the page changes, the automation may need updating.
- **The web sign-in is the posting account.** Signing in inside CueFrame is no longer only for displaying a profile: it is the session used to post. Keep it signed in and do not sign in again as a different account while a post is Scheduled — CueFrame checks the handle and fails the post safely if it changed.
- **TikTok sign-in is a web login, not the official developer API.** TikTok may challenge the login, change the page or require verification. Phone/email/username is the tested path; social sign-in buttons inside the embedded page were not verified.
- **The TikTok app account is not used for automatic posting.** CueFrame uploads through its own signed-in WebView session. If you want to see the result in the TikTok app, use the same account there.
- **Caption handling.** CueFrame inserts the caption into TikTok Studio's editor and checks the editor contains the same text before posting. TikTok may still display, attach or interpret hashtags/mentions in its own way. AI Tag handles are caption text.
- **Audience handling.** CueFrame sets **Who can see this post** to Everyone / Friends / Only you and verifies the control. Other Studio options are left at defaults: sounds, cover, location, playlists, high-quality uploads, content checks, comments and “When to post” are not changed by CueFrame. Audience labels and availability can vary by account/region.
- **What “Posted to TikTok” means.** It means TikTok Studio confirmed the post: CueFrame saw its content page or *Video published* message. CueFrame cannot guarantee public availability — TikTok may put the video under review or remove it. A video link is saved only when the new Studio row can be matched to the caption within about 15 seconds; otherwise there is no **View on TikTok** button, but the post is still recorded.
- **What “Needs review” means.** CueFrame pressed Post (or the app was killed mid-post) and could not confirm the result. Checking your TikTok profile first is essential; pressing **Try again** can create a duplicate. CueFrame will not retry it automatically.
- **No automatic retry loop.** A failed post stays **Couldn't post** until you press **Retry now** or edit/reschedule it. Signing in again after an expired session requires you to return to the account card and press **Sign in to TikTok**.
- **If the process is stopped mid-post** (force-stop, crash, reboot), the next launch marks the entry **Needs review**. Nothing is posted automatically on that launch.
- **Timing depends on Android.** With *Alarms & reminders* allowed, CueFrame uses an exact alarm and keeps a foreground service waiting. If Android refuses the background service start, it falls back to a manual-cue notification (the legacy **Ready to post** state). Aggressive OEM task killers, battery savers or a dead battery can still stop a post; exclude CueFrame from battery optimisation and keep the phone charged.
- **Keep the screen/CPU usable around the due time.** CueFrame waits with a foreground service and holds a partial wake lock during the upload, but Android/OEM battery management may still suspend network access. The persistent notification must stay visible while CueFrame is waiting/posting.
- **If the moment is missed by more than one hour** (for example the phone was off), the entry becomes **Missed** and is not posted later automatically. Use **Post now** after checking the time.
- **One video per entry, up to 1 GB locally.** CueFrame copies the file and reads metadata with Android's `MediaMetadataRetriever`; it does not transcode. TikTok Studio's own limits (currently up to 30 GB, 60 minutes, and its accepted formats) still apply. H.264 MP4 is the safest choice.
- **No analytics or CueFrame backend.** The queue, videos, tag list, account name and post history stay on the phone. The TikTok login and Studio pages load from TikTok, and the video is uploaded to TikTok at the scheduled moment.
- **Android only for the APK.** The Windows app remains source-only in this repo (see below).

---

## Security & privacy

- **TikTok sign-in runs on TikTok's page.** CueFrame never creates a password field and never sees or stores your password. The login page loads over HTTPS directly from `tiktok.com`; CueFrame reads the handle/display name TikTok renders after sign-in.
- **Local account data.** CueFrame stores your handle/display name in app-private `SharedPreferences`. TikTok's session cookies live in CueFrame's own WebView cookie jar, separate from your browser. **Sign out of TikTok** clears both the account state and CueFrame's WebView cookies.
- **Automatic posting reuses that session.** The uploader runs in a WebView owned by `AutoPostService`, sets a desktop user agent, and loads `https://www.tiktok.com/tiktokstudio/upload` with CueFrame's own cookies. It does not extract the cookies into another app or a server.
- **Cross-origin isolation header.** TikTok Studio's uploader needs `SharedArrayBuffer`. CueFrame's `TikTokStudioProxy` fetches **only the Studio upload document** with the WebView cookie jar, adds `Document-Isolation-Policy: isolate-and-require-corp`, writes any rotated `Set-Cookie` headers back to the WebView cookie jar, and returns the page to the WebView. Other requests are left to WebView. The AndroidX WebKit cross-origin-isolation allowlist (`https://www.tiktok.com`) enables the feature. This is a compatibility workaround for TikTok's own page, not a CueFrame server.
- **Nothing exposed to other apps.** `LoginActivity`, `PostActivity`, `AutoPostService`, the alarm receiver, the boot receiver's filters and the video content provider are not exported. The boot receiver only listens for the system `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` broadcasts. Videos can be read by other apps only through a temporary read grant attached to a share intent; the auto-poster supplies the URI directly to its own WebView.
- **The tag list is yours.** Handles are stored locally in `SharedPreferences` and never sent to a CueFrame service. AI Captioner and AI Tag run locally.
- **Private storage.** Queue and tag list are in app-private `SharedPreferences`; copied videos are in app-private `files/videos`. Uninstalling CueFrame deletes them.
- **Debugging disabled in release.** Release builds do not enable WebView remote debugging. The debug upload probe used during development is not in the release UI.
- **File picker.** CueFrame reads only the one video you choose through Android's document picker, then copies it into its own storage. It declares no broad storage permission.
- **Third-party code.** The Android app bundles AndroidX WebKit (`androidx.webkit:webkit:1.18.0`) for the cross-origin-isolation allowlist. Everything else uses the Android platform SDK. The Windows source uses Flask and Playwright as described in its own files.

---

## Build from source (Android)

The Android project is in [`android/`](android/) and uses Java, the platform SDK and AndroidX WebKit.

```powershell
cd android
gradlew.bat assembleDebug
```

Open the `android` folder in Android Studio for a full IDE build. The project uses `compileSdk 37`, `buildToolsVersion 36.0.0`, `minSdk 26`, `targetSdk 33`, `versionCode 11`, `versionName 1.5.0`, Gradle 9.9.1 and `androidx.webkit:webkit:1.18.0`. The release APK is zipaligned and signed with CueFrame's release key; the key is kept out of this repository. Debug builds use the standard Android debug key.

| Android source | Purpose |
|---|---|
| `MainActivity.java` | Local UI WebView host, `@JavascriptInterface` bridge, video picker/import, queue actions, notification/exact-alarm permissions, account card bridge, tag-list bridge, `autoPostNow` / `openLink` bridge methods. |
| `LoginActivity.java` | TikTok login WebView: lets you sign in on TikTok's own page (no automatic app jump, but TikTok app links are allowed), re-checks on return, detects the signed-in handle/nickname and stores cookies. |
| `TikTokAccountStore.java` | Local handle/display-name storage for the account card and scheduled account checks. |
| `Post.java`, `PostStore.java` | Local post model (states, privacy, account, message, link, publishedAt) and SharedPreferences queue; interrupted-post recovery; copied-video cleanup; tag-list validation/storage. |
| `AlarmScheduler.java`, `ReminderReceiver.java`, `BootReceiver.java` | Exact alarm registration, due hand-off to the foreground poster (manual cue fallback), missed detection, reboot/update re-arming. |
| `AutoPostService.java` | Foreground `dataSync` service: waits for scheduled posts, queues Post now, drives the uploader, acquires a partial wake lock while uploading, records Posted/Failed/Needs review, sends progress/result notifications. |
| `TikTokAutoPoster.java` | Service-owned WebView: desktop UA, cookie jar, `onShowFileChooser` with the app video URI, TikTok Studio isolation proxy, injected automation script, JS bridge (`stage`, `clicked`, `done`), timeout and load-error recovery. |
| `TikTokStudioProxy.java` | Fetches only the TikTok Studio upload document with the WebView cookies, adds `Document-Isolation-Policy: isolate-and-require-corp`, writes rotated cookies back to the jar. |
| `WebViewIsolation.java` | AndroidX WebKit allowlist helper for `https://www.tiktok.com`. |
| `NotificationHelper.java` | Channels and notifications: low-priority ongoing Posting status, high-priority result with optional View on TikTok action, legacy Time to post on TikTok cue. |
| `TikTokShare.java`, `CueVideoProvider.java`, `PostActivity.java` | Legacy manual share-intent path to TikTok, read-granted `content://` video provider, hand-off activity. `CueVideoProvider` now also supplies the video to TikTok Studio's file chooser. |
| `assets/www/index.html` | The on-device UI (HTML/CSS/JS): composer, account card, AI Studio, tag manager, audience selector, queue states/actions. |
| `assets/www/tiktok_auto.js` | The TikTok Studio DOM orchestrator (wait for uploader → file chooser → upload → caption → audience → Post → confirmation → optional link capture). |
| `res/` | App icon, notification icon, colors, strings and themes. |

---

## Windows desktop source

The original **Windows 10/11** app is still in this repository: `app.py`, `scheduler.py`, `tiktok_poster.py`, `templates/`, `static/` and the `setup.bat` / `CueFrame.bat` launchers. It is a local Flask UI that drives TikTok Studio through Chrome/Playwright at the due time. It opens its own local page automatically when you double-click `CueFrame.bat` after running `setup.bat` once.

Unlike the Android APK, the Windows version is a desktop source download — it is not the release asset. The tested Windows suite is still included: **26 tests pass** (`run_tests.bat` or `python -m unittest discover -s tests -v`). Its screenshot is at [`docs/screenshot.png`](docs/screenshot.png).

---

## Verified behaviour (v1.5.0)

- **Android APK built and signed**: `CueFrame-v1.5.0.apk`, versionName `1.5.0`, versionCode `11`, 1,089,217 bytes; `apksigner verify` passes with v2 and v3 signatures. SHA-256 `d0d47600d6b2f61dd095acde73c1e91e14515c957dc70d1c662eb23ec5ca6cea`.
- **v1.5.0 TikTok app control permission flow** (API 37 emulator, signed release, with a minimal test package reporting as TikTok installed because the emulator has no real TikTok app): the control card showed **OFF**; **Enable TikTok app control** showed the in-app **Allow CueFrame to control TikTok?** confirmation; **Open settings** opened Android Accessibility, which listed **CueFrame TikTok app control**; after enabling it the card showed **ONE STEP LEFT** and opened **Display over other apps**; after allowing it the card showed **ON** with the service bound. Build, v2/v3 signature and checksum verified.
- **Not live-tested in v1.5.0:** an actual scheduled post through the installed TikTok app. The emulator had no real TikTok app or signed-in session, so the native TikTok share-compose automation was compiled but not exercised against real TikTok screens. It targets the current TikTok share → Next → caption → audience → Post flow; if a screen differs, CueFrame falls back to TikTok Studio when the app route fails before Post.
- **Live TikTok Studio upload in CueFrame's WebView** (development, Android 17 / API 37 emulator, real TikTok account): TikTok Studio reported **Uploaded（50.11KB）** for a 51,318-byte MP4 supplied through Android's `onShowFileChooser` from the app's `content://` video provider. The caption was written through the real Draft.js editor (49/4000 counter), the audience dropdown was set to **Only you** and verified, the enabled **Post** button was clicked, and TikTok Studio moved to `/tiktokstudio/content` showing **Video published** with the caption. This live run was driven through Chrome DevTools while developing the same DOM steps that `tiktok_auto.js` automates; the test account's web session expired immediately afterwards.
- **Unattended service failure path** (same emulator, real TikTok Studio page with an expired session): `Post now` → foreground service → **Posting to TikTok** → TikTok Studio upload page redirected to TikTok's login page → **Couldn't post** with *“TikTok isn't signed in…”*; the stale account state was cleared; notification **CueFrame couldn't post** appeared. The live foreground notification **“Posting to TikTok: …”** and the low-priority **Posting status** channel were observed.
- **Scheduled alarm while CueFrame was in the background**: an exact alarm fired with the app backgrounded (Home screen), started/continued the foreground service, changed the card to **Posting to TikTok**, loaded TikTok Studio, reached the signed-out result above, sent the failure notification and stopped the service. A partial wake lock is acquired for the upload.
- **Interrupted post recovery**: force-stopping the app mid-Posting, then relaunching, changed the card to **Needs review** with the “CueFrame stopped while posting this video…” warning. **Try again** displayed the duplicate-post confirmation before doing anything.
- **Queue UI in the real WebView**: Scheduled (with audience label, Edit / Post now / Cancel), Posting, Posted to TikTok (View on TikTok / Delete, “Posted just now”), Couldn't post (Retry now / Edit / Delete) and Needs review (View on TikTok if linked / Try again / Delete) were rendered and their bridge calls exercised. View on TikTok hands a validated `https://…tiktok.com` link to Android's `ACTION_VIEW`. The emulator opened its Chrome first-run screen instead of TikTok; a successful external hand-off was not verified here.
- **No-sign-in guard**: Retry/Post now without a signed-in account returns *“Sign in to TikTok first so CueFrame can post for you.”* and leaves the card unchanged.
- **v1.2 base flows retained**: TikTok web sign-in screen/account card, AI Captioner, AI Tag, tag manager, video import, drafts, alarm scheduling, boot/update re-arming and legacy share path.
- **Sign-in fix (v1.4.1)**: **Sign in to TikTok** opens `LoginActivity`'s TikTok login WebView directly (the browser-first/Connect split was removed). The login page is no longer auto-clicked to the TikTok app; TikTok app links are still allowed if you tap them yourself. The login activity re-checks immediately on resume. A full live sign-in on the emulator could not be exercised because the test account's TikTok session had expired.
- **First-launch permission prompts (v1.3.2)**: the signed release installed and launched; on first launch it automatically showed, in order, the system notification permission dialog, the Android **Alarms & reminders** settings screen, and the battery-optimisation exemption dialog; after approval the in-app permission banners cleared.
- **v1.4.0 UI smoke test** (same API 37 emulator): the signed release installed and launched. The top-bar **↻ Refresh** button showed **Refreshed**; **Sign in to TikTok** opened the emulator's default browser (Chrome first-run); **AI Studio** rendered directly below the caption field inside the composer; and the **Posted** / **Unsuccessful** counters rendered above the queue. The faster polling timings and 10-friend AI Tag logic are in the build; a live post could not be run because the test account's TikTok session expired earlier.
- **Windows suite**: 26/26 tests pass.

**Not verified / limitations of the v1.5.0 test pass:** a complete unattended post from the foreground service through a valid TikTok session was not repeated after the test account's web session expired. The live post was confirmed only while the same uploader WebView was being driven via DevTools. The signed release APK installed on the API 37 emulator with the correct `versionName 1.5.0` / `versionCode 11` metadata and rendered its UI (one early launch hit a System UI emulator ANR before settling). The real TikTok-app posting route was not live-tested: the emulator had no real TikTok app, only a test package for the permission flow. A real-device test, accounts with extra verification/challenges, screen-off execution, a successful actual browser sign-in, the TikTok-app-to-CueFrame authentication hand-off, and a successful external View on TikTok hand-off remain for the user to verify. Treat CueFrame as working UI automation of TikTok Studio's and the TikTok app's current flows, not a guarantee against TikTok changes or account challenges.

---

## Project map

| Path | Purpose |
|---|---|
| `android/` | Android APK source, Gradle wrapper, local WebView UI and automation scripts. |
| `docs/index.html` | Public GitHub Pages landing/download site for the APK. |
| `docs/android-hero.png`, `docs/android-ai.png`, `docs/android-queue.png` | Android app screenshots from development builds. |
| `docs/screenshot.png` | Screenshot of the Windows desktop source. |
| `app.py`, `scheduler.py`, `tiktok_poster.py` | Windows desktop app (Chrome/TikTok Studio automation). |
| `templates/`, `static/` | Windows desktop web UI. |
| `tests/` | Windows desktop test-suite and fake poster. |
| `setup.bat`, `CueFrame.bat`, `run_tests.bat` | Windows launchers. |

## Public website

The landing/download page lives in [`docs/index.html`](docs/index.html) and is published with GitHub Pages from `docs/` on `main`:

**<https://kelechiomeje02-ai.github.io/CueFrame/>**

It is static HTML/CSS (no build step, no tracking, no external fonts) and links to the APK release asset.
