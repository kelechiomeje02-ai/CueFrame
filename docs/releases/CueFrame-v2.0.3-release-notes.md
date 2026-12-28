# CueFrame v2.0.3 — Automatic upload fix

**Released:** 27 December 2026

CueFrame 2.0.3 fixes the Automatic upload failure: **“Uploading the video to TikTok… 1%” followed by “TikTok did not finish receiving the video in time. Try again.”**

The app now hands your saved video directly to TikTok Studio’s page instead of trying to open Android’s file picker from a background service. No Accessibility service, overlay permission, Buffer key or API key is involved.

**Download:** `CueFrame-v2.0.3.apk` (**1,101,505 bytes** · about 1.05 MB · Android 8.0+)

**SHA-256:** `6faae47a2dd36c22dc7d61792fa5baebeaeaa3040621f8af12708160f237527a`

**Release page:** <https://github.com/kelechiomeje02-ai/CueFrame/releases/tag/v2.0.3>

---

## The cause

The old uploader script set the card to **1%**, then ran:

```js
document.querySelector('input[type=file]').click();
```

or clicked TikTok Studio’s **Select videos** button, which does the same thing. It waited for Android WebView to call `onShowFileChooser`, returned the app-private video to TikTok, and then watched TikTok’s upload status.

**Android WebView never calls `onShowFileChooser` for that scripted click.** Chromium requires a real user activation for a file picker. In a background service there is no user tap, so Chromium logs:

```text
File chooser dialog can only be shown with a user activation.
```

The callback never fires, the file input still has zero files, TikTok never starts uploading, and nothing changes on the page. CueFrame therefore stayed at **1%** for the full five-minute upload timeout and then reported:

```text
TikTok did not finish receiving the video in time. Try again.
```

This was not caused by removing Buffer in 2.0.1 or the Accessibility/app-control route in 2.0.2. The TikTok Studio WebView uploader had this problem all along; previous releases never completed a live upload, so it went unnoticed. Removing the app-control alternative made the Studio route the only Automatic path and exposed it.

### Reproduced on-device

A minimal debug WebView probe was built and run on the API 37 emulator with a hidden `<input type="file" accept="video/*">`:

| Test | Result |
|---|---|
| Script calls `input.click()` | Chromium warning **“File chooser dialog can only be shown with a user activation.”**; `onShowFileChooser` **not called**; `filesAfterClick = 0` |
| Real user tap on the page button → `input.click()` | `onShowFileChooser` **called** (`mode=0`, `accept=[video/*]`) |
| Script assigns a `File` through `DataTransfer`, then dispatches `input`/`change` | `filesAfterAssign = 1`; `changeCount = 1` |
| Script fetches a same-origin URL intercepted by the WebView host, then wraps the blob in a `File` | `status=200`, `blobSize=250000`, `fileSize=250000`, `fileName=injected.mp4`, `fileType=video/mp4`, `change` fired |

So the file-chooser click was the blocker, and in-page `File` injection is a workable replacement in Android WebView.

---

## The fix

### 1. Stream the saved video to TikTok Studio from the app

`TikTokAutoPoster` now intercepts one fixed same-origin path inside its own poster WebView:

```text
https://www.tiktok.com/__cueframe_video__
```

It returns the scheduled app-private video with its `Content-Length`, real `video/*` MIME type and `Cache-Control: no-store`. The response is only available in the poster WebView while that job is running; no other WebView intercepts it, and TikTok cannot request arbitrary app files. The file is streamed, not read into a Java byte array.

### 2. Give TikTok a `File` and fire the events a picker would

`tiktok_auto.js` now:

1. Fetches `/__cueframe_video__` into a `Blob`.
2. Creates `new File([blob], videoName, { type: mime, lastModified: now })` using the original filename and MIME type.
3. Adds it to a `DataTransfer`, assigns `fileInput.files = transfer.files`, and dispatches `input` and `change` events with `bubbles: true`.
4. **Never clicks the file input or “Select videos”.**

The page receives the same change notification a real file choice produces. The desktop CueFrame build uses Playwright’s direct file assignment for the same reason; this brings the Android build to an equivalent file hand-off.

### 3. Fail clearly instead of hanging at 1%

- The card now shows **“Preparing the video for TikTok…”** while the local video is fetched into the page, then **“Uploading the video to TikTok…”** once it is handed to TikTok.
- If TikTok does not react to the file within **20 seconds**, the card shows **“TikTok Studio didn't start the upload. Nothing was posted; try again.”** instead of waiting five minutes at 1%.
- Separate messages cover failing to load the saved video into the page and failing to hand it to the file input.
- Uploader diagnostics are logged under the `CueFrame` logcat tag, e.g. `CueFrame prepared video 1234567 bytes` and `CueFrame handed clip.mp4 (1234567 bytes) to TikTok Studio`.

### 4. Everything else is unchanged

- No new permissions; same ten permissions as 2.0.2.
- Still **no Accessibility service** and **no overlay permission**.
- `versionCode 15`, `versionName 2.0.3`; APK stays **1,101,505 bytes**.
- Same queue, posting plan, Automatic/Remind me, progress, preflight, retries, Phone setup checklist and AI Studio.

---

## Verification for this release

Verified on 27 December 2026:

- **Root cause reproduced:** the WebView probe above showed the scripted picker click does nothing, while a real tap calls `onShowFileChooser`; `DataTransfer` assignment and an intercepted media fetch both worked and produced the expected `File`/`change` event.
- **Uploader end-to-end mock:** headless Chromium ran the real `tiktok_auto.js` against a mock TikTok Studio page whose file input reacts only to `change`. The uploader fetched the intercepted video, injected the `File`, never clicked “Select videos” (`selectClicks = 0`), and completed upload status → caption → audience → Post → confirmation. The mock recorded `clip.mp4`, the full byte length, `video/mp4` and one Post click.
- **Automated tests — 42 pass** (`python -m unittest discover -s tests -v`):
  - 26 Windows desktop scheduler/UI tests.
  - 8 Android static release checks, including a new assertion that the file-picker click is gone, `/__cueframe_video__`/`DataTransfer` injection is wired and the native stream handler exists.
  - 8 headless Chromium UI tests, including the mock upload above and the remaining Phone setup, sign-in, plan and queue tests.
- **Build and signature:** clean `assembleRelease`; `zipalign`; `apksigner` **v2 true, v3 true** (v1 false, v3.1 false).
- **APK inspection:** `assets/www/tiktok_auto.js` contains `/__cueframe_video__`, `new DataTransfer()`, `fileInput.files = transfer.files` and **zero** occurrences of the old `Select videos` click. No debug probe Activity is present in the release DEX/assets. Manifest still declares only `AutoPostService`, and permissions are unchanged (no `SYSTEM_ALERT_WINDOW`, no `BIND_ACCESSIBILITY_SERVICE`).
- **Emulator:** release APK installed and launched on the API 37 emulator; package reports `versionCode 15`, `versionName 2.0.3`.

### Not live-tested in this build

A real upload into a signed-in TikTok account was **not** completed here — the build environment has no TikTok credentials, and TikTok Studio redirects signed-out sessions to its login page. The failure you reported is reproduced and fixed at the WebView/file-hand-off level, and the rest of the uploader passes against a mock Studio page, but **TikTok’s live uploader is the final test**.

If a real Automatic post still fails after installing 2.0.3, the new card message identifies the stage:

| Card message | Meaning |
|---|---|
| `Could not load the saved video into TikTok Studio. Nothing was posted; try again.` | The video fetch/interception inside the Studio page failed. |
| `Could not hand the video to TikTok Studio. Nothing was posted; try again.` | The page rejected the `File`/`DataTransfer` assignment. |
| `TikTok Studio didn't start the upload. Nothing was posted; try again.` | The file was injected, but TikTok’s page did not react within 20 seconds. |
| `TikTok did not finish receiving the video in time. Try again.` | The upload started but did not report completion within five minutes. |
| `Could not write the caption into TikTok…` / visibility / Post messages | The upload finished; a later Studio step failed. |

For a logcat trace on a connected phone:

```powershell
adb logcat -s CueFrame CueFrameLogin
```

Please send the exact card text (or screenshot) if it still fails; that will show which stage to target next. **Remind me** remains available as the manual fallback and does not depend on TikTok Studio upload automation.

---

## Install

1. Download `CueFrame-v2.0.3.apk` on Android 8.0+.
2. Optionally verify SHA-256: `6faae47a2dd36c22dc7d61792fa5baebeaeaa3040621f8af12708160f237527a`.
3. Install over 2.0.2 (same release key; `versionCode 15` > `14`). Queue, videos, posting plan and TikTok sign-in are preserved. No new permission is requested.
4. Open an existing failed Automatic post and tap **Retry now**, or schedule a new Automatic post. Watch for **Preparing the video for TikTok…** → **Uploading the video to TikTok…** → progress → **Posting to TikTok…**.

If you had an old failed post at 1%, retrying it after the update uses the fixed uploader.

## Files

| File | Notes |
|---|---|
| `CueFrame-v2.0.3.apk` | Signed release APK, 1,101,505 bytes, versionCode 15 / versionName 2.0.3 |
| `CueFrame-v2.0.3.apk.sha256` | SHA-256 checksum file for the APK |
| `CueFrame-v2.0.3-release-notes.md` | This document |

**Source:** <https://github.com/kelechiomeje02-ai/CueFrame>
**Website:** <https://kelechiomeje02-ai.github.io/CueFrame/>
**Previous release:** [CueFrame v2.0.2 release notes](CueFrame-v2.0.2-release-notes.md)

CueFrame is not affiliated with TikTok or Buffer. Android WebView's file-chooser activation rule is documented browser behaviour; CueFrame now avoids opening that chooser entirely for Automatic uploads.
