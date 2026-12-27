# CueFrame v2.0.1 — no Buffer API key, no third-party scheduler

**Released:** 27 December 2026

CueFrame 2.0.1 removes the Buffer Cloud experiment. You no longer need a Buffer account, a Buffer API key or any third-party publishing service. Install CueFrame, use your own TikTok account and schedule videos — **Automatic** posts from your phone at the due time, and **Remind me** cues you to finish in TikTok.

**Download:** `CueFrame-v2.0.1.apk` (**1,109,753 bytes** · about 1.06 MB · Android 8.0+)

**SHA-256:** `6a7a2a4b392874b230246f2ac9a96c65303655c1523d908f2fe057f58465a29f`

**Release page:** <https://github.com/kelechiomeje02-ai/CueFrame/releases/tag/v2.0.1>

---

## What changed

### Buffer Cloud and the API-key requirement are gone

- **No Buffer card or API-key field.** The home screen no longer has a Buffer Cloud card, connection state, channel picker, API-key input or "Get a key" link. Nothing in the app asks for a Buffer key.
- **No Buffer publishing option.** The composer's Publishing mode selector offers exactly two routes: **Automatic — post from this phone** and **Remind me — finish in TikTok**.
- **Dead code and dependency removed.** `BufferClient.java`, `BufferConfig.java`, the Buffer bridge methods, Buffer validation/rules, remote status sync/cancel paths and the last lingering Buffer-only notification/alarm code were deleted. The **OkHttp** dependency was removed because only the Buffer upload client used it.
- **No Buffer network traffic or stored key in the new version.** CueFrame 2.0.1 does not contact `api.buffer.com` or `uploads.buffer.com`, has no Buffer settings store and never reads or writes a Buffer API key. The only network endpoints are TikTok's own login, Studio and share hosts.
- **Smaller download.** The APK drops from 1,540,008 bytes (2.0.0) to **1,109,753 bytes** — 430,255 bytes smaller, about 430 KB.

### The publishing pipeline that remains

Everything that made 2.0.0 a complete local scheduler still works, without any third-party service:

- **Automatic — post from this phone.** An exact alarm and foreground service upload at the due time through the installed TikTok app (when **TikTok app control** is ON) or TikTok Studio with CueFrame's own TikTok WebView sign-in; CueFrame fills the caption and audience and presses Post. The captions, audience verification, publish confirmation and best-effort link capture are unchanged.
- **Remind me — finish in TikTok.** No TikTok web sign-in inside CueFrame is needed. At the due time CueFrame raises a high-priority notification and opens TikTok's share editor with the video and caption; you add trending audio, polls or covers and tap Post. The card records **Opened in TikTok**, not Posted.
- **Next-slot weekly posting plan.** Add recurring weekly times (Every day, Weekdays, Weekends or one weekday), one post per slot. The composer's **Next slot** fills the earliest open future slot; custom **Pick time** entries stay pinned. Changing the plan repacks only queue-managed posts; removing every slot leaves existing times untouched. The plan still respects local DST.
- **Live upload progress and upload time.** TikTok Studio progress appears as a percentage on the card and in the ongoing notification, and completed cards show the upload duration.
- **Media preflight.** Import still records duration, size, dimensions, video/audio codec, frame rate, bitrate and SHA-256, and the composer warns about slow or risky formats (H.265/HEVC, AV1, high bitrate and similar).
- **Safe retries.** Only failures before the irreversible Post click retry automatically: first wait 45 seconds, second wait 180 seconds, at most three attempts. Once Post was clicked, or an upload was interrupted mid-post, the entry becomes **Needs review** and is never auto-retried; manual "Try again" asks for duplicate confirmation.
- **Race-safe queue.** The service atomically claims a due Automatic post as **Posting to TikTok** under the same lock as a posting-plan reflow, so a plan edit cannot hijack an in-flight post or schedule it twice.
- **Reliability features.** 30-second watchdog alarms, overdue recovery, boot/update re-arming, duplicate-safe review state, the optional TikTok-only Accessibility app-control fast route with fallback to Studio, notifications and battery-optimisation prompts.
- **AI Studio.** AI Captioner (on-device template-based caption ideas) and AI Tag (10 random saved mutual-friends handles) remain local; no contacts, follower or DM access.
- **Drafts, stats, queue filters and local-only storage.** The queue, posting plan, copied videos, account handle and tag list stay in app-private storage. There is no CueFrame backend, no analytics and no ads.

### Upgrading from 2.0.0

Installing 2.0.1 over 2.0.0 with the same signing key upgrades in place (`versionCode 13` > `12`, `versionName 2.0.1`). Existing local entries are migrated automatically on launch, and the old Buffer settings are ignored:

- A 2.0.0 entry that was **Uploading to Buffer** with no remote post created yet becomes **Couldn't post** with a note that nothing was scheduled; tap **Retry now** to post it from the phone.
- A 2.0.0 entry that was **Scheduled via Buffer** becomes **Needs review**, with a note to check or cancel it in Buffer before retrying here. CueFrame has no Buffer access anymore, so anything you scheduled in Buffer with your own account during the 2.0.0 window must be managed or cancelled in Buffer directly.
- Other legacy entries switch to **Automatic**; legacy Buffer fields are cleared and no old key is used.
- Drafts, Remind me entries and posting-plan slots are preserved.

If you never used Buffer Cloud, there is nothing to migrate — the app simply works with TikTok.

---

## Verification for this release

Verified on 27 December 2026:

- **Clean release build:** `assembleRelease` completed with Gradle 9.9.1 offline; `zipalign` aligned and `apksigner` signed with the existing CueFrame release key. Signature verification: **v2 scheme true, v3 scheme true** (v1 false, v3.1 false).
- **APK contents:** inspection of all DEX/assets found **0** occurrences of `okhttp3`, `BufferClient`, `BufferConfig`, `api.buffer.com`, `uploads.buffer.com`, `connectBuffer` and `buffer-token`. The APK has no native libraries and a single DEX.
- **UI:** source and rendered UI contain no Buffer card, API-key field or Buffer mode. Headless-browser tests assert the mode selector has exactly the two local options.
- **Automated tests — 37 pass** (`python -m unittest discover -s tests -v`):
  - 26 Windows desktop scheduler/UI tests.
  - 6 Android static release checks: version/manifest, no Buffer client/API prompt/OkHttp, preflight/retry/posting-plan/atomic-claim/migration wiring, UI modes/progress, and valid JavaScript progress bridge.
  - 5 headless Chromium tests against the real Android UI with a stubbed native bridge: no Buffer/API prompt, next-slot plan filling plus Automatic payload metadata, Remind me scheduling without a TikTok web sign-in, plan removal, and queue cards showing progress, route actions and no Buffer actions.
  - JVM posting-plan smoke checks: next slot, occupied-slot skip, excluded-post reuse, weekly rollover, empty plan, passed-slot rollover and a US DST transition.
- **Signed APK on Android emulator:** the signed `CueFrame-v2.0.1.apk` was installed and launched on the API 37 emulator (AVD `Medium_Phone_API_37.0`). The home screen showed the new "No API keys, no third-party scheduler" copy and no Buffer card; the composer's Publishing mode showed **Automatic** with **Remind me** as the only other option; Next-slot timing resolved to the next open posting-plan slot. The app stayed in the foreground and rendered without errors.

### Not live-tested in this pass

- A new end-to-end **Automatic** publish against a live TikTok account/session, including TikTok Studio's current upload UI.
- A live **Remind me** share-editor hand-off and final TikTok post.
- Actual view counts, reach or TikTok's current rate limits.

Automatic remains best-effort UI automation of TikTok's current surfaces, not an official TikTok API. TikTok can change its pages or app, require verification or limit uploads. Supervise your first scheduled post with your own account.

---

## Install

1. On your Android phone (Android 8.0+), download `CueFrame-v2.0.1.apk` from the release page or the website.
2. Verify the SHA-256 if you want to check the download: `6a7a2a4b392874b230246f2ac9a96c65303655c1523d908f2fe057f58465a29f`.
3. Open the APK and allow install from your browser/file manager if prompted. It upgrades over 2.0.0 with the same key.
4. Open CueFrame and allow notifications, **Alarms & reminders**, and the battery-optimisation exemption so scheduled jobs can run.
5. **Automatic:** tap **Sign in to TikTok**, sign in on TikTok's own in-app login page, and optionally enable **TikTok app control** (TikTok-only Accessibility plus Display over other apps) for the installed-app route.
6. **Remind me:** no in-app TikTok sign-in is required; just allow notifications and finish in TikTok when cued.
7. Add posting-plan times, pick a video and mode, and schedule. No Buffer account or API key step exists.

## Files

| File | Notes |
|---|---|
| `CueFrame-v2.0.1.apk` | Signed release APK, 1,109,753 bytes, versionCode 13 / versionName 2.0.1 |
| `CueFrame-v2.0.1.apk.sha256` | SHA-256 checksum file for the APK |
| `CueFrame-v2.0.1-release-notes.md` | This document |

**Source:** <https://github.com/kelechiomeje02-ai/CueFrame>
**Website:** <https://kelechiomeje02-ai.github.io/CueFrame/>
**Previous release:** [CueFrame v2.0.0 release notes](CueFrame-v2.0.0-release-notes.md)

CueFrame is not affiliated with TikTok or Buffer. Buffer Cloud is no longer used; the Buffer product study in `docs/BUFFER_STUDY.md` is retained as historical design research only.
