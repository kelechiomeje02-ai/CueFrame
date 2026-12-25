# CueFrame

**Post on cue.** CueFrame is a free **Android app** for scheduling TikTok videos from your phone. Pick a video, write a caption (or let **AI Captioner** write one), choose a time. When the moment comes, CueFrame raises a notification and opens TikTok with the video and caption ready — **you tap Post in TikTok to publish**.

Version 1.2 adds an in-app **TikTok account** sign-in card, **AI Captioner**, and an **AI Tag** button that adds a random mix of @handles from your own saved tag list.

**Website & download:** <https://kelechiomeje02-ai.github.io/CueFrame/>
**Download APK (v1.2.0):** <https://github.com/kelechiomeje02-ai/CueFrame/releases/download/v1.2.0/CueFrame-v1.2.0.apk>
**Source:** <https://github.com/kelechiomeje02-ai/CueFrame>

![CueFrame for Android — signed-in account card and composer](docs/android-hero.png)

> The screenshots use a demo TikTok handle (`@creator`) and demo tag-list names. **Android's final tap is yours.** CueFrame for Android is a local scheduler and hand-off: Android does not let one app press Post inside TikTok for you. CueFrame prepares the post, cues you at the right time and opens TikTok's editor — you tap **Post**. The original Windows desktop app, which posts through Chrome automatically, is still in this repository (see [Windows desktop source](#windows-desktop-source)).

---

## What's new in 1.2.0

- **TikTok account card** — sign in through TikTok's own login page inside CueFrame. Once TikTok shows your signed-in profile, CueFrame reads your handle and display name and shows **@yourhandle** with a **Sign out of TikTok** button.
- **AI Captioner** — an on-device, template-based caption idea generator with five vibe choices, an optional topic field and hashtags. Every press gives another variation.
- **AI Tag** — add TikTok friends to your own **People to tag** list, then press **AI Tag**. Each press randomly picks 1–3 people from your list and adds their @handles to the caption; pressing again replaces the previous auto-tag block with a different mix.
- **Tag-list manager** — add, validate, remove and persist up to 100 usernames locally.

![CueFrame AI Studio — AI Captioner, AI Tag, topic field, vibes and tag list](docs/android-ai.png)

---

## What it does

- **Choose a video** from your phone: MP4, MOV, WebM or AVI, up to 1 GB. CueFrame copies it into its own private storage so a later cue still works if the original file moves.
- **TikTok account** — tap **Sign in to TikTok**. TikTok's own login page opens inside CueFrame, so CueFrame never sees your password. After you sign in it shows your profile (handle + display name). **Sign out of TikTok** clears CueFrame's account state and WebView cookies.
- **Write the caption** with a live counter (TikTok allows 4,000 characters). The caption is passed to TikTok and copied to the clipboard as a backup.
- **AI Captioner** — choose a vibe (*Surprise me, Chill, Fun, Hype, Aesthetic*), optionally enter a topic, and tap **AI Captioner**. It builds a caption from templates and your words, then adds three hashtags. It runs entirely on the phone: no language model, no API key, no upload.
- **AI Tag** — opens with your tag list; each press picks a random selection of 1–3 saved @handles and appends them to the caption. Tap again for a different mix. Add or remove handles under **People to tag**.
- **Choose the moment** with a local date-and-time picker or quick presets: +1 hour, +3 hours, tomorrow 9 AM or 7 PM.
- **Save drafts** that stay on the phone until you schedule them.
- **A local queue** with clear states: Draft, Scheduled, Ready to post, Opened in TikTok, Missed.
- **A real cue.** At the scheduled time an Android alarm fires and CueFrame posts a high-priority notification with your caption preview and an **Open TikTok** action.
- **Hand-off to TikTok.** Tapping the cue opens TikTok's editor with your video attached and the caption ready. Set the audience/sounds if you want, then tap **Post**.

---

## How it works

```
 TikTok web login (inside the app) ─► handle + display name shown in account card
        (cookies stay in CueFrame's WebView; Sign out clears them)

 AI Captioner / AI Tag (on-device) ─► builds the caption text
 pick video ──► copy into private storage ──► local queue (draft / scheduled)
                                                    │
                                           AlarmManager exact alarm (when allowed)
                                                    │
                                                    ▼
                              "Time to post on TikTok" notification
                                                    │  Open TikTok
                                                    ▼
                         ACTION_SEND (video/* + caption + read grant) ──► TikTok editor
                                                                              │
                                                                    you tap Post
```

1. **Sign in (optional, for your profile).** The TikTok account card opens TikTok's own `tiktok.com/login` page in an in-app WebView. CueFrame polls the signed-in page's embedded profile data and saves the handle and display name locally. This does **not** import your contacts or messages.
2. **Import.** The Android document picker returns a video; CueFrame copies it to app-private storage, reads its size and duration, and shows it in the composer.
3. **Caption.** Type it yourself, use **AI Captioner** for an on-device idea, and optionally press **AI Tag** to append @handles from your saved tag list.
4. **Draft or schedule.** A draft is only local. Scheduling validates the choice (video, caption length ≤ 4,000, at least two minutes ahead), stores the post and registers an `AlarmManager` alarm for that exact timestamp.
5. **Cue.** When the alarm fires, the post becomes **Ready to post** and a high-priority notification appears: *Time to post on TikTok*, your caption, and **Open TikTok**. (On a locked/off screen, Android may show the cue full-screen, subject to its full-screen-intent policy.)
6. **Hand-off.** Tapping the notification or **Open TikTok** opens the installed TikTok app with an `ACTION_SEND` intent (`video/*`, `EXTRA_STREAM` pointing to a read-granted `content://` URI, `EXTRA_TEXT` with the caption). The caption is also placed on the clipboard.
7. **You finish in TikTok.** Choose the audience, sounds or other options there and tap **Post**. CueFrame then marks its entry **Opened in TikTok** — it cannot see whether you actually tapped Post, so check TikTok before opening the same entry again.

If the phone was off or busy at the due time, the post becomes **Missed** after five minutes; nothing is sent to TikTok by CueFrame. Future alarms are re-armed after a reboot or app update.

---

## Download & install

[**Download CueFrame-v1.2.0.apk**](https://github.com/kelechiomeje02-ai/CueFrame/releases/download/v1.2.0/CueFrame-v1.2.0.apk) (706,200 bytes, Android 8.0+).

SHA-256: `0f5b9ba0932a723252d71ce03a5e552a1761ad73d4a745810be9e55fe5c50647`

1. Open the download on your Android phone and tap the APK.
2. If asked, allow your browser or file manager to install unknown apps, then confirm the install.
3. Open **CueFrame**. Tap **Sign in to TikTok** and sign in on TikTok's own page (use *phone / email / username*; decline TikTok's “Get the full app experience” sheet with **Not now**). CueFrame detects your handle when TikTok finishes signing in. This step is optional for scheduling, but it is needed to show your profile in the app.
4. When the banner offers **Allow** for notifications, accept it.
5. On Android 12+, also allow **Alarms & reminders** when the banner offers **Enable**. Without it CueFrame still schedules, but Android may deliver the cue late.
6. Keep **TikTok installed and signed in** to the account you want to post from. CueFrame opens TikTok's editor with the video and caption; the final **Post** tap happens in the TikTok app.

You can also install from a computer with ADB: `adb install CueFrame-v1.2.0.apk`.

---

## Using CueFrame

### TikTok account card

The card at the top of the app shows either **Not signed in** with a **Sign in to TikTok** button, or **@yourhandle** with your display name and **Sign out of TikTok**.

- **Sign in** opens TikTok's real login page inside CueFrame. CueFrame never renders its own password form and never receives your password.
- TikTok's web login may show a *Get the full app experience* sheet — tap **Not now** to reach the login options.
- Use **Use phone / email / username**. Google / Facebook / Apple sign-in inside an embedded browser may not complete; CueFrame has not verified those paths.
- CueFrame reads the handle and display name that TikTok embeds in the signed-in page, and stores them locally. It also keeps TikTok's cookies in CueFrame's own WebView cookie jar, so the next app launch stays signed in.
- **Sign out** clears the stored handle/display name and removes CueFrame's WebView cookies. It does not sign you out of the TikTok app and does not touch your queue or tag list.
- **The signed-in account here is for display/profile in CueFrame.** Posting still happens through the TikTok app and uses whichever account is signed in there. Check that the TikTok app is on the account you want.
- CueFrame does **not** use TikTok's official Login Kit (no developer client key/secret is configured) and does **not** access direct messages, contact lists, followers or the TikTok API.

### AI Studio

- **Caption topic (optional)** — type a short phrase such as `morning coffee`. If left blank, CueFrame uses your current caption text (when it was not just generated), then the video filename, then `today`.
- **Vibe** — *Surprise me* picks a random template family; otherwise choose *Chill*, *Fun*, *Hype* or *Aesthetic*.
- **AI Captioner** — builds a caption from one of 16 local templates, your topic, an emoji, and three hashtags (vibe-based plus keyword-based where possible). It replaces the caption field. Press it repeatedly for variations; edit the result freely before saving.
- **AI Tag** — with a saved tag list, shuffles the list and appends 1–3 random `@handles` on a new line. If the caption still ends with the previous auto-tag block, the new press replaces that block instead of piling tags up. If there is no tag yet, CueFrame opens the tag-list manager.
- **People to tag / Add people** — opens the tag-list manager. Type a TikTok username (with or without `@`), then **Add**. Handles are validated (2–24 letters, numbers, `.` or `_`), de-duplicated case-insensitively and limited to 100. Tap **×** to remove a name. The list is stored only on this phone.
- **AI Captioner is an on-device idea engine, not a large language model.** It uses templates + your words and runs locally with no API key or network. **AI Tag only uses the list you add**; it does not read TikTok friends, contacts or DMs.

### Composer

- **01 Video** — tap *Choose a video*. The copy is stored in CueFrame's app-private `files/videos` folder. Formats: `.mp4`, `.mov`, `.m4v`, `.webm`, `.avi`; maximum 1 GB.
- **02 Caption** — up to 4,000 characters with a live counter. The caption is sent with the share intent and copied to the clipboard when you open TikTok.
- **03 Timing** — local date/time picker and quick presets. CueFrame requires a time at least two minutes ahead.
- **Schedule post** — validates, stores the post and registers the alarm. If notifications are not allowed yet, CueFrame asks for permission and shows what to do.
- **Save draft** — stores the post on the phone only; no alarm is set.
- When editing a Draft, Scheduled, Ready or Opened entry, **Saving returns this entry to Drafts**.

### Queue

Tabs: **All / Drafts / Scheduled / Sent** with live counts. Each card shows its state, time, caption, filename and duration/size where available.

| State | Meaning | Actions |
|---|---|---|
| **Draft** | Saved on this phone only. Nothing was sent to TikTok. | Edit, Open TikTok now, Delete |
| **Scheduled** | Waiting for its alarm. Keep the phone on; do not force-stop CueFrame. | Edit, Open TikTok now, Cancel |
| **Ready to post** | The cue fired. This entry is due now. | Open TikTok, Snooze 5 min, Edit, Remove |
| **Opened in TikTok** | CueFrame opened TikTok's editor with the video and caption. CueFrame cannot confirm whether you tapped Post. | Open TikTok again, Edit, Remove |
| **Missed** | The due time passed by more than five minutes while the phone was off or CueFrame could not run. Nothing was sent to TikTok. | Open TikTok, Edit, Remove |

- **Cancel** on a Scheduled card returns it to Drafts and removes the alarm; nothing is sent to TikTok.
- **Snooze 5 min** on a Ready card re-arms the alarm five minutes later.
- **Remove / Delete** deletes the local entry and copied video. It never deletes anything from TikTok.
- **Open TikTok now** on a Draft or Scheduled card does the hand-off immediately. For a Scheduled card, a failed attempt (for example, TikTok not installed) leaves the future alarm in place.

---

## Requirements & permissions

| | |
|---|---|
| Phone | Android 8.0 or newer (API 26+) |
| TikTok | The TikTok app installed and signed in to the account you want to post with |
| Internet | Needed for the optional in-app TikTok sign-in page (TikTok itself is loaded); everything else in CueFrame works without a CueFrame server |
| Notifications | Allowed for CueFrame, so the cue can reach you |
| Alarms & reminders | Allowed for minute-accurate cues; otherwise Android may run late |
| Download | A browser or file manager that can install an APK |

Permissions requested by the Android app:

| Permission | Why |
|---|---|
| `INTERNET` | Loads TikTok's own login page inside CueFrame. CueFrame has no backend and does not upload your queue, videos or tag list. |
| `POST_NOTIFICATIONS` | To show the “Time to post on TikTok” cue. |
| `SCHEDULE_EXACT_ALARM` | To fire at the minute you chose. CueFrame falls back to approximate timing when this is off. |
| `USE_FULL_SCREEN_INTENT` | Lets Android show the cue on a locked/off screen where its policy allows. |
| `RECEIVE_BOOT_COMPLETED` | Re-arms future alarms after a reboot or app update. |
| `VIBRATE` | Vibrates the cue notification. |

CueFrame does **not** request contacts, storage, location or account-manager access. It filters its package lookups to TikTok in the manifest (`<queries>`), as Android 11+ requires. The only network destination CueFrame itself opens is `tiktok.com` for login; share-intent content goes only to the TikTok app you open.

---

## Limits & honest notes

- **You must tap Post in TikTok.** Android does not allow CueFrame to press the button for you. CueFrame never calls a TikTok API and cannot read your account.
- **TikTok sign-in is a web login, not the official developer API.** It runs TikTok's own mobile login page inside a WebView and reads the public profile data that TikTok shows there. TikTok may challenge the login, change the page, or require verification; if it changes, sign-in detection may need updating. Social sign-in buttons were not verified; phone/email/username is the tested path.
- **The signed-in CueFrame account is not the TikTok app account.** Signing in inside CueFrame shows your profile on the card. The hand-off still opens the TikTok app's own editor and uses whichever account is signed in there. Make sure that account is the one you want to post from.
- **No automatic contacts.** CueFrame has no access to your TikTok DMs, friends, followers or phone contacts. AI Tag only uses the **People to tag** list you add yourself.
- **@handles are caption text.** AI Tag appends `@username` strings to the caption. Whether TikTok turns them into clickable mentions depends on TikTok's editor and the account; verify the mentions in TikTok before tapping Post. Do not tag people who have not agreed to be mentioned.
- **AI Captioner is template-based.** It is an on-device idea generator (16 templates, five vibe choices, topic keywords and hashtags), not a large language model. It makes no network request and has no API key. Edit its output before posting.
- **TikTok's own share screen does the rest.** CueFrame sends the video and caption using Android's standard `ACTION_SEND` intent. The audience/sounds/other editing options are chosen inside TikTok. TikTok may change how it handles shared videos in a future version.
- **What CueFrame cannot confirm.** After opening TikTok it marks the entry *Opened in TikTok*. It cannot tell whether you tapped Post or backed out; check TikTok before sending the same entry again.
- **Timing depends on Android.** With *Alarms & reminders* allowed, CueFrame uses `setExactAndAllowWhileIdle`. If that permission is off, it falls back to approximate timing. Do Not Disturb, battery savers or aggressive OEM task killers can also delay or hide the cue. Keep the phone on and consider excluding CueFrame from battery optimisation.
- **If the moment is missed by more than five minutes**, the entry becomes *Missed* and is not sent automatically later.
- **One video per entry, up to 1 GB.** CueFrame copies the file and reads its metadata with Android's `MediaMetadataRetriever`; it does not transcode. H.264 MP4 is the safest choice.
- **No automatic caption retry.** The caption is sent as `EXTRA_TEXT` and copied to the clipboard. If TikTok does not prefill it, paste it into TikTok's caption field (long-press → Paste).
- **No analytics or CueFrame backend.** The queue, tag list and account display name are local. The TikTok login page loads in WebView; that page belongs to TikTok.
- **Android only** for the APK. The Windows app remains source-only in this repo. See below.

---

## Security & privacy

- **TikTok sign-in runs on TikTok's page.** CueFrame never creates a password field and never sees or stores your password. The login page is loaded over HTTPS directly from `tiktok.com`. CueFrame does not modify the login form; after TikTok renders a signed-in page it runs a small read-only check to pick up the handle and display name shown there.
- **Local account data.** After a successful sign-in CueFrame stores your handle and display name in app-private `SharedPreferences`. TikTok's session cookies live in CueFrame's own WebView cookie jar, separate from your browser. **Sign out of TikTok** clears both the account state and CueFrame's WebView cookies.
- **Internet permission exists only for that login page.** CueFrame has no server, no analytics, no third-party SDKs, no ads and no remote account. Queue data, videos, tag list and settings stay on the phone.
- **The tag list is yours.** Handles are stored locally in `SharedPreferences` and never sent to a CueFrame service. AI Captioner and AI Tag run locally.
- **Nothing exposed to other apps.** `LoginActivity`, `PostActivity`, the alarm receiver and the video content provider are not exported. The boot receiver only listens for the system's `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` broadcasts. Videos can be read only through a temporary read grant attached to a share intent.
- **Private storage.** The queue and tag list are in app-private `SharedPreferences`; copied videos are in app-private `files/videos`. Uninstalling CueFrame deletes them.
- **File picker.** CueFrame reads only the one video you choose through Android's document picker, then copies it into its own storage. It declares no broad storage permission.

---

## Build from source (Android)

The Android project is in [`android/`](android/) and uses Java + the platform SDK (no third-party app libraries).

```powershell
cd android
gradlew.bat assembleDebug
```

Open the `android` folder in Android Studio for a full IDE build. The project uses `compileSdk 37`, `buildToolsVersion 36.0.0`, `minSdk 26` and `targetSdk 33`, with Gradle 9.9.1 via the included wrapper. The release APK is zipaligned and signed with CueFrame's release key; the key is kept out of this repository. Debug builds use the standard Android debug key.

| Android source | Purpose |
|---|---|
| `MainActivity.java` | WebView host, `@JavascriptInterface` bridge, video picker/import, queue actions, notification permission, exact-alarm settings, account card bridge, tag-list bridge. |
| `LoginActivity.java` | In-app TikTok login WebView, signed-in handle/nickname detection, cookie handling. |
| `TikTokAccountStore.java` | Local handle/display-name storage for the account card. |
| `Post.java`, `PostStore.java` | Local post model and SharedPreferences-backed queue; copied-video cleanup; tag-list validation/storage. |
| `AlarmScheduler.java`, `ReminderReceiver.java`, `BootReceiver.java` | Exact alarm registration, due cue, missed detection, reboot/update re-arming. |
| `NotificationHelper.java` | High-priority “Time to post on TikTok” notification with an Open TikTok action. |
| `TikTokShare.java`, `CueVideoProvider.java`, `PostActivity.java` | Android share intent to TikTok, read-granted `content://` video provider, hand-off activity. |
| `assets/www/index.html` | The on-device UI (HTML/CSS/JS) loaded locally by WebView: composer, account card, AI Studio, tag manager, queue. |
| `res/` | App icon, notification icon, colors, strings and themes. |

---

## Windows desktop source

The original **Windows 10/11** app is still in this repository: `app.py`, `scheduler.py`, `tiktok_poster.py`, `templates/`, `static/` and the `setup.bat` / `CueFrame.bat` launchers. It is a local Flask UI that drives TikTok Studio through Chrome/Playwright at the due time. It opens its own local page automatically when you double-click `CueFrame.bat` after running `setup.bat` once.

Unlike the Android APK, the Windows version is a desktop source download — it is not the release asset. The tested Windows suite is still included: **26 tests pass** (`run_tests.bat` or `python -m unittest discover -s tests -v`). Its screenshot is at [`docs/screenshot.png`](docs/screenshot.png).

---

## Verified behaviour (v1.2.0)

- **Android APK built and signed**: `CueFrame-v1.2.0.apk`, versionName `1.2.0`, versionCode `4`; `apksigner verify` passes with v2 and v3 signatures.
- **TikTok sign-in screen**: `Sign in to TikTok` opens TikTok's own `Log in | TikTok` page inside CueFrame. The phone/email/username form loads (phone field and tabs visible).
- **Account detection**: using a signed-in TikTok session (cookies temporarily transferred to the emulator WebView for testing), CueFrame read the profile, closed the login screen, displayed the TikTok handle/display name on the account card, and **Sign out of TikTok** cleared the account state. Cookies were also removed from CueFrame's WebView.
- **AI Captioner**: with topic `morning coffee` and the Chill vibe, three successive presses produced three different captions, all containing the topic and three hashtags. No page or console errors.
- **AI Tag**: added four test usernames through the **People to tag** manager; invalid input and duplicates were rejected; native storage persisted the list across a page reload. Six presses of **AI Tag** produced five distinct 1–3-handle mixes, and each press replaced the previous auto-tag block (no accumulation).
- **v1.1 base flows** (previously verified and still present): video picker → draft → edit → schedule → registered `RTC_WAKEUP` alarm → cue notification → TikTok share hand-off. The v1.2.0 release APK was installed and launched; Android 17 (API 37) emulator.
- **Windows suite**: 26/26 tests pass.

---

## Project map

| Path | Purpose |
|---|---|
| `android/` | Android APK source, Gradle wrapper, local WebView UI. |
| `docs/index.html` | Public GitHub Pages landing/download site for the APK. |
| `docs/android-hero.png`, `docs/android-ai.png`, `docs/android-queue.png`, `docs/android-notification.png` | Android app screenshots (demo account) and the real cue notification. |
| `docs/screenshot.png` | Screenshot of the Windows desktop source. |
| `app.py`, `scheduler.py`, `tiktok_poster.py` | Windows desktop app (Chrome/TikTok Studio automation). |
| `templates/`, `static/` | Windows desktop web UI. |
| `tests/` | Windows desktop test-suite and fake poster. |
| `setup.bat`, `CueFrame.bat`, `run_tests.bat` | Windows launchers. |

## Public website

The landing/download page lives in [`docs/index.html`](docs/index.html) and is published with GitHub Pages from `docs/` on `main`:

**<https://kelechiomeje02-ai.github.io/CueFrame/>**

It is static HTML/CSS (no build step, no tracking, no external fonts) and links to the APK release asset.
