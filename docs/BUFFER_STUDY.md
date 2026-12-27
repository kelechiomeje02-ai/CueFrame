# Buffer study → CueFrame 2.0

> **Historical research only — Buffer Cloud is no longer part of CueFrame.** CueFrame **2.0.1** removed the Buffer Cloud publishing route, API-key card, Buffer client and all runtime Buffer dependencies. The app needs no Buffer account or API key; it posts through TikTok's own surfaces (Automatic) or reminds you to finish in TikTok (Remind me). This study is kept as design history and evidence for the mechanics CueFrame adopted on-device — the next-slot posting plan, media preflight, upload progress and safe retries. Nothing below describes a current runtime integration.

Research date: **27 December 2026**. This note records what Buffer publicly documents about scheduling and publishing video, then maps each useful mechanic to CueFrame 2.0. It is a product and architecture study, not a claim that CueFrame is affiliated with or endorsed by Buffer.

## 1. How Buffer’s publishing model works

### Accounts, channels and posts

Buffer organises content as **account → organisation/workspace → channel → post**. A channel is a connected social profile, such as the TikTok account in a workspace. A post always belongs to one channel and carries its own text, assets and `dueAt` time. A “content item” can group per-channel posts, but each channel still has an independent post and schedule. ([Data model](https://developers.buffer.com/guides/data-model.md), [posts and scheduling](https://developers.buffer.com/guides/posts-and-scheduling.md))

For a TikTok-only app this simplifies to: one connected channel at a time, with each local post remembering its account/mode and every Buffer Cloud post carrying Buffer’s channel/account label plus its remote post ID.

### Upload the media first

Buffer’s December 2026 API update moved from temporary media URLs to a real upload service. The workflow is:

1. Upload a file to `https://uploads.buffer.com/uploads` using **tus** (open resumable upload protocol).
2. Get an asset `id` with `status: ready`.
3. Attach that asset ID to `createPost`.

The docs say files up to **100 MB** can go in a single request, while larger files are sent in parts and resume after a dropped connection. Buffer validates the file at upload time and reports a damaged or unsupported file immediately, rather than days later when the post is due. An upload that is not attached to a post, draft or idea expires after seven days. ([API media uploads](https://buffer.com/resources/api-media-uploads/), [hosting media guide](https://developers.buffer.com/guides/hosting-media.md))

Upload limits are separate from GraphQL limits: 30 upload starts per minute, 300 per hour, with `429` + `Retry-After` handling. ([API limits](https://developers.buffer.com/guides/api-limits.md))

### Validate against the network before scheduling

Buffer’s TikTok help page lists:

- one video per post, **3 seconds–10 minutes**
- **1 GB maximum**
- at least **360 × 360 px**
- MOV, MP4 or WebM
- up to **60 FPS**; higher frame rates are converted to 60
- **2,200 characters** and **5 hashtags** per TikTok post in Buffer
- **15 TikTok posts per 24 hours**
- automatic publishing or **Notify Me** for notification publishing

The video troubleshooting guide recommends **H.264 + AAC in an MP4**, 720p for the fastest reliable upload, no more than 1080p, and ideally under 15 Mbps. It warns that HEVC/H.265, AV1 and high-bitrate camera files often stall or fail during upload. ([Using TikTok with Buffer](https://support.buffer.com/articles/using-tiktok-with-buffer-oGEroY9Of2.md), [troubleshooting video uploads](https://support.buffer.com/articles/troubleshooting-video-uploads-in-buffer-LK0CldlFNB.md))

### Weekly slots and the next available time

Buffer calls its queue a **posting schedule**: recurring weekly time slots, one post per slot. “Next Available” fills the earliest upcoming open slot in chronological order. If today’s slots have passed or are filled, it moves to the next open slot. Two ways to schedule coexist:

- **Next Available / Add to Queue** → CueFrame-style queue-managed posts; these occupy slots and can move when the plan changes.
- **Set Date and Time** → a fixed `customScheduled` post; it does not follow the posting schedule.

The docs also say that changing the schedule moves **queued** posts into the new slots while posts scheduled for a specific date and time are unaffected. Removing all times does not change existing scheduled times; removing some repacks queued posts into the remaining slots. ([Setting up posting schedules](https://support.buffer.com/articles/setting-up-your-timezones-and-posting-schedules-P4iSag90Fl.md), [Scheduling posts](https://support.buffer.com/articles/scheduling-posts-4Qdld7giAZ.md))

### Automatic publishing vs notification publishing

Buffer deliberately separates two publishing modes:

- **Automatic** — Buffer publishes at the scheduled time.
- **Notify Me / Notification** — Buffer sends a mobile notification at the scheduled time; a person opens the social app and finishes the post.

Notification publishing is the answer for features the API cannot control, such as TikTok music/trending audio or polls, and for videos over a network’s automatic-publish limits. Buffer’s docs remind users that a notification post marked *Sent* is **not necessarily live**: it becomes live only after someone finishes it in the network’s app. ([Using TikTok with Buffer](https://support.buffer.com/articles/using-tiktok-with-buffer-oGEroY9Of2.md), [Using notification publishing](https://support.buffer.com/articles/using-notification-publishing-gvZQiMxVa2.md))

### Queue workers, delayed work and duplicate protection

Buffer’s 2014 engineering note describes the original scheduling path and why it evolved:

1. A minute-by-minute cron found due posts and posted them inline.
2. It later wrote due posts to a worker queue (SQS), with workers doing the network call and changing the post state.
3. The cron then began enqueueing posts up to 15 minutes **before** they were due, using delayed messages, so spikes on the hour did not create a slow cron bottleneck.
4. Duplicate posts appeared when two workers touched the same post. Buffer solved this by moving posts through explicit states — **buffer → pending → processing → analytics/sent** — and atomically claiming a post before processing it.

Source: [Meet the single line of code that generates nearly $4 million a year](https://buffer.com/resources/cronjob-generates-4-million-year/). The modern API exposes the simpler post lifecycle `scheduled → sending → sent`, plus `draft`, `needs_approval` and `error`. ([PostStatus](https://developers.buffer.com/types/PostStatus.md))

### Failure handling

Buffer’s current public surface favours explicit errors and human retry over blind infinite retries:

- Post status becomes `error`; a removed/disconnected channel stops scheduled posts until reconnected.
- After refreshing a channel, failed posts can be retried with **Retry Now** or re-added to the next queue slot.
- API requests handle `429` with `Retry-After`, bounded attempts and jitter.
- Uploads use tus resume and a capped retry/backoff.

Sources: [Refreshing a channel](https://support.buffer.com/article/573-refreshing-a-channel-in-buffer), [API rate-limit handling](https://developers.buffer.com/guides/api-limits.md).

Buffer’s efficient-API guide makes the write-safety rule explicit: reads are safe to repeat, but `create_post` has **no idempotency key**, so if a create succeeded and its response was lost, retrying it can publish a second post. Its recommended recovery is to look for the post (filtered by channel and a narrow creation-time window) before retrying. CueFrame applies the conservative version of that advice: read queries and upload transfers retry with backoff, while non-idempotent `createPost`/`deletePost` mutations are sent once; an ambiguous outcome becomes an explicit review state instead of an automatic retry. ([Efficient API usage](https://developers.buffer.com/guides/efficient-api-usage.md))

### Buffer’s limits on “fast views”

Buffer is a publishing tool, not a view guarantee. Its TikTok FAQ says posts sent through Buffer get similar views to native posts and that posting automation does not itself reduce reach. It also warns that high-volume/automated posting (more than a few posts a day, repetitive content) can correlate with zero-view posts, and recommends 1–3 original posts a day, a public completed profile and varied content. ([Using TikTok with Buffer FAQ](https://support.buffer.com/articles/using-tiktok-with-buffer-oGEroY9Of2.md))

CueFrame does **not** promise more views. Its faster path is about getting a verified, ready file and a valid schedule to the platform with less waiting and fewer avoidable failures.

### REA inspection of Buffer’s public web client

We also ran the **REA 6.10.1** CLI (`rea analyze-web-bundle`, the installed REA provider) against Buffer’s public pages in a disposable headless Chromium profile, to see whether shipped client code revealed more than the public docs:

- `https://buffer.com/` — REA Evidence view `ev_8cceaee6e765c5ff51b339aa6a906d603855b8ef222e15751234f6411c79418e` (parent `ev_05a866f36bf87bc65f5195ae4e18589fbf3899b29137ecb2735588c2b8148441`): **21 scripts parsed, 0 parse failures, 298 AST nodes visited**; the inspected 25-row endpoint view was empty and completeness for captured scripts was complete. This is a marketing page, so it does not contain the publish queue client.
- `https://publish.buffer.com/login` → `https://auth.buffer.com/login/...` — REA Evidence view `ev_b9f846ba98feca11b2b4a02228e842ffd594f4dee914ce3b335e7f0eab0be0d8` (parent `ev_f9a0e266831b7b7dc8fb6cc78d66663f199a925033788e372a8b9efae14ec2c5`): **49 scripts parsed, 0 parse failures, 145,038 AST nodes visited**, but completeness was **partial** because one large script exceeded the 30-second per-script analysis deadline. The inspected endpoint rows were empty; six unresolved `fetch` call sites remained in the unknowns.

That run confirms two boundaries rather than exposing internals: (1) the no-login pages are marketing/auth front ends, and (2) even static analysis of the login bundle cannot reveal Buffer’s server-side scheduler, authenticated Publish SPA state or TikTok delivery worker. We did not bypass authentication, extract secrets, or inspect other users’ data. Buffer’s **public documentation and API schema** (the sources below) remain the authoritative evidence for scheduling/upload behavior; REA is recorded here as a bounded negative/partial result, not overclaimed as a backend decompilation. The disposable browser target was closed after the two captures. The two REA Evidence JSON bundles are retained in [`docs/rea/`](rea/) for inspection.

## 2. What CueFrame 2.0 adopts

| Buffer finding | CueFrame 2.0 implementation | Where |
|---|---|---|
| Store media before the post is due | **Buffer Cloud** uploads to Buffer immediately in a foreground worker. The post is `staging` until the upload returns a ready asset and the remote schedule is confirmed. | `BufferClient.java`, `AutoPostService.java`, `Post.java` |
| Upload large videos reliably | Files ≤48 MB use one tus POST; larger files use 48 MB PATCH parts. Dropped parts query `HEAD Upload-Offset` and resume. Uploads/API calls retry `429`/5xx with bounded backoff. | `BufferClient.uploadVideo`, `sendWithRetry` |
| Attach by asset ID, not a dangling URL | CueFrame calls Buffer GraphQL `createPost` with `assets: [{ video: { id } }]`, `customScheduled`, UTC `dueAt` and `metadata.tiktok`. | `BufferClient.createPost` |
| Weekly slots and “Next Available” | Posting-plan card stores recurring day + local minute slots. `PostingPlan.nextAvailable` finds the first free slot, respects lead time and local DST. Changing the plan reflows queue-managed local posts; custom posts stay fixed. | `PostingPlan.java`, `MainActivity.reflowPostingPlan` |
| One post per slot | Occupied minute slots of active posts are excluded. Adding a post advances the preview to the next open slot. | `PostingPlan.nextAvailable`, UI `nextSlotAt` |
| Automatic vs Notify Me | Publish route selector: **Automatic**, **Remind me**, **Buffer Cloud**. Remind me sends a high-priority cue at due time and opens TikTok’s share editor; it marks the entry `Opened in TikTok`, not posted. | `index.html`, `ReminderReceiver.java`, `PostActivity.java` |
| Validate media at upload time | Video import reads duration, dimensions, rotation, video/audio MIME, frame rate, bitrate and SHA-256. Buffer Cloud enforces 1 GB, 3 s–10 min, 360 px minimum, 2,200 characters and 5 hashtags; it warns about H.265/AV1, >15 Mbps, >1080p and >60 fps. | `MainActivity.importVideo`, `bufferEligibilityProblem`, UI `videoQuality` |
| Atomic state progression / no duplicate posts | A single foreground worker owns each in-flight job. A failure **before** the on-device Post click is retried with 45 s then 180 s delays (3 attempts total). Once Post is clicked, or a Buffer create/cancel mutation is unconfirmed, the entry is never auto-retried. `createPost`/`deletePost` are sent once and ambiguous outcomes become **Needs review** (or a cancel that asks you to Sync result); Buffer `NOT_FOUND` resolves to a deletable review state. A slow upload that would leave less than two minutes before `dueAt` stops before `createPost` so it never sends an expired schedule. Plan reflow uses an atomic compare-and-set so it cannot overwrite an in-flight service claim. | `AutoPostService.handleFinished`, `failBufferStage`, `sendWithRetry`, `PostStore.rescheduleQueued` |
| Honest result states | On-device `Posted` = TikTok Studio confirmation. Cloud `Posted` = Buffer reports `sent`; the UI wording says TikTok may still be processing. Crashes during an upload become `Couldn't post` (safe) or `Needs review` (unknown). | `PostStore.recoverInterrupted`, queue card copy |
| Don’t depend on the device at publish time | Once Buffer Cloud confirms the remote schedule, Buffer’s servers publish. No local alarm is needed for the publish itself; a local status check only refreshes the card. | `AlarmScheduler.scheduleBufferCheck`, `ReminderReceiver` |
| Keep scheduled content editable and locally owned | Drafts, posting plan, videos and Remind me/Automatic queue remain on-device and editable. Buffer posts stay editable locally until cancellation, but CueFrame requires canceling the remote schedule before editing/retrying a remote Buffer post. | UI actions, `MainActivity.upsert` |

## 3. What CueFrame deliberately does not copy

- **Multi-network publishing, Ideas, Insights, Community inbox, teams and approvals.** CueFrame is TikTok-only. The Buffer API account model is larger than this app needs.
- **A CueFrame-hosted backend or queue.** There is no CueFrame server. Buffer Cloud talks directly from the phone to Buffer’s public API using a key the user chooses to save; the on-device routes remain fully local.
- **Native TikTok API integration.** Buffer has its own approved TikTok integration. CueFrame does not have TikTok developer credentials and does not claim to be a TikTok API client. Automatic and Remind me still automate TikTok’s own surfaces and remain subject to page/app changes.
- **Audience control on Buffer Cloud.** Buffer’s TikTok metadata supports disclosure fields and captions, but CueFrame does not pass a custom audience for Cloud posts; the on-device route keeps the Everyone/Friends/Only you selector. For Cloud posts CueFrame sends caption, video, due date and disclosure defaults only.
- **Smart best-time recommendations.** Buffer can recommend posting times from broad engagement data or a channel’s own analytics. CueFrame starts with user-chosen slots and shows the next open one; no follower analytics are collected.
- **Any promise of reach or view boosts.** See Buffer’s own FAQ above.

The Buffer personal API key CueFrame asks for needs four scopes: **`account:read`** (list workspaces and channels), **`posts:read`** (read a post’s status), **`posts:write`** (create/cancel a scheduled post) and **`assets:write`** (upload video). CueFrame does not request or use engagement, notes, ideas, tags or team scopes.

## 4. What was verified on this build

Verified locally on 27 December 2026:

- The UI and bridge flow were exercised in headless Chromium with a stubbed native bridge: plan add, Next-slot payload, Buffer route validation, channel-choice flow, queue progress and route actions.
- `PostingPlan.nextAvailable` was exercised on the JVM for next slot, occupied-slot skipping, excluded-edit slot reuse, weekly rollover, empty plan and a US daylight-saving transition.
- The signed 2.0.0 APK (`versionCode 12`) was installed on the API 37 emulator. It launched with all new cards, imported `tests/fixtures/sample.mp4` and showed `0:02 · 50 KB · 320×240 · H.264`.
- A weekly posting plan was added through the real WebView; the APK persisted seven slots and showed the next open time.
- A Remind me post was scheduled through the real bridge; the card showed **Remind me**, **Edit / Open TikTok / Cancel**, and Android held the due alarm and 30-second watchdog.
- Entering a deliberately invalid Buffer key on the emulator reached the real `api.buffer.com` GraphQL endpoint and showed Buffer’s response **“Access token is not valid”** without crashing or exposing the key. This verifies TLS/HTTP, discovery and error handling only.

Not verified in this pass, and therefore not claimed:

- A real Buffer account with a valid key, TikTok channel discovery, an authenticated tus upload or a live Buffer-published TikTok post.
- A new end-to-end automatic TikTok post from a valid session. The test account’s web session was expired; the v1.5.0 notes documented the earlier live Studio prototype and expired-session service test.
- A live post through the installed TikTok app after the new queue/service changes.
- Actual view counts, delivery timing or reach. Those depend on TikTok, network, account standing and content.

To exercise Buffer Cloud end to end, connect a TikTok channel in Buffer, create an API key with `account:read`, `posts:read`, `posts:write` and `assets:write`, connect Buffer in CueFrame, and schedule a short H.264 MP4 at least two minutes ahead. Check both CueFrame’s card and Buffer’s queue/status. Until then, treat Buffer Cloud as implemented against the documented API contract and tested up to authentication/error handling, not as live-published.

## 5. Sources

- [Buffer API — Posts & Scheduling](https://developers.buffer.com/guides/posts-and-scheduling.md)
- [Buffer API — Hosting Media (tus uploads)](https://developers.buffer.com/guides/hosting-media.md)
- [Buffer API — Media uploads announcement, 15 Dec 2026](https://buffer.com/resources/api-media-uploads/)
- [Buffer API — Limits and Retry-After handling](https://developers.buffer.com/guides/api-limits.md)
- [Buffer API — PostStatus](https://developers.buffer.com/types/PostStatus.md)
- [Buffer API — CreatePostInput](https://developers.buffer.com/types/CreatePostInput.md)
- [Buffer Help — Using TikTok with Buffer](https://support.buffer.com/articles/using-tiktok-with-buffer-oGEroY9Of2.md)
- [Buffer Help — Scheduling posts](https://support.buffer.com/articles/scheduling-posts-4Qdld7giAZ.md)
- [Buffer Help — Setting up timezones and posting schedules](https://support.buffer.com/articles/setting-up-your-timezones-and-posting-schedules-P4iSag90Fl.md)
- [Buffer Help — Using notification publishing](https://support.buffer.com/articles/using-notification-publishing-gvZQiMxVa2.md)
- [Buffer Help — Troubleshooting video uploads](https://support.buffer.com/articles/troubleshooting-video-uploads-in-buffer-LK0CldlFNB.md)
- [Buffer Help — Refreshing a channel](https://support.buffer.com/article/573-refreshing-a-channel-in-buffer)
- [Buffer engineering — The One Line of Code That Generates Nearly $4 Million a Year](https://buffer.com/resources/cronjob-generates-4-million-year/)
- [Buffer API — Best Practices for Using the API Efficiently (write retries / no idempotency key)](https://developers.buffer.com/guides/efficient-api-usage.md)
