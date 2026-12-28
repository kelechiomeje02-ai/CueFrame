# CueFrame Cloud

CueFrame Cloud is the hosted, Buffer-backed web app for CueFrame:

**<https://cueframe-cloud.fly.dev>**

It is a public multi-user companion to the Android app. Users create a CueFrame Cloud account, connect their own Buffer personal API key, choose a TikTok channel that is connected in Buffer, then upload a video and a publish time. CueFrame Cloud uploads the video to Buffer, creates a custom-scheduled Buffer post, and stores only account and post metadata. **The temporary video upload is deleted as soon as Buffer accepts it; CueFrame Cloud does not store videos.**

## Why Buffer?

Buffer already has an approved TikTok integration and performs the publishing/retries itself. This avoids storing TikTok passwords or web sessions on a server and avoids needing a TikTok developer-app audit for this MVP. The tradeoff is that every web user must have a Buffer account, a TikTok channel connected in Buffer and a Buffer API key. The Android app can remain key-free and post locally without Buffer.

## Features (MVP)

- Email + password accounts, server-side sessions, CSRF protection, password changes. No email verification or password reset flow yet.
- Per-user Buffer API key encrypted at rest with `cryptography.Fernet`; the key is never returned to the browser or written to logs.
- Buffer workspace/TikTok channel discovery and connection.
- Composer: video file, caption (2,200 chars, max 5 hashtags), local date/time, upload progress.
- Buffer tus upload (single request up to 48 MB; resumable 48 MB parts above that) and GraphQL `createPost` with `mode: customScheduled`, `schedulingType: automatic` and UTC `dueAt`.
- Queue with Buffer statuses: `scheduled`, `posted` (Buffer `sent`), `failed` (Buffer `error`), `needs review` (uncertain create or Buffer `NOT_FOUND`). Cancel calls Buffer `deletePost`; local delete never changes Buffer/TikTok.
- No CueFrame worker and no server-side TikTok browser automation. Buffer publishes and retries on its own schedule.
- No long-term video storage and no object storage bucket. Only SQLite metadata lives on the Fly volume.
- Video relay limit: **300 MB** by default (`CUEFRAME_MAX_VIDEO_MB`). Buffer's own TikTok limit is up to 1 GB.

## Not done yet

- **Android cloud sync.** The hosted web app is live; the Android app still uses its own local queue and local posting. Phase 2 is linking the Android app to CueFrame Cloud accounts and syncing queue/status with this backend. The Buffer key stays server-side so phone users would not need a Buffer key to use cloud posting.
- Email verification and password reset (needs an email provider).
- Multi-factor auth, team accounts, audit logs, and billing.
- A live Buffer key/channel was not available during this build, so real upload/publish could not be end-to-end tested. The upload/schedule/status/cancel paths are covered by mocked Buffer tests plus the Buffer API schema used in CueFrame 2.0.0; a placeholder key against the real Buffer endpoint is used to verify authentication rejection.

## Posting flow

1. User signs in and connects Buffer with a key that has `account:read`, `posts:read`, `posts:write`, `assets:write`.
2. CueFrame Cloud calls Buffer's GraphQL API to list workspaces/TikTok channels and stores the chosen channel id/name/workspace.
3. Browser uploads `video`, `caption` and `due_at` to `POST /api/posts` (multipart).
4. Backend writes the upload to a temporary file outside the persistent volume, streams it to `https://uploads.buffer.com/uploads` using tus, and deletes the temp file in a `finally` block.
5. Backend calls `createPost` with the asset id, caption, channel and UTC due time; stores only the returned Buffer post id, asset id, status and metadata.
6. Queue refresh calls Buffer's `post(id)`. Cancel calls `deletePost(input:{id})` before deleting the local row.

## Local development

```powershell
cd cloud
..\.venv\Scripts\python.exe -m pip install -r requirements.txt
$env:CUEFRAME_COOKIE_SECURE="0"
$env:CUEFRAME_DATA="$env:TEMP\cueframe-cloud-dev"
..\.venv\Scripts\python.exe app.py
# open http://127.0.0.1:8080
```

For production-like run:

```powershell
..\.venv\Scripts\python.exe -m gunicorn --bind 127.0.0.1:8080 --workers 1 --threads 4 --timeout 300 app:app
```

## Deploy (Fly.io)

The app is deployed to Fly.io app `cueframe-cloud` in `sjc` with a 1 GB volume `cueframe_data` mounted at `/data`.

```powershell
cd cloud
$env:USERPROFILE\.fly\bin\flyctl.exe deploy --app cueframe-cloud --remote-only
```

Required Fly secret: `CUEFRAME_SECRET_KEY` (a long random string; derives the Buffer-token encryption key and secret file fallback). Optional: `CUEFRAME_MAX_VIDEO_MB`.

If `CUEFRAME_SECRET_KEY` is absent, the app generates and stores `/data/secret.key` on the volume. Rotating `CUEFRAME_SECRET_KEY` makes existing encrypted Buffer keys unreadable; users reconnect Buffer.

## API summary

Session auth uses an HttpOnly `cf_session` cookie plus an `X-CSRF-Token` header on all state-changing `/api/` requests. Errors are JSON `{ "error": "..." }`.

| Method | Path | Purpose |
|---|---|---|
| GET | `/healthz` | Liveness/database check |
| POST | `/api/register` | JSON `{email,password}` → session |
| POST | `/api/login` | JSON `{email,password}` → session |
| POST | `/api/logout` | Delete session |
| GET | `/api/me` | User, Buffer connection state (no key), CSRF token, limits |
| POST | `/api/account/password` | JSON `{current,new}` |
| POST | `/api/buffer/discover` | JSON `{apiKey}` → TikTok channels |
| POST | `/api/buffer/connect` | JSON `{apiKey,channelId}` → save encrypted key + channel |
| POST | `/api/buffer/disconnect` | Clear Buffer key/channel |
| GET | `/api/posts` | List queue metadata |
| POST | `/api/posts` | multipart `video,caption,due_at` → Buffer upload + schedule |
| POST | `/api/posts/refresh-all` | Refresh statuses from Buffer |
| POST | `/api/posts/<id>/refresh` | Refresh one post |
| POST | `/api/posts/<id>/cancel` | Delete in Buffer then local row |
| DELETE | `/api/posts/<id>` | Remove local non-scheduled entry only |

## Security notes for operators

- Set `CUEFRAME_SECRET_KEY` in Fly secrets; never commit it. The volume is encrypted by Fly and the Buffer keys are additionally Fernet-encrypted.
- Only the Fly app/volume holds account data. No CueFrame server-side TikTok credentials, cookies or passwords exist.
- The site has no CORS headers; only the same-origin web app can call `/api/`. CSRF tokens are per-session and required for mutations. Cookies are HttpOnly, Secure and SameSite=Lax in production.
- The temporary upload uses the machine's ephemeral filesystem, never the Fly volume. A 300 MB request limit keeps memory/disk bounded. After Buffer accepts the upload, the temp file is deleted before scheduling continues; a crash can leave only an ephemeral file that disappears on machine restart.
- Buffer API errors are sanitized; the API key is redacted from messages. Requests to Buffer only use the key in the Authorization header.
- The in-process rate limiter is per worker and resets on restart; a production public launch should use a durable limiter / WAF.
- No email verification means anyone can register with an unowned email address; add an email provider before a serious public launch. No password reset exists yet.
