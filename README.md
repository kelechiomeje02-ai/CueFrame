# CueFrame

**Post on cue.** CueFrame is a free **Android app** for scheduling TikTok videos from your phone. Pick a video, write a caption and choose a time. When the moment comes, CueFrame raises a notification and opens TikTok with the video and caption ready — **you tap Post in TikTok to publish**.

**Website & download:** <https://kelechiomeje02-ai.github.io/CueFrame/>
**Download APK (v1.1.0):** <https://github.com/kelechiomeje02-ai/CueFrame/releases/download/v1.1.0/CueFrame-v1.1.0.apk>
**Source:** <https://github.com/kelechiomeje02-ai/CueFrame>

![CueFrame for Android — composer and pipeline](docs/android-hero.png)

> **Android's final tap is yours.** CueFrame for Android is a local scheduler and hand-off: Android does not let one app press Post inside TikTok for you. CueFrame prepares the post, cues you at the right time and opens TikTok's editor — you tap **Post**. The original Windows desktop app, which posts through Chrome automatically, is still in this repository (see [Windows desktop source](#windows-desktop-source)).

---

## What it does

- **Pick a video** from your phone: MP4, MOV, WebM or AVI, up to 1 GB. CueFrame copies it into its own private storage so a later cue still works if the original file moves.
- **Write the caption** with a live counter (TikTok allows 4,000 characters). The caption is passed to TikTok and copied to the clipboard as a backup.
- **Choose the moment** with a local date-and-time picker or quick presets: +1 hour, +3 hours, tomorrow 9 AM or 7 PM.
- **Save drafts** that stay on the phone until you schedule them.
- **A local queue** with clear states: Draft, Scheduled, Ready to post, Opened in TikTok, Missed.
- **A real cue.** At the scheduled time an Android alarm fires and CueFrame posts a high-priority notification with your caption preview and an **Open TikTok** action.
- **Hand-off to TikTok.** Tapping the cue opens TikTok's editor with your video attached and the caption ready. Set the audience/sounds if you want, then tap **Post**.
- **No account, no cloud, no tracking.** CueFrame has **no INTERNET permission**. Its queue, alarms and copied videos all stay on the phone.

---

## How it works

```
                   everything below happens on this phone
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

1. **Import.** The Android document picker returns a video; CueFrame copies it to app-private storage, reads its size and duration, and shows it in the composer.
2. **Draft or schedule.** A draft is only local. Scheduling validates the choice (video, caption length ≤ 4,000, at least two minutes ahead), stores the post and registers an `AlarmManager` alarm for that exact timestamp.
3. **Cue.** When the alarm fires, the post becomes **Ready to post** and a high-priority notification appears: *Time to post on TikTok*, your caption, and **Open TikTok**. (On a locked/off screen, Android may show the cue full-screen, subject to its full-screen-intent policy.)
4. **Hand-off.** Tapping the notification or **Open TikTok** starts a small foreground step that opens the installed TikTok app with an `ACTION_SEND` intent (`video/*`, `EXTRA_STREAM` pointing to a read-granted `content://` URI, `EXTRA_TEXT` with the caption). The caption is also placed on the clipboard.
5. **You finish in TikTok.** Choose the audience, sounds or other options there and tap **Post**. CueFrame then marks its entry **Opened in TikTok** — it cannot see whether you actually tapped Post, so check TikTok before opening the same entry again.

If the phone was off or busy at the due time, the post becomes **Missed** after five minutes; nothing is sent to TikTok by CueFrame. Future alarms are re-armed after a reboot or app update.

---

## Download & install

[**Download CueFrame-v1.1.0.apk**](https://github.com/kelechiomeje02-ai/CueFrame/releases/download/v1.1.0/CueFrame-v1.1.0.apk) (693,912 bytes, Android 8.0+).

SHA-256: `0ecbf11104bde7375f814ce49db84afc8b134e85a488fd98841fc2d91760161c`

1. Open the download on your Android phone and tap the APK.
2. If asked, allow your browser or file manager to install unknown apps, then confirm the install.
3. Open **CueFrame**. When the banner offers **Allow** for notifications, accept it.
4. On Android 12+, also allow **Alarms & reminders** when the banner offers **Enable**. Without it CueFrame still schedules, but Android may deliver the cue late.
5. Keep **TikTok installed and signed in**. CueFrame opens TikTok's editor; it does not sign you in or store your account.

You can also install from a computer with ADB: `adb install CueFrame-v1.1.0.apk`.

---

## Using CueFrame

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
| TikTok | The TikTok app installed and signed in to your account |
| Notifications | Allowed for CueFrame, so the cue can reach you |
| Alarms & reminders | Allowed for minute-accurate cues; otherwise Android may run late |
| Download | A browser or file manager that can install an APK |

CueFrame requests only phone-local permissions:

| Permission | Why |
|---|---|
| `POST_NOTIFICATIONS` | To show the “Time to post on TikTok” cue. |
| `SCHEDULE_EXACT_ALARM` | To fire at the minute you chose. CueFrame falls back to approximate timing when this is off. |
| `USE_FULL_SCREEN_INTENT` | Lets Android show the cue on a locked/off screen where its policy allows. |
| `RECEIVE_BOOT_COMPLETED` | Re-arms future alarms after a reboot or app update. |
| `VIBRATE` | Vibrates the cue notification. |

CueFrame does **not** request `INTERNET`, contacts, storage, location or account access. It also filters its package lookups to TikTok in the manifest (`<queries>`), as Android 11+ requires.

---

## Limits & honest notes

- **You must tap Post in TikTok.** Android does not allow CueFrame to press the button for you. CueFrame never calls a TikTok API and cannot read your account.
- **TikTok's own share screen does the rest.** CueFrame sends the video and caption using Android's standard `ACTION_SEND` intent. The audience/sounds/other editing options are chosen inside TikTok. TikTok may change how it handles shared videos in a future version.
- **What CueFrame cannot confirm.** After opening TikTok it marks the entry *Opened in TikTok*. It cannot tell whether you tapped Post or backed out; check TikTok before sending the same entry again.
- **Timing depends on Android.** With *Alarms & reminders* allowed, CueFrame uses `setExactAndAllowWhileIdle`. If that permission is off, it falls back to approximate timing. Do Not Disturb, battery savers or aggressive OEM task killers can also delay or hide the cue. Keep the phone on and consider excluding CueFrame from battery optimisation.
- **If the moment is missed by more than five minutes**, the entry becomes *Missed* and is not sent automatically later.
- **One video per entry, up to 1 GB.** CueFrame copies the file and reads its metadata with Android's `MediaMetadataRetriever`; it does not transcode. H.264 MP4 is the safest choice.
- **No automatic caption retry.** The caption is sent as `EXTRA_TEXT` and copied to the clipboard. If TikTok does not prefill it, paste it into TikTok's caption field (long-press → Paste).
- **No TikTok confirmation or analytics.** The phone-only design intentionally has no network access; the TikTok app owns the actual upload and post.
- **Android only** for the APK. The Windows app remains source-only in this repo. See below.

---

## Security & privacy

- **No INTERNET permission.** The Android app cannot upload your data anywhere. Only the TikTok app you explicitly open receives the shared video.
- **No account or password is ever typed into CueFrame.** You sign in inside TikTok itself.
- **No analytics, no third-party SDKs, no ads.** The Android app is plain Java plus the system WebView and Android APIs. Its UI is loaded from local assets.
- **Nothing exposed to other apps.** `PostActivity`, the alarm receiver and the video content provider are not exported. The boot receiver only listens for the system's `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` broadcasts. Videos can be read only through a temporary read grant attached to a share intent.
- **Private storage.** The queue is in this app's private `SharedPreferences`; copied videos are in app-private `files/videos`. Uninstalling CueFrame deletes them.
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
| `MainActivity.java` | WebView host, `@JavascriptInterface` bridge, video picker/import, queue actions, notification permission, exact-alarm settings. |
| `Post.java`, `PostStore.java` | Local post model and SharedPreferences-backed queue; copied-video cleanup. |
| `AlarmScheduler.java`, `ReminderReceiver.java`, `BootReceiver.java` | Exact alarm registration, due cue, missed detection, reboot/update re-arming. |
| `NotificationHelper.java` | High-priority “Time to post on TikTok” notification with an Open TikTok action. |
| `TikTokShare.java`, `CueVideoProvider.java`, `PostActivity.java` | Android share intent to TikTok, read-granted `content://` video provider, hand-off activity. |
| `assets/www/index.html` | The on-device UI (HTML/CSS/JS) loaded locally by WebView. |
| `res/` | App icon, notification icon, colors, strings and themes. |

---

## Windows desktop source

The original **Windows 10/11** app is still in this repository: `app.py`, `scheduler.py`, `tiktok_poster.py`, `templates/`, `static/` and the `setup.bat` / `CueFrame.bat` launchers. It is a local Flask UI that drives TikTok Studio through Chrome/Playwright at the due time. It opens its own local page automatically when you double-click `CueFrame.bat` after running `setup.bat` once.

Unlike the Android APK, the Windows version is a desktop source download — it is not the release asset. The tested Windows suite is still included: **26 tests pass** (`run_tests.bat` or `python -m unittest discover -s tests -v`). Its screenshot is at [`docs/screenshot.png`](docs/screenshot.png).

---

## Verified behaviour

- **Android APK built and signed**: `CueFrame-v1.1.0.apk`, versionName `1.1.0`, versionCode `3`; `apksigner verify` passes with v2 and v3 signatures.
- **Installed and run on an Android 17 (API 37) emulator**: the local WebView UI loaded, permissions were recognised, and the signed release APK launched with an empty queue.
- **Video picker → draft → edit → schedule** verified through the real Android document picker: a 51,318-byte sample was copied into app storage, shown as `0:02 · 50 KB`, saved as a draft, edited, and scheduled. `dumpsys alarm` showed the registered `RTC_WAKEUP` alarm at the chosen timestamp.
- **Due cue fired on time**: the post moved to *Ready to post*, and Android's notification shade showed the **Time to post on TikTok** notification with the caption and an **Open TikTok** action.
- **Hand-off verified** with a temporary test receiver installed under TikTok's package name: it received `CueFrame-sample.mp4` via the granted content URI, read all 51,318 bytes, and received the exact caption (`Behind the scenes at the studio\nMore soon.`). The post moved to *Opened in TikTok*. The test receiver was removed afterwards.
- **Missing-TikTok path verified**: tapping Open TikTok without TikTok installed shows “TikTok isn't installed on this phone…” and leaves the entry in the queue.
- **Android 11+ package visibility** handled with `<queries>` for the TikTok package names.
- **Windows suite**: 26/26 tests pass.

---

## Project map

| Path | Purpose |
|---|---|
| `android/` | Android APK source, Gradle wrapper, local WebView UI. |
| `docs/index.html` | Public GitHub Pages landing/download site for the APK. |
| `docs/android-hero.png`, `docs/android-queue.png`, `docs/android-notification.png` | Actual Android app screenshots and the real cue notification. |
| `docs/screenshot.png` | Screenshot of the Windows desktop source. |
| `app.py`, `scheduler.py`, `tiktok_poster.py` | Windows desktop app (Chrome/TikTok Studio automation). |
| `templates/`, `static/` | Windows desktop web UI. |
| `tests/` | Windows desktop test-suite and fake poster. |
| `setup.bat`, `CueFrame.bat`, `run_tests.bat` | Windows launchers. |

## Public website

The landing/download page lives in [`docs/index.html`](docs/index.html) and is published with GitHub Pages from `docs/` on `main`:

**<https://kelechiomeje02-ai.github.io/CueFrame/>**

It is static HTML/CSS (no build step, no tracking, no external fonts) and links to the APK release asset.
