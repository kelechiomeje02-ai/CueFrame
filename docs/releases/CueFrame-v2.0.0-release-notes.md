# CueFrame v2.0.0 — upload-first scheduling, Buffer Cloud and a next-slot queue

CueFrame 2.0 turns the scheduler into a complete publishing pipeline. You can still post automatically from your phone, but you can now also choose **Remind me** to finish in TikTok, or connect optional **Buffer Cloud** to upload a video ahead of time and let Buffer publish to your linked TikTok channel at the due time — even if your phone is offline then.

**Download:** `CueFrame-v2.0.0.apk` (1,540,008 bytes · Android 8.0+)

**SHA-256:** `79274fbff7035820e56167a83c15aa4e561268c8798bc8acc3db65724162f42c`

## What's new in 2.0.0

### Optional Buffer Cloud fast lane

- **Connect your own Buffer account.** In Buffer, connect a TikTok channel, then create an API key with `account:read`, `posts:read`, `posts:write` and `assets:write`. Paste it into CueFrame's **Buffer Cloud** card. CueFrame lists your workspaces and TikTok channels; if there is one healthy channel it links automatically, otherwise you pick the channel. The key is stored only in CueFrame's private app storage and is never shown back to the UI, written to a post/log or exposed to the WebView.
- **Upload now, schedule after the file is safe.** Choosing Buffer Cloud saves the post as **Uploading to Buffer** and uploads immediately in a foreground service. Videos up to 48 MB go in one tus POST; larger files go in resumable 48 MB PATCH parts. A dropped connection queries Buffer's `HEAD Upload-Offset` and continues from there. Only after Buffer returns a ready video asset does CueFrame call `createPost` with that asset ID, the caption, exact UTC due time, and TikTok disclosure metadata. If a slow upload finishes less than two minutes before the chosen time, CueFrame stops before `createPost` and asks you to edit the post and pick a new time — it never sends an expired schedule.
- **Remote publishing and status.** Once Buffer confirms the remote schedule, the local card becomes **Scheduled via Buffer Cloud**. Buffer's servers handle the due time, so the phone can be offline. CueFrame schedules a local status check and polls Buffer's post status; Buffer `sent` becomes **Posted to TikTok** (with wording that TikTok may still be processing visibility), Buffer `error` becomes **Couldn't post** with its reason, and a network failure during a status check leaves the post scheduled and rechecks later. Every successful pre-due status sync re-arms the real due-time check, so a manual check, cancel retry or Needs review resolution cannot consume the only future check. If Buffer says the post no longer exists (`NOT_FOUND`), the local entry becomes **Needs review** and can be safely deleted rather than getting stuck.
- **Safe cancellation, edits and write retries.** Every Buffer Cloud post remembers the Buffer workspace and TikTok channel it was scheduled under. Reconnecting a different Buffer account cannot turn its `NOT_FOUND` into a false cancellation or status change; CueFrame tells you to reconnect the original link. Cancel on a scheduled Buffer Cloud card deletes the remote Buffer post first. If the same remote post is already gone, cancellation completes locally. Editing a live Buffer schedule requires cancelling it first; deleting a scheduled remote post without cancellation is refused. Buffer's `createPost` and `deletePost` have no idempotency key, so CueFrame sends each mutation once and never retries it after an ambiguous network/5xx outcome, including disabling OkHttp's transparent connection retry for mutations: an unknown create becomes **Needs review**, and an unknown cancel asks you to **Sync result** and check Buffer. Buffer's `UNEXPECTED` server error code is classified as uncertain too. A Buffer **Check Buffer** action on a Needs review Cloud entry now performs a real status sync and can resolve it back to Scheduled, Posted or a deletable review state.

### Buffer-style posting plan and Next slot

- **Weekly recurring slots.** Add Every day, Weekdays, Weekends or a specific weekday at a local time. Slots repeat every week and respect local DST.
- **Next slot fills the earliest open time.** Each slot holds one post. Occupied slots are skipped; if a slot passed or is filled, the post moves to the next open time. The composer shows the next open time before you schedule.
- **Custom dates stay pinned.** Pick time keeps a fixed date/time. Changing the plan repacks only queued local posts into the new open slots. Removing every slot leaves existing scheduled times untouched.
- **Queue advance in action.** Scheduling one post fills its slot and the next-slot hint advances to the next open time automatically.
- **Race-safe reflow and claiming.** Moving queued posts uses a compare-and-set in local storage, and the service claims a due post as **Posting to TikTok** atomically under the same lock while checking its due time. A plan edit and the service cannot overwrite each other, a plan edit cannot hijack a post that just became Posting, and a stale alarm for a post moved into the future is ignored.

### Publish routes in the composer

- **Automatic — post from this phone.** Existing exact-alarm/foreground-service route through the installed TikTok app (when TikTok app control is ON) or TikTok Studio's upload page with your CueFrame TikTok sign-in. A failure before Post is now retried automatically with backoff: first wait 45 seconds, second wait 180 seconds, maximum three attempts total. Sign-in/account failures do not auto-retry.
- **Remind me — finish in TikTok.** No TikTok web sign-in inside CueFrame is needed. At the due time CueFrame raises a high-priority notification and opens TikTok's share editor with the video and caption. Use trending audio, polls or other native TikTok options, then tap Post yourself. The queue records **Opened in TikTok**, not Posted.
- **Buffer Cloud — upload now, publish for me.** The optional route described above.

### Faster, safer local upload experience

- **Live upload progress.** TikTok Studio upload progress is read from the page and shown as a percentage on the card and in the ongoing notification. Buffer Cloud shows real upload progress from the tus transfer.
- **Upload time.** Cards show how long the upload took, e.g. `upload 4.3s`.
- **Buffer-grade preflight at import.** CueFrame now reads duration, display dimensions, video/audio codec, frame rate, bitrate and SHA-256 locally. The composer shows H.264 readiness or warnings for H.265/HEVC, AV1 and other issues.
- **Buffer's TikTok rules checked before upload.** For Buffer Cloud: up to 1 GB, 3 seconds–10 minutes, at least 360 × 360 px, accepted video file types, 2,200 caption characters and five hashtags. The counter and helper text switch to the Buffer limits when that route is selected. H.265/AV1, above 15 Mbps, above 1080p and above 60 fps show advisory warnings.
- **Interruption-safe states.** A new Buffer staging entry with no asset ID becomes **Couldn't post** (“nothing was queued in Buffer; tap Retry now”) if the process dies. Once an asset ID is saved — the point at which Buffer may have created the remote post — recovery becomes **Needs review**. Local posting interrupted after Post was clicked remains **Needs review**.
- **Honest retries.** Only failures before the irreversible Post click are retried automatically. Once Post is clicked (or Buffer's create request is uncertain), CueFrame never retries automatically. Manual “Try again” on a Needs review Automatic entry still asks for duplicate confirmation.
- **In-flight work stays in flight.** Reconciling the queue or saving other entries never stops a local foreground service while a post is actively Posting or a Buffer upload is Staging. The service destroys nothing until that job finishes.

### Retained from 1.5.0

- Exact alarms (`setAlarmClock` + 30-second watchdog), overdue recovery and boot/update re-arming.
- TikTok app control via a TikTok-only Accessibility service + Display over other apps, with fallback to TikTok Studio.
- In-app TikTok sign-in, account card, optional TikTok app route, refresh, AI Captioner, AI Tag (10 random saved mutual friends), audience selector, drafts, stats and notifications.
- On-device queue, posting plan, videos and tag list stay local. No CueFrame server.

## Why these changes — Buffer study

We studied Buffer's public help centre, API guides and engineering notes. The key findings applied here:

1. **Store media before the post is due.** Buffer's API now uploads files to a tus service first, returns an asset ID, and attaches that ID to a post. CueFrame's Buffer Cloud route does the same.
2. **Validate against the network at upload time.** Buffer checks format/duration/resolution/caption rules early and recommends H.264/AAC MP4, 720p–1080p and under 15 Mbps for reliability. CueFrame adds metadata preflight and Buffer-rule checks before bytes move.
3. **Use a recurring weekly slot queue.** Buffer fills the earliest open slot, one post per slot, and moves queued posts when the schedule changes while custom-dated posts stay fixed. CueFrame's posting plan and Next slot replicate that local scheduling model.
4. **Separate automatic and notification publishing.** Buffer offers Notify Me for native-only options such as TikTok audio. CueFrame exposes Automatic and Remind me as first-class routes.
5. **Make state transitions explicit and avoid duplicate posting.** Buffer's engineering history describes atomic worker claims and delayed dispatch to handle spikes; its modern statuses are explicit. CueFrame keeps a single foreground worker, persists states before network actions, retries only safe pre-Post failures, and uses **Needs review** for unknown outcomes.
6. **Treat non-idempotent writes as non-retryable.** Buffer's efficient-API guide says `create_post` has no idempotency key: after an ambiguous timeout the right recovery is to check whether it landed, not to resend. CueFrame follows that for create/cancel and records a reviewable state instead of risking duplicate remote posts.

The full notes, source links and mapping are in [docs/BUFFER_STUDY.md](https://github.com/kelechiomeje02-ai/CueFrame/blob/main/docs/BUFFER_STUDY.md) in the source repository.

We also ran **REA 6.10.1** (`rea analyze-web-bundle`) against Buffer's public homepage and its redirected auth login client. REA statically parsed 21 scripts on the marketing homepage and 49 scripts on the auth client (the auth client was partial because one large script hit the 30-second per-script deadline); the inspected endpoint views were empty. Those no-login front ends do not expose Buffer's server-side scheduler, authenticated Publish SPA or TikTok worker, so REA is recorded as a bounded negative/partial inspection alongside the retained Evidence JSON in `docs/rea/`. We did not bypass authentication. Buffer's public docs and API schema remain the authority for the scheduling/upload design.

## Install

1. Install `CueFrame-v2.0.0.apk` on Android 8.0+ (API 26+).
2. Open CueFrame and approve notifications, **Alarms & reminders**, and battery-optimisation exemption. Exact alarms/foreground service power **Automatic**; Remind me needs notifications; Buffer Cloud publishes remotely after its upload is confirmed.
3. **Automatic only:** tap **Sign in to TikTok** and sign in inside CueFrame's TikTok login WebView. The saved session is used by TikTok Studio. Optionally enable **TikTok app control** (TikTok-only Accessibility + Display over other apps) for the installed-app route. Posts on that route use the TikTok app's signed-in account.
4. **Remind me:** no CueFrame TikTok sign-in is required. Pick a video, choose Remind me, and schedule.
5. **Buffer Cloud (optional):** in Buffer, connect your TikTok channel. Create a Buffer API key with `account:read`, `posts:read`, `posts:write` and `assets:write`. In CueFrame, open the **Buffer Cloud** card, paste the key and tap **Connect Buffer**. If Buffer returns multiple TikTok channels, choose one and tap **Link selected TikTok channel**.
6. Optional: open **Posting plan**, add weekly times (e.g. Weekdays at 09:00), and use **Next slot** when composing. Or choose **Pick time** for a fixed custom schedule.
7. Choose a video, caption/audience, route and timing. Tap **Schedule** (or **Upload & schedule** for Buffer Cloud). Watch the queue card for progress and result.

Existing v1.5.0 installs can update in place because the APK is signed with the same release key. Version metadata: `versionName 2.0.0`, `versionCode 12`.

## Important limits

- **Automatic and Remind me are not a TikTok API.** Automatic remains UI automation of TikTok Studio or the installed TikTok app (optional Accessibility route). TikTok can change those screens, require verification or limit uploads at any time. Remind me is a reminder plus share hand-off; it cannot confirm you tapped Post.
- **Buffer Cloud needs your own Buffer account, API key and a TikTok channel connected inside Buffer.** CueFrame does not provide a Buffer account or API key. It does not connect your TikTok to Buffer. Buffer Cloud only sends the caption, video, due time and TikTok disclosure defaults; it does not set CueFrame's Everyone/Friends/Only you audience. Buffer's TikTok route caps captions at 2,200 characters and 5 hashtags.
- **Buffer Cloud reports what Buffer reports.** Buffer's `sent` status means handed to TikTok, not that the video is already public. Check your TikTok profile if Buffer says Posted and you don't see it yet.
- **No transcoding.** CueFrame does not convert H.265/AV1, resize, crop or transcode videos. Fix files in an editor if Buffer/TikTok rejects them.
- **No view or reach guarantee.** CueFrame collects no analytics and promises no more views. Buffer's own guidance notes that automated posting doesn't itself lower reach, but very frequent or repetitive posts can correlate with low-view posts.
- **Network and battery still matter for local routes.** Keep CueFrame running and the phone online around an Automatic due time. Once Buffer confirms a Cloud schedule, Buffer's servers publish without the phone.
- **No CueFrame backend.** The optional Buffer key stays in app-private storage. Disconnecting clears the local key; already-scheduled Buffer posts keep publishing remotely.

## What was tested

### Automated suite

- **Full test run:** 40 tests discovered, **39 pass, 1 skipped** (`test_buffer_contract` is an optional read-only live Buffer token check, skipped because no token was set).
  - Windows desktop scheduler/UI suite: 26 pass.
  - Android static release-safety checks: 9 pass (`tests/test_mobile_release.py`), including regression checks for non-idempotent mutations, active-POSTING reconciliation, Buffer account binding, atomic due-time claims and re-arming future status checks.
  - Headless Chromium interaction tests against the Android HTML + native bridge stub: 4 pass (`tests/test_mobile_ui.py`).
- **JVM posting-plan smoke checks:** next slot, occupied-slot skip, excluded-post reuse, weekly rollover, empty plan, passed-slot rollover and a US DST transition pass.
- **Release build:** Gradle `assembleRelease` succeeds offline; zipaligned and signed with the release key; `apksigner verify` reports **v2 true, v3 true**; APK is 1,540,008 bytes and SHA-256 matches the value above.

### Signed APK on API 37 emulator

With the final build (`versionName 2.0.0`, `versionCode 12`):

- Installed over the previous signed build and launched. The real WebView showed version 2.0.0, new hero copy, the Buffer Cloud card, weekly posting plan, publish route selector and route-specific hints/footnotes.
- The time field in the posting plan rendered fully after a CSS width adjustment (`09:00 AM` not clipped).
- **Video import:** picked `tests/fixtures/sample.mp4` through Android DocumentsUI. CueFrame displayed `0:02 · 50 KB · 320×240 · H.264` and the H.264 preflight message. (320 px width is intentionally below Buffer Cloud's 360 px minimum, so this file would be rejected for Cloud by design; it works for on-device routes.)
- **Posting plan:** added Every day 09:00 from the real WebView. CueFrame persisted 7 slots, displayed them as chips, showed the next open time, and advanced the next-slot preview to the following day after a reminder took today's slot.
- **Remind me schedule:** imported video + caption + Remind me scheduled without TikTok sign-in. The card showed **Scheduled**, **Remind me**, Edit / Open TikTok / Cancel. `dumpsys alarm` showed the exact due alarm and its 30-second watchdog.
- **Live Buffer API error path:** entered a deliberately invalid key in the final OkHttp build. CueFrame reached the real `api.buffer.com` GraphQL endpoint and showed Buffer's **“Access token is not valid”** message in the card, with no crash and no key logged/reflected. This verifies network/TLS, key use in the Authorization header, discovery error handling and error redaction.
- **Emulator limitation:** the emulator has a stub TikTok package, not the real app, and no live TikTok or Buffer credentials.

### Not live-tested in this pass (do not infer these from the checks above)

- A valid Buffer account connecting real workspaces/TikTok channels, an authenticated tus single or multi-part upload, `createPost`, Buffer status polling, cancellation, or a Buffer-published TikTok post. Those code paths are implemented against Buffer's documented public contracts and compiled in the release, but no valid Buffer key was available for this test pass.
- A new end-to-end **Automatic** post from a valid TikTok session after the 2.0 service/retry refactor. The test account's web session was expired. The earlier v1.5.0 development notes describe a live TikTok Studio upload/Post through the same DOM steps and an expired-session service test; they are not a fresh v2.0 live-post result.
- A live native TikTok-app post. The emulator has only the stub package used for permission/smoke checks.
- Actual view counts, visibility latency or reach on TikTok.

Before relying on Buffer Cloud for an important post, run a short test scheduled a few minutes ahead with your own Buffer account and verify both Buffer's queue and the TikTok profile. For Automatic, do one supervised test post with your own signed-in account. Keep a margin before a time-sensitive post and check the queue card's state rather than assuming every route is confirmed the same way.

## Files and links

- Source, README, Buffer study: https://github.com/kelechiomeje02-ai/CueFrame
- Release: https://github.com/kelechiomeje02-ai/CueFrame/releases/tag/v2.0.0
- Buffer study: https://github.com/kelechiomeje02-ai/CueFrame/blob/main/docs/BUFFER_STUDY.md
- Buffer API docs: https://developers.buffer.com/
- Buffer TikTok help: https://support.buffer.com/articles/using-tiktok-with-buffer-oGEroY9Of2.md
- Buffer uploads help: https://developers.buffer.com/guides/hosting-media.md
- Buffer scheduling help: https://support.buffer.com/articles/setting-up-your-timezones-and-posting-schedules-P4iSag90Fl.md
- Buffer engineering note: https://buffer.com/resources/cronjob-generates-4-million-year/
