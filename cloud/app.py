"""CueFrame Cloud — hosted web app backed by each user's own Buffer account.

- Email/password accounts, server-side sessions and CSRF protection.
- Each user pastes a Buffer personal API key; it is encrypted at rest with a key
  derived from CUEFRAME_SECRET_KEY and never returned to the browser.
- A scheduled post uploads its video to Buffer, creates a Buffer custom-scheduled
  post, and stores only metadata. The temporary upload file is deleted immediately.
- No CueFrame worker or Chromium is needed: Buffer handles publishing and retries.

Run locally:  python app.py          (development)
Production:   gunicorn -b 0.0.0.0:8080 -w 2 --timeout 300 app:app
"""
from __future__ import annotations

import base64
import hashlib
import hmac
import os
import re
import secrets
import shutil
import sqlite3
import tempfile
import threading
import time
import uuid
from collections import defaultdict
from datetime import datetime, timezone
from pathlib import Path

from cryptography.fernet import Fernet, InvalidToken
from flask import Flask, current_app, g, jsonify, make_response, render_template, request
from werkzeug.exceptions import HTTPException, RequestEntityTooLarge
from werkzeug.security import check_password_hash, generate_password_hash

try:  # support both "python app.py" inside cloud/ and "from cloud.app import ..."
    from . import buffer_api
except ImportError:  # pragma: no cover
    import buffer_api

BASE_DIR = Path(__file__).resolve().parent
DEFAULT_DATA = BASE_DIR / "instance"
COOKIE_NAME = "cf_session"
SESSION_DAYS = 30
MAX_CAPTION = 2200
MAX_HASHTAGS = 5
MIN_LEAD_MS = 120_000
MAX_LEAD_MS = 366 * 24 * 60 * 60 * 1000
EMAIL_RE = re.compile(r"^[^@\s]+@[^@\s]+\.[^@\s]+$")
HASHTAG_RE = re.compile(r"(?:^|\s)#[\w]+", re.UNICODE)
ALLOWED_EXTENSIONS = (".mp4", ".mov", ".m4v", ".webm", ".avi")
SCHEMA = """
CREATE TABLE IF NOT EXISTS users (
  id TEXT PRIMARY KEY,
  email TEXT NOT NULL UNIQUE COLLATE NOCASE,
  password_hash TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  buffer_token_enc TEXT NOT NULL DEFAULT '',
  buffer_org_id TEXT NOT NULL DEFAULT '',
  buffer_workspace TEXT NOT NULL DEFAULT '',
  buffer_channel_id TEXT NOT NULL DEFAULT '',
  buffer_channel_name TEXT NOT NULL DEFAULT '',
  buffer_display_name TEXT NOT NULL DEFAULT '',
  buffer_connected_at INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS sessions (
  token_hash TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  csrf TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS posts (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  caption TEXT NOT NULL DEFAULT '',
  due_at INTEGER NOT NULL,
  video_name TEXT NOT NULL DEFAULT '',
  video_size INTEGER NOT NULL DEFAULT 0,
  mime TEXT NOT NULL DEFAULT 'video/mp4',
  channel_id TEXT NOT NULL DEFAULT '',
  channel_name TEXT NOT NULL DEFAULT '',
  workspace TEXT NOT NULL DEFAULT '',
  status TEXT NOT NULL DEFAULT 'scheduled',
  message TEXT NOT NULL DEFAULT '',
  buffer_post_id TEXT NOT NULL DEFAULT '',
  buffer_asset_id TEXT NOT NULL DEFAULT '',
  link TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  sent_at INTEGER NOT NULL DEFAULT 0,
  published_at INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_sessions_user ON sessions(user_id);
CREATE INDEX IF NOT EXISTS idx_posts_user_due ON posts(user_id, due_at);
"""
_rate_lock = threading.Lock()
_rate_events: dict[str, list[float]] = defaultdict(list)


def now_ms() -> int:
    return int(time.time() * 1000)


def rate_limit(key: str, limit: int, window_seconds: int) -> bool:
    """True when allowed. Simple in-process sliding-window limiter (per worker)."""
    try:
        if not current_app.config.get("RATE_LIMIT_ENABLED", True):
            return True
    except RuntimeError:
        pass
    now = time.time()
    with _rate_lock:
        events = [t for t in _rate_events[key] if t > now - window_seconds]
        if len(events) >= limit:
            _rate_events[key] = events
            return False
        events.append(now)
        _rate_events[key] = events
        if len(_rate_events) > 5000:
            for old in list(_rate_events)[:1000]:
                if not any(t > now - 3600 for t in _rate_events[old]):
                    _rate_events.pop(old, None)
        return True


def client_ip() -> str:
    forwarded = request.headers.get("Fly-Client-IP") or request.headers.get("X-Forwarded-For", "")
    if forwarded:
        return forwarded.split(",")[0].strip()
    return request.remote_addr or "unknown"


def token_hash(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def derive_fernet(secret: str) -> Fernet:
    key = base64.urlsafe_b64encode(hashlib.sha256(secret.encode("utf-8")).digest())
    return Fernet(key)


def load_secret(data_dir: Path) -> str:
    env = os.environ.get("CUEFRAME_SECRET_KEY", "").strip()
    if env:
        return env
    path = data_dir / "secret.key"
    if path.is_file():
        return path.read_text(encoding="utf-8").strip()
    secret = secrets.token_urlsafe(48)
    path.write_text(secret, encoding="utf-8")
    try:
        os.chmod(path, 0o600)
    except OSError:
        pass
    return secret


def db_connect(path: str) -> sqlite3.Connection:
    conn = sqlite3.connect(path, timeout=20)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA foreign_keys=ON")
    conn.execute("PRAGMA busy_timeout=15000")
    return conn


def init_db(path: str) -> None:
    conn = db_connect(path)
    try:
        conn.execute("PRAGMA journal_mode=WAL")
        conn.executescript(SCHEMA)
        conn.commit()
    finally:
        conn.close()


def public_user(row: sqlite3.Row) -> dict:
    return {
        "id": row["id"],
        "email": row["email"],
        "createdAt": row["created_at"],
    }


def buffer_public(row: sqlite3.Row) -> dict:
    connected = bool(row["buffer_token_enc"] and row["buffer_org_id"] and row["buffer_channel_id"])
    channel_name = row["buffer_channel_name"] or row["buffer_display_name"] or ""
    account = channel_name
    if account and not account.startswith("@"):
        account = "@" + account
    return {
        "connected": connected,
        "workspace": row["buffer_workspace"] if connected else "",
        "channelId": row["buffer_channel_id"] if connected else "",
        "channelName": row["buffer_channel_name"] if connected else "",
        "displayName": row["buffer_display_name"] if connected else "",
        "accountLabel": account if connected else "",
        "connectedAt": row["buffer_connected_at"] if connected else 0,
    }


def post_public(row: sqlite3.Row) -> dict:
    return {
        "id": row["id"],
        "caption": row["caption"],
        "dueAt": row["due_at"],
        "videoName": row["video_name"],
        "videoSize": row["video_size"],
        "mime": row["mime"],
        "channelId": row["channel_id"],
        "channelName": row["channel_name"],
        "workspace": row["workspace"],
        "status": row["status"],
        "message": row["message"],
        "bufferPostId": row["buffer_post_id"],
        "bufferAssetId": row["buffer_asset_id"],
        "link": row["link"],
        "createdAt": row["created_at"],
        "updatedAt": row["updated_at"],
        "sentAt": row["sent_at"],
        "publishedAt": row["published_at"],
    }


def create_app(config: dict | None = None) -> Flask:
    config = dict(config or {})
    data_dir = Path(config.get("DATA_DIR") or os.environ.get("CUEFRAME_DATA") or DEFAULT_DATA)
    data_dir.mkdir(parents=True, exist_ok=True)
    db_path = str(config.get("DATABASE") or data_dir / "cueframe.db")
    secret = str(config.get("SECRET_KEY") or load_secret(data_dir))
    max_video_mb = int(config.get("MAX_VIDEO_MB") or os.environ.get("CUEFRAME_MAX_VIDEO_MB") or 300)
    max_video_bytes = max_video_mb * 1024 * 1024
    init_db(db_path)

    app = Flask(__name__, static_folder=str(BASE_DIR / "static"), template_folder=str(BASE_DIR / "templates"))
    app.config.update(
        DATABASE=db_path,
        DATA_DIR=str(data_dir),
        SECRET_KEY=secret,
        COOKIE_SECURE=bool(config.get("COOKIE_SECURE", os.environ.get("CUEFRAME_COOKIE_SECURE", "1") == "1")),
        MAX_VIDEO_BYTES=max_video_bytes,
        MAX_VIDEO_MB=max_video_mb,
        MAX_CONTENT_LENGTH=max_video_bytes + 24 * 1024 * 1024,
        FERNET=derive_fernet(secret),
        PUBLIC_URL=str(config.get("PUBLIC_URL") or os.environ.get("CUEFRAME_PUBLIC_URL") or ""),
        TESTING=bool(config.get("TESTING", False)),
        RATE_LIMIT_ENABLED=bool(config.get("RATE_LIMIT_ENABLED", True)),
    )

    # ── request plumbing ────────────────────────────────────────────────
    def get_db() -> sqlite3.Connection:
        if "db" not in g:
            g.db = db_connect(current_app.config["DATABASE"])
        return g.db

    def current_user_row():
        if getattr(g, "user", None) is not None:
            return g.user
        token = request.cookies.get(COOKIE_NAME, "")
        if not token:
            return None
        row = get_db().execute(
            "SELECT u.*, s.csrf AS session_csrf, s.expires_at AS session_expires "
            "FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.token_hash = ?",
            (token_hash(token),),
        ).fetchone()
        if row is None or row["session_expires"] <= now_ms():
            return None
        g.user = row
        return row

    def json_error(message: str, status: int = 400):
        return jsonify({"error": message}), status

    def require_user():
        row = current_user_row()
        if row is None:
            return None
        return row

    def buffer_token(row: sqlite3.Row) -> str:
        try:
            return current_app.config["FERNET"].decrypt(row["buffer_token_enc"].encode()).decode()
        except (InvalidToken, ValueError, TypeError):
            return ""

    @app.after_request
    def security_headers(response):
        response.headers.setdefault("X-Content-Type-Options", "nosniff")
        response.headers.setdefault("Referrer-Policy", "no-referrer")
        response.headers.setdefault("X-Frame-Options", "DENY")
        response.headers.setdefault("Cross-Origin-Resource-Policy", "same-origin")
        if request.path.startswith("/api/"):
            response.headers["Cache-Control"] = "no-store"
        elif request.path == "/":
            response.headers["Cache-Control"] = "no-store"
            response.headers["Content-Security-Policy"] = (
                "default-src 'self'; img-src 'self' data: blob:; media-src 'self' blob:; "
                "style-src 'self'; script-src 'self'; connect-src 'self'; "
                "frame-ancestors 'none'; base-uri 'none'; form-action 'self'"
            )
        return response

    @app.teardown_appcontext
    def close_db(error):
        db = g.pop("db", None)
        if db is not None:
            db.close()

    @app.before_request
    def guard():
        g.user = None
        if not request.path.startswith("/api/"):
            return None
        if request.path in ("/api/login", "/api/register"):
            return None
        row = current_user_row()
        if row is None:
            return json_error("Sign in first.", 401)
        if request.method in ("POST", "PUT", "PATCH", "DELETE"):
            supplied = request.headers.get("X-CSRF-Token", "")
            expected = row["session_csrf"] or ""
            if not supplied or not hmac.compare_digest(supplied, expected):
                return json_error("Your session expired or the request was blocked. Refresh the page and try again.", 403)
        return None

    def make_session(user_row: sqlite3.Row) -> tuple[str, str]:
        token = secrets.token_urlsafe(32)
        csrf = secrets.token_urlsafe(24)
        conn = get_db()
        conn.execute("DELETE FROM sessions WHERE expires_at <= ?", (now_ms(),))
        conn.execute(
            "INSERT INTO sessions (token_hash, user_id, csrf, created_at, expires_at) VALUES (?,?,?,?,?)",
            (token_hash(token), user_row["id"], csrf, now_ms(), now_ms() + SESSION_DAYS * 86400_000),
        )
        conn.commit()
        return token, csrf

    def set_session_cookie(response, token: str):
        response.set_cookie(
            COOKIE_NAME, token, max_age=SESSION_DAYS * 86400, path="/",
            httponly=True, secure=bool(current_app.config["COOKIE_SECURE"]), samesite="Lax",
        )
        return response

    def me_payload(user_row: sqlite3.Row, csrf: str | None = None) -> dict:
        csrf = csrf if csrf is not None else (user_row["session_csrf"] if "session_csrf" in user_row.keys() else "")
        return {
            "user": public_user(user_row),
            "buffer": buffer_public(user_row),
            "csrf": csrf,
            "limits": {
                "maxVideoMb": current_app.config["MAX_VIDEO_MB"],
                "maxCaption": MAX_CAPTION,
                "maxHashtags": MAX_HASHTAGS,
                "minLeadMinutes": MIN_LEAD_MS // 60000,
                "storage": "none",
            },
        }

    # ── pages ────────────────────────────────────────────────────────────
    @app.get("/")
    def index():
        return render_template("index.html")

    @app.get("/healthz")
    def healthz():
        try:
            get_db().execute("SELECT 1").fetchone()
            return jsonify({"ok": True, "service": "cueframe-cloud", "time": now_ms()})
        except Exception:
            return jsonify({"ok": False}), 503

    # ── accounts ─────────────────────────────────────────────────────────
    @app.post("/api/register")
    def register():
        if not rate_limit("register:" + client_ip(), 8, 600):
            return json_error("Too many sign-up attempts. Wait a few minutes and try again.", 429)
        data = request.get_json(silent=True)
        if not isinstance(data, dict):
            return json_error("Send a JSON request.")
        email = str(data.get("email") or "").strip().lower()
        password = str(data.get("password") or "")
        if not EMAIL_RE.match(email) or len(email) > 254:
            return json_error("Enter a valid email address.")
        if len(password) < 10 or len(password) > 256:
            return json_error("Use a password between 10 and 256 characters.")
        if not rate_limit("register-ip:" + client_ip(), 8, 600):
            return json_error("Too many sign-up attempts. Wait a few minutes and try again.", 429)
        conn = get_db()
        if conn.execute("SELECT 1 FROM users WHERE email = ?", (email,)).fetchone():
            return json_error("An account with that email already exists. Sign in instead.", 409)
        user_id = uuid.uuid4().hex
        try:
            conn.execute(
                "INSERT INTO users (id, email, password_hash, created_at) VALUES (?,?,?,?)",
                (user_id, email, generate_password_hash(password), now_ms()),
            )
            conn.commit()
        except sqlite3.IntegrityError:
            return json_error("An account with that email already exists. Sign in instead.", 409)
        row = conn.execute("SELECT * FROM users WHERE id = ?", (user_id,)).fetchone()
        token, csrf = make_session(row)
        response = make_response(jsonify({"ok": True, **me_payload(row, csrf)}))
        return set_session_cookie(response, token)

    @app.post("/api/login")
    def login():
        if not rate_limit("login-ip:" + client_ip(), 25, 600):
            return json_error("Too many sign-in attempts. Wait a few minutes and try again.", 429)
        data = request.get_json(silent=True)
        if not isinstance(data, dict):
            return json_error("Send a JSON request.")
        email = str(data.get("email") or "").strip().lower()
        password = str(data.get("password") or "")
        row = get_db().execute("SELECT * FROM users WHERE email = ?", (email,)).fetchone()
        if row is None or not check_password_hash(row["password_hash"], password):
            return json_error("Email or password is incorrect.", 401)
        token, csrf = make_session(row)
        response = make_response(jsonify({"ok": True, **me_payload(row, csrf)}))
        return set_session_cookie(response, token)

    @app.post("/api/logout")
    def logout():
        token = request.cookies.get(COOKIE_NAME, "")
        if token:
            conn = get_db()
            conn.execute("DELETE FROM sessions WHERE token_hash = ?", (token_hash(token),))
            conn.commit()
        response = make_response(jsonify({"ok": True}))
        response.delete_cookie(COOKIE_NAME, path="/")
        return response

    @app.get("/api/me")
    def me():
        row = require_user()
        if row is None:
            return json_error("Sign in first.", 401)
        return jsonify({"ok": True, **me_payload(row)})

    @app.post("/api/account/password")
    def change_password():
        row = require_user()
        data = request.get_json(silent=True)
        if row is None or not isinstance(data, dict):
            return json_error("Sign in first.", 401)
        current = str(data.get("current") or "")
        new = str(data.get("new") or "")
        if not check_password_hash(row["password_hash"], current):
            return json_error("Your current password is incorrect.")
        if len(new) < 10 or len(new) > 256:
            return json_error("Use a new password between 10 and 256 characters.")
        conn = get_db()
        conn.execute("UPDATE users SET password_hash = ? WHERE id = ?", (generate_password_hash(new), row["id"]))
        conn.commit()
        return jsonify({"ok": True})

    @app.post("/api/account/delete")
    def delete_account():
        row = require_user()
        data = request.get_json(silent=True)
        if row is None or not isinstance(data, dict):
            return json_error("Sign in first.", 401)
        password = str(data.get("password") or "")
        if not check_password_hash(row["password_hash"], password):
            return json_error("Your password is incorrect.")
        conn = get_db()
        conn.execute("DELETE FROM users WHERE id = ?", (row["id"],))
        conn.commit()
        response = make_response(jsonify({"ok": True}))
        response.delete_cookie(COOKIE_NAME, path="/")
        return response

    # ── Buffer connection ────────────────────────────────────────────────
    @app.post("/api/buffer/discover")
    def buffer_discover():
        row = require_user()
        if row is None:
            return json_error("Sign in first.", 401)
        if not rate_limit("buffer-discover:" + row["id"], 15, 300):
            return json_error("Too many Buffer connection attempts. Wait a minute and try again.", 429)
        data = request.get_json(silent=True)
        key = str((data or {}).get("apiKey") or "").strip()
        if not key or len(key) > 4096:
            return json_error("Paste a Buffer API key.")
        try:
            channels = buffer_api.discover_channels(key)
        except buffer_api.BufferError as error:
            return json_error(str(error), 400)
        return jsonify({"ok": True, "channels": channels})

    @app.post("/api/buffer/connect")
    def buffer_connect():
        row = require_user()
        if row is None:
            return json_error("Sign in first.", 401)
        if not rate_limit("buffer-connect:" + row["id"], 10, 300):
            return json_error("Too many Buffer connection attempts. Wait a minute and try again.", 429)
        data = request.get_json(silent=True)
        if not isinstance(data, dict):
            return json_error("Send a JSON request.")
        key = str(data.get("apiKey") or "").strip()
        channel_id = str(data.get("channelId") or "").strip()
        if not key or len(key) > 4096:
            return json_error("Paste a Buffer API key.")
        if not channel_id:
            return json_error("Choose a Buffer TikTok channel.")
        try:
            channels = buffer_api.discover_channels(key)
        except buffer_api.BufferError as error:
            return json_error(str(error), 400)
        selected = next((c for c in channels if c["id"] == channel_id), None)
        if selected is None:
            return json_error("That TikTok channel is not available for this Buffer key. Refresh the channel list and try again.")
        if selected.get("issue"):
            return json_error(selected["issue"])
        encrypted = current_app.config["FERNET"].encrypt(key.encode("utf-8")).decode("ascii")
        conn = get_db()
        conn.execute(
            "UPDATE users SET buffer_token_enc=?, buffer_org_id=?, buffer_workspace=?, "
            "buffer_channel_id=?, buffer_channel_name=?, buffer_display_name=?, buffer_connected_at=? WHERE id=?",
            (encrypted, selected["organizationId"], selected["workspace"], selected["id"],
             selected["name"], selected["displayName"], now_ms(), row["id"]),
        )
        conn.commit()
        fresh = conn.execute("SELECT * FROM users WHERE id = ?", (row["id"],)).fetchone()
        return jsonify({"ok": True, "buffer": buffer_public(fresh)})

    @app.post("/api/buffer/disconnect")
    def buffer_disconnect():
        row = require_user()
        if row is None:
            return json_error("Sign in first.", 401)
        conn = get_db()
        conn.execute(
            "UPDATE users SET buffer_token_enc='', buffer_org_id='', buffer_workspace='', "
            "buffer_channel_id='', buffer_channel_name='', buffer_display_name='', buffer_connected_at=0 WHERE id=?",
            (row["id"],),
        )
        conn.commit()
        return jsonify({"ok": True})

    # ── posts ────────────────────────────────────────────────────────────
    def get_post_row(post_id: str, user_id: str):
        return get_db().execute("SELECT * FROM posts WHERE id = ? AND user_id = ?", (post_id, user_id)).fetchone()

    def validate_caption(caption: str) -> str | None:
        if len(caption) > MAX_CAPTION:
            return f"Buffer's TikTok limit is {MAX_CAPTION:,} characters. Shorten the caption."
        tags = len(HASHTAG_RE.findall(caption))
        if tags > MAX_HASHTAGS:
            return f"Buffer's TikTok limit is {MAX_HASHTAGS} hashtags; this caption has {tags}. Remove some."
        return None

    @app.get("/api/posts")
    def list_posts():
        row = require_user()
        if row is None:
            return json_error("Sign in first.", 401)
        rows = get_db().execute("SELECT * FROM posts WHERE user_id = ? ORDER BY due_at ASC", (row["id"],)).fetchall()
        return jsonify({"ok": True, "posts": [post_public(p) for p in rows]})

    @app.post("/api/posts")
    def create_post_route():
        row = require_user()
        if row is None:
            return json_error("Sign in first.", 401)
        if not buffer_public(row)["connected"]:
            return json_error("Connect Buffer first in Settings before scheduling a post.", 400)
        if not rate_limit("post:" + row["id"], 20, 300):
            return json_error("Too many post attempts. Wait a couple of minutes and try again.", 429)
        token = buffer_token(row)
        if not token:
            return json_error("Your Buffer connection could not be read. Reconnect Buffer in Settings.", 400)
        caption = (request.form.get("caption") or "").replace("\r\n", "\n").replace("\r", "\n").strip()
        problem = validate_caption(caption)
        if problem:
            return json_error(problem, 400)
        raw_due = (request.form.get("due_at") or "").strip()
        try:
            due_at = int(raw_due)
        except ValueError:
            return json_error("Choose a valid date and time.")
        now = now_ms()
        if due_at < now + MIN_LEAD_MS:
            return json_error("Buffer needs at least two minutes of lead time. Choose a later time.")
        if due_at > now + MAX_LEAD_MS:
            return json_error("Choose a time within the next year.")
        upload = request.files.get("video")
        if upload is None or not upload.filename:
            return json_error("Choose a video to upload.")
        filename = os.path.basename(upload.filename.replace("\\", "/"))
        extension = os.path.splitext(filename)[1].lower()
        if extension not in ALLOWED_EXTENSIONS:
            return json_error("Choose an MP4, MOV, M4V, WebM or AVI video.")
        if len(filename) > 255:
            return json_error("The video filename is too long. Rename it and try again.")
        max_bytes = current_app.config["MAX_VIDEO_BYTES"]
        temp_path = None
        try:
            with tempfile.NamedTemporaryFile(prefix="cueframe-cloud-", suffix=extension, delete=False) as temp:
                temp_path = temp.name
                shutil.copyfileobj(upload.stream, temp, length=1024 * 1024)
            size = os.path.getsize(temp_path)
            if size <= 0:
                return json_error("That video file is empty.")
            if size > max_bytes:
                return json_error(f"Videos on CueFrame Cloud are limited to {current_app.config['MAX_VIDEO_MB']} MB. Use the desktop app or a smaller export.", 413)
            mime = upload.mimetype if (upload.mimetype or "").startswith("video/") else "video/mp4"
            try:
                asset_id = buffer_api.upload_video(temp_path, filename, token, row["buffer_org_id"])
            except buffer_api.BufferError as error:
                return json_error(str(error), 502)
            finally:
                if temp_path:
                    try:
                        os.remove(temp_path)
                    except OSError:
                        pass
                    temp_path = None
            try:
                remote = buffer_api.create_post(token, row["buffer_channel_id"], caption, due_at, asset_id)
                post_id = uuid.uuid4().hex
                conn = get_db()
                conn.execute(
                    "INSERT INTO posts (id, user_id, caption, due_at, video_name, video_size, mime, channel_id, "
                    "channel_name, workspace, status, message, buffer_post_id, buffer_asset_id, created_at, updated_at) "
                    "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    (post_id, row["id"], caption, due_at, filename, size, mime, row["buffer_channel_id"],
                     row["buffer_channel_name"], row["buffer_workspace"], "scheduled", "Scheduled in Buffer.",
                     str(remote.get("id") or ""), asset_id, now, now),
                )
                conn.commit()
                saved = get_post_row(post_id, row["id"])
                return jsonify({"ok": True, "post": post_public(saved)}), 201
            except buffer_api.BufferUncertain as error:
                post_id = uuid.uuid4().hex
                conn = get_db()
                conn.execute(
                    "INSERT INTO posts (id, user_id, caption, due_at, video_name, video_size, mime, channel_id, "
                    "channel_name, workspace, status, message, buffer_asset_id, created_at, updated_at) "
                    "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    (post_id, row["id"], caption, due_at, filename, size, mime, row["buffer_channel_id"],
                     row["buffer_channel_name"], row["buffer_workspace"], "review",
                     "Buffer did not confirm whether this post was scheduled. Check Buffer before trying again. "
                     + str(error), asset_id, now, now),
                )
                conn.commit()
                saved = get_post_row(post_id, row["id"])
                return jsonify({"error": str(error), "review": True, "post": post_public(saved)}), 502
            except buffer_api.BufferError as error:
                return json_error(str(error), 502)
        finally:
            if temp_path:
                try:
                    os.remove(temp_path)
                except OSError:
                    pass

    def refresh_post_row(row: sqlite3.Row, token: str) -> sqlite3.Row:
        conn = get_db()
        try:
            remote = buffer_api.get_post(token, row["buffer_post_id"])
            status, message = buffer_api.map_status(remote)
            link = str(remote.get("externalLink") or "")
            sent_at = parse_iso_ms(remote.get("sentAt"))
            published_at = now_ms() if status == "posted" else row["published_at"]
            conn.execute(
                "UPDATE posts SET status=?, message=?, link=?, sent_at=?, published_at=?, updated_at=? WHERE id=?",
                (status, message, link, sent_at or row["sent_at"], published_at, now_ms(), row["id"]),
            )
            conn.commit()
        except buffer_api.BufferNotFound:
            conn.execute(
                "UPDATE posts SET status='review', message=?, updated_at=? WHERE id=?",
                ("Buffer no longer lists this post. It may have been removed there. Check Buffer before retrying.", now_ms(), row["id"]),
            )
            conn.commit()
        except buffer_api.BufferError:
            raise
        return get_post_row(row["id"], row["user_id"])

    def parse_iso_ms(value) -> int:
        if not value:
            return 0
        try:
            text = str(value).replace("Z", "+00:00")
            dt = datetime.fromisoformat(text)
            if dt.tzinfo is None:
                dt = dt.replace(tzinfo=timezone.utc)
            return int(dt.timestamp() * 1000)
        except Exception:
            return 0

    @app.post("/api/posts/refresh-all")
    def refresh_all():
        row = require_user()
        if row is None:
            return json_error("Sign in first.", 401)
        token = buffer_token(row)
        if not token:
            return json_error("Your Buffer connection could not be read. Reconnect Buffer in Settings.", 400)
        rows = get_db().execute(
            "SELECT * FROM posts WHERE user_id = ? AND buffer_post_id != '' AND status IN ('scheduled','review') ORDER BY due_at ASC",
            (row["id"],),
        ).fetchall()
        errors = []
        for post in rows:
            try:
                refresh_post_row(post, token)
            except buffer_api.BufferError as error:
                errors.append({"id": post["id"], "error": str(error)})
        latest = get_db().execute("SELECT * FROM posts WHERE user_id = ? ORDER BY due_at ASC", (row["id"],)).fetchall()
        return jsonify({"ok": not errors, "posts": [post_public(p) for p in latest], "errors": errors})

    @app.post("/api/posts/<post_id>/refresh")
    def refresh_one(post_id):
        row = require_user()
        if row is None:
            return json_error("Sign in first.", 401)
        post = get_post_row(post_id, row["id"])
        if post is None:
            return json_error("That post is no longer in your queue.", 404)
        if not post["buffer_post_id"]:
            return jsonify({"ok": True, "post": post_public(post), "note": "No Buffer post ID is stored. Check Buffer."})
        token = buffer_token(row)
        if not token:
            return json_error("Your Buffer connection could not be read. Reconnect Buffer in Settings.", 400)
        try:
            updated = refresh_post_row(post, token)
        except buffer_api.BufferError as error:
            return json_error(str(error), 502)
        return jsonify({"ok": True, "post": post_public(updated)})

    @app.post("/api/posts/<post_id>/cancel")
    def cancel_post(post_id):
        row = require_user()
        if row is None:
            return json_error("Sign in first.", 401)
        post = get_post_row(post_id, row["id"])
        if post is None:
            return json_error("That post is no longer in your queue.", 404)
        if post["status"] != "scheduled" or not post["buffer_post_id"]:
            return json_error("Only a scheduled Buffer post can be cancelled. Delete the local entry if you no longer need it.")
        token = buffer_token(row)
        if not token:
            return json_error("Your Buffer connection could not be read. Reconnect Buffer in Settings.", 400)
        try:
            buffer_api.delete_post(token, post["buffer_post_id"])
        except buffer_api.BufferNotFound:
            pass  # already gone in Buffer
        except buffer_api.BufferError as error:
            return json_error(str(error), 502)
        conn = get_db()
        conn.execute("DELETE FROM posts WHERE id = ? AND user_id = ?", (post_id, row["id"]))
        conn.commit()
        return jsonify({"ok": True})

    @app.delete("/api/posts/<post_id>")
    def delete_post(post_id):
        row = require_user()
        if row is None:
            return json_error("Sign in first.", 401)
        post = get_post_row(post_id, row["id"])
        if post is None:
            return json_error("That post is no longer in your queue.", 404)
        if post["status"] == "scheduled" and post["buffer_post_id"]:
            return json_error("This post is still scheduled in Buffer. Cancel it first so the Buffer post is removed too.")
        conn = get_db()
        conn.execute("DELETE FROM posts WHERE id = ? AND user_id = ?", (post_id, row["id"]))
        conn.commit()
        return jsonify({"ok": True})

    # ── friendly errors ──────────────────────────────────────────────────
    @app.errorhandler(RequestEntityTooLarge)
    def too_large(error):
        return json_error(f"That upload is too large. Videos on CueFrame Cloud are limited to {current_app.config['MAX_VIDEO_MB']} MB.", 413)

    @app.errorhandler(HTTPException)
    def http_error(error):
        if request.path.startswith("/api/"):
            return jsonify({"error": error.description or "Request failed."}), error.code
        return error

    @app.errorhandler(Exception)
    def failure(error):
        current_app.logger.exception("Unhandled CueFrame Cloud error")
        if request.path.startswith("/api/"):
            return jsonify({"error": "Could not complete that action. Check your queue and try again."}), 500
        return "CueFrame Cloud hit an unexpected error.", 500

    return app


app = create_app()

if __name__ == "__main__":
    app.run(host="127.0.0.1", port=8080, debug=False)
