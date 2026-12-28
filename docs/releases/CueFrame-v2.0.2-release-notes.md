# CueFrame v2.0.2 — no Accessibility service, simpler phone setup

**Released:** 27 December 2026

CueFrame 2.0.2 removes the optional **TikTok app control** fast route and with it the Android **Accessibility service** and **Display over other apps** requirements. Automatic now posts through **TikTok Studio** using your in-app TikTok sign-in; **Remind me** still opens TikTok’s share editor for your final tap. Nothing in the app asks for an Accessibility service, overlay permission, Buffer account or API key.

A new **Phone setup** card makes the remaining standard Android permissions easy to see and fix: Notifications, Alarms & reminders and Battery, each with a live status and a one-tap button.

**Download:** `CueFrame-v2.0.2.apk` (**1,101,505 bytes** · about 1.05 MB · Android 8.0+)

**SHA-256:** `9da8147725f67e3792b5e8440fcd279ac547efee80a510e217c366fc8cc4ce60`

**Release page:** <https://github.com/kelechiomeje02-ai/CueFrame/releases/tag/v2.0.2>

---

## What changed

### Accessibility and overlay permission are gone

- **Removed the TikTok app control route.** The fast route that opened the installed TikTok app, read its screen through an Accessibility service and tapped Next/caption/audience/Post is removed from the code, UI, manifest and resources.
- **Deleted `TikTokControlService.java` and `res/xml/tiktok_control_service.xml`.** The manifest no longer declares the service or `BIND_ACCESSIBILITY_SERVICE`.
- **Removed `SYSTEM_ALERT_WINDOW`.** CueFrame no longer asks for Display over other apps, and has no reason to draw over other apps.
- **Removed the app-control settings actions.** `MainActivity` no longer opens Accessibility details or overlay settings, exposes app-control state to the UI, or binds an app-control button.
- **No timer, fallback or timer-thread code for the app route remains.** `AutoPostService` is now a single on-device TikTok Studio worker with the same pre-Post retries, wake lock, progress and duplicate-safety rules.
- **Upgrade cleans up automatically.** On a phone that had “CueFrame TikTok app control” enabled, the service entry disappears when the app updates because the service no longer exists. The installed package requests neither permission.

### Automatic is TikTok Studio only

- **One Automatic route.** At the due time CueFrame opens TikTok Studio in its own WebView with the complete TikTok session saved when you tapped **Sign in to TikTok**. It supplies the video, writes the caption through Draft.js, selects and verifies the audience, presses Studio’s real **Post** button and waits for confirmation.
- **Sign-in is explained up front.** The composer shows “Automatic needs your TikTok sign-in” when you are signed out, blocks scheduling and scrolls to the sign-in button. The native scheduler still checks for a sign-in too.
- **Remind me stays sign-in-free.** It needs only notifications and the installed TikTok app; at the cue it opens TikTok’s share editor with the video and caption so you can add trending audio, a poll or a cover and tap Post yourself.
- **No hidden fallback.** Because there is no installed-app automation route, a TikTok Studio page change can fail an Automatic post. The honest fallback is **Remind me**, and the queue keeps the existing **Couldn't post** / **Needs review** distinction instead of silently retrying after Post.
- **Retained:** exact alarms + 30-second watchdog, boot/update re-arming, foreground service and partial wake lock, live upload progress and upload time, media metadata + SHA-256 preflight, safe pre-Post retries (45 s / 180 s, three attempts max), atomic queue claims, next-slot weekly posting plan, AI Captioner + AI Tag, drafts, filters, stats and notifications.

### Easier phone setup

- **New “Phone setup — Keep it on time” card.** The old app-control card is replaced with three rows:
  - **Notifications** — reminders, results and upload progress.
  - **Alarms & reminders** — exact timing for Automatic and Remind me.
  - **Battery** — keep CueFrame running around the due time.
- **Live status and targeted buttons.** Each row reads On/Off (or Unrestricted/Optimized for Battery) and shows **Allow** or **Open** only when it needs action. The card badge reads **READY** when everything is satisfied, otherwise **1 TO FIX / 2 TO FIX / 3 TO FIX**.
- **Battery can be revisited.** Before 2.0.2, battery optimisation was only prompted on first launch. The Battery row now opens Android’s “Let app always run in background?” prompt any time, and the card refreshes when you return.
- **First-launch walkthrough kept.** CueFrame still opens the standard Android prompts for notifications, Alarms & reminders and battery. The checklist is there afterwards if you skipped or later changed a setting.
- **Clearer account copy.** The account card, composer hint, schedule footnote and mode selector explain that TikTok sign-in is only for Automatic; Remind me doesn’t need it. The hero and setup card state plainly that no Accessibility service, screen-control permission or overlay access is used.
- **Smaller download.** The signed release is **1,101,505 bytes**, down from 1,109,753 bytes in 2.0.1 (`versionCode 14`, `versionName 2.0.2`).

### Why remove it instead of hiding it?

Accessibility is one of Android’s highest-trust permissions: once granted, an app can read screen content and act in other apps. CueFrame only ever used it for an optional faster route, while the core Automatic feature already worked through TikTok Studio with a normal in-app sign-in. Keeping the permission for an optional route made setup harder and asked for more trust than the feature needed. Removing it — rather than hiding the card — gives a simpler app with no leftover permission, service or code, and the **Phone setup** checklist covers everything that actually remains.

The alternative to UI automation is TikTok’s official Content Posting API, which needs a developer app, credentials and TikTok approval. CueFrame intentionally asks users for none of those. So the best no-key setup is: **Automatic through TikTok Studio, plus Remind me** for native TikTok features.

### Upgrading from 2.0.1

Installing 2.0.2 over 2.0.1 with the same signing key upgrades in place (`versionCode 14` > `13`). Queue entries, drafts, posting plan, videos, tags and the TikTok sign-in are preserved. No new permission is requested.

- Any old “CueFrame TikTok app control” entry in **Android Settings → Accessibility** disappears with the removed service. CueFrame no longer appears there as a service.
- Automatic posts that were scheduled in 2.0.1 already required a CueFrame TikTok sign-in (the scheduler enforced it), so they keep using the same TikTok Studio route.
- If TikTok Studio reports a sign-in problem at the due time, the entry becomes **Couldn't post** with the sign-in message; sign in again inside CueFrame and retry. **Remind me** entries are unaffected.

---

## Verification for this release

Verified on 27 December 2026:

- **Clean release build:** `assembleRelease` completed with Gradle 9.9.1 offline; `zipalign` aligned and `apksigner` signed with the existing CueFrame release key. Signature verification: **v2 scheme true, v3 scheme true** (v1 false, v3.1 false).
- **Permissions in the signed APK (`aapt2 dump badging`):** `POST_NOTIFICATIONS`, `INTERNET`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `SCHEDULE_EXACT_ALARM`, `USE_FULL_SCREEN_INTENT`, `RECEIVE_BOOT_COMPLETED`, `VIBRATE`. **No `SYSTEM_ALERT_WINDOW`, no `BIND_ACCESSIBILITY_SERVICE`.**
- **Manifest services:** only `AutoPostService` (`foregroundServiceType="dataSync"`). No Accessibility service, no app-control service, no `res/xml` accessibility config (the APK contains no `res/xml` entries).
- **APK content scan:** zero occurrences of `TikTokControlService`, `BIND_ACCESSIBILITY_SERVICE`, `SYSTEM_ALERT_WINDOW`, `canDrawOverlays`, `TikTok app control`, `BufferClient`, `okhttp3` in DEX/resources/assets. Generic `AccessibilityService` compatibility symbols from the AndroidX WebKit library remain in library bytecode; they are not declared as a service and no CueFrame class uses them. The authoritative checks are the manifest and installed-package permission/service lists above.
- **Automated tests — 40 pass** (`python -m unittest discover -s tests -v`):
  - 26 Windows desktop scheduler/UI tests.
  - 7 Android static release checks: version/manifest; no Accessibility service, overlay permission or `TikTokControlService`; no Buffer client/key prompt/OkHttp; preflight/retry/posting-plan/atomic-claim/migration wiring; Phone setup UI IDs; JavaScript progress bridge.
  - 7 headless Chromium tests against the real Android UI with a stubbed native bridge: no Buffer/API/app-control prompt; Phone setup statuses plus Notifications/Exact/Battery buttons; Automatic sign-in block while Remind me schedules without sign-in; next-slot plan filling and Automatic payload metadata; plan removal; queue cards with progress, route actions and per-card controls.
  - JVM posting-plan smoke checks: next slot, occupied-slot skip, excluded-post reuse, weekly rollover, empty plan, passed-slot rollover and a US DST transition.
- **Signed APK on Android emulator:** installed over 2.0.1 and launched on the API 37 emulator (AVD `Medium_Phone_API_37.0`). The home screen showed the new no-Accessibility copy and no app-control card. The Phone setup card read **1 TO FIX** with Battery **Optimized**; tapping **Open** launched Android’s “Let app always run in background?” dialog; after **Allow**, CueFrame returned with the card at **READY**, Battery **Unrestricted**, Notifications **On** and Alarms & reminders **On**. `enabled_accessibility_services` remained `null`, and the installed package reported neither `BIND_ACCESSIBILITY_SERVICE` nor `SYSTEM_ALERT_WINDOW`.
- **UI:** the composer’s Publishing mode selector has exactly **Automatic — post from this phone** and **Remind me — finish in TikTok**; Next-slot timing still resolves against the posting plan.

### Not live-tested in this pass

- A new end-to-end **Automatic** publish against a live TikTok account/session, including TikTok Studio’s current upload UI.
- A live **Remind me** share-editor hand-off and final TikTok post.
- Actual view counts, reach or TikTok’s current rate limits.

Automatic remains best-effort UI automation of TikTok Studio, not an official TikTok API. TikTok can change its pages, require verification or limit uploads. Supervise your first scheduled post with your own account, and use Remind me when you want native TikTok options or a manual final tap.

---

## Install

1. On your Android phone (Android 8.0+), download `CueFrame-v2.0.2.apk` from the release page or the website.
2. Optionally verify the SHA-256: `9da8147725f67e3792b5e8440fcd279ac547efee80a510e217c366fc8cc4ce60`.
3. Open the APK and allow install from your browser/file manager if prompted. It upgrades over 2.0.1 with the same key.
4. Open CueFrame. Approve the standard Android prompts for notifications, **Alarms & reminders** and battery optimisation; use the **Phone setup** card to see what’s still needed or reopen a setting.
5. **For Automatic:** tap **Sign in to TikTok** and sign in on TikTok’s own in-app login page.
6. **For Remind me:** no in-app TikTok sign-in is required; notifications and the installed TikTok app are enough.
7. Add posting-plan times, pick a video and mode, and schedule. There is no Accessibility, overlay, Buffer or API-key step.

## Files

| File | Notes |
|---|---|
| `CueFrame-v2.0.2.apk` | Signed release APK, 1,101,505 bytes, versionCode 14 / versionName 2.0.2 |
| `CueFrame-v2.0.2.apk.sha256` | SHA-256 checksum file for the APK |
| `CueFrame-v2.0.2-release-notes.md` | This document |

**Source:** <https://github.com/kelechiomeje02-ai/CueFrame>
**Website:** <https://kelechiomeje02-ai.github.io/CueFrame/>
**Previous release:** [CueFrame v2.0.1 release notes](CueFrame-v2.0.1-release-notes.md)

CueFrame is not affiliated with TikTok or Buffer. No Accessibility service, overlay permission or Buffer integration is part of this release.
