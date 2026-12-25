"""CueFrame's local TikTok queue.

Every video is stored on this PC. A scheduled post is published by driving
TikTok Studio in CueFrame's own Chrome profile at its due time. There is no
Buffer (or any other) scheduling service in the middle.
"""

import json
import logging
import os
import sqlite3
import threading
import time
from contextlib import contextmanager
from datetime import datetime
from pathlib import Path
from urllib.parse import urlsplit

from tiktok_poster import (
    NotConnected,
    PostFailed,
    PostUncertain,
    TikTokError,
    TikTokPoster,
    WrongAccount,
)


EDITABLE = ("draft", "failed", "missed")
MISSED_GRACE = 300  # seconds after the due time that we still try to post

REVIEW_MESSAGE = (
    "CueFrame could not confirm the post on TikTok. Check your TikTok profile "
    "before trying again."
)
STOPPED_MESSAGE = (
    "CueFrame stopped while posting this video to TikTok. Check your TikTok "
    "profile before trying again."
)
MISSED_MESSAGE = (
    "The scheduled time passed before CueFrame could post. Pick a new time and "
    "try again."
)


class Problem(Exception):
    def __init__(self, message, status=400):
        super().__init__(message)
        self.status = status


def timestamp(value):
    try:
        parsed = datetime.fromisoformat(value)
        if parsed.tzinfo:
            return int(parsed.timestamp())
    except (TypeError, ValueError, OverflowError, OSError):
        return None


def now():
    return int(time.time())


def get_post(connection, identifier):
    row = connection.execute("SELECT * FROM posts WHERE id = ?", (identifier,)).fetchone()
    if row is None:
        raise Problem("This post no longer exists.", 404)
    return dict(row)


def update(connection, post, **changes):
    changes.update(revision=post["revision"] + 1, updated=now())
    fields = ", ".join(f"{name} = ?" for name in changes)
    result = connection.execute(
        f"UPDATE posts SET {fields} WHERE id = ? AND revision = ?",
        (*changes.values(), post["id"], post["revision"]),
    )
    if not result.rowcount:
        raise Problem("This post changed. Reopen it from the queue.", 409)
    return {**post, **changes}


class Scheduler:
    def __init__(self, folder, poster=None):
        self.folder = Path(folder)
        self.database = self.folder / "queue.sqlite3"
        self.videos = self.folder / "videos"
        self.videos.mkdir(parents=True, exist_ok=True)
        self.poster = poster or TikTokPoster(self.folder / "chrome-profile")
        self.wake = threading.Event()

        self._browser_lock = threading.Lock()
        self._state_lock = threading.RLock()
        self._login_active = False
        self._check_active = False
        self._publish_active = False
        self.tiktok = {
            "status": "unknown",
            "account": None,
            "message": "",
            "checked_at": None,
        }
        self._prepare_database()

    # ── storage ─────────────────────────────────────────────────────────

    @contextmanager
    def connect(self, write=False):
        connection = sqlite3.connect(self.database, timeout=10)
        connection.row_factory = sqlite3.Row
        try:
            with connection:
                if write:
                    connection.execute("BEGIN IMMEDIATE")
                yield connection
        finally:
            connection.close()

    def _legacy_database(self):
        """True for a queue created by the old Buffer-based CueFrame."""
        if not self.database.exists():
            return False
        connection = None
        try:
            connection = sqlite3.connect(self.database)
            tables = {
                row[0] for row in connection.execute("SELECT name FROM sqlite_master WHERE type='table'")
            }
            if "account" in tables:
                return True
            if "posts" in tables:
                columns = {row[1] for row in connection.execute("PRAGMA table_info(posts)")}
                if "service" in columns or "channel_id" in columns:
                    return True
        except sqlite3.DatabaseError:
            return True
        finally:
            if connection is not None:
                try:
                    connection.close()
                except Exception:
                    pass
        return False

    def _prepare_database(self):
        if self._legacy_database():
            backup = self.database.with_name("queue.sqlite3.buffer-backup")
            try:
                for suffix in ("-wal", "-shm"):
                    extra = Path(str(self.database) + suffix)
                    if extra.exists():
                        extra.unlink()
                os.replace(self.database, backup)
                logging.warning("Moved the previous Buffer-era queue to %s", backup.name)
            except OSError:
                logging.exception("Could not move the previous queue database")

        with self.connect(write=True) as connection:
            connection.execute("""
                CREATE TABLE IF NOT EXISTS posts (
                    id TEXT PRIMARY KEY,
                    media TEXT NOT NULL,
                    filename TEXT NOT NULL,
                    bytes INTEGER NOT NULL,
                    duration REAL NOT NULL,
                    poster INTEGER NOT NULL,
                    caption TEXT NOT NULL DEFAULT '',
                    privacy TEXT NOT NULL DEFAULT 'everyone',
                    account TEXT,
                    due INTEGER,
                    state TEXT NOT NULL DEFAULT 'draft',
                    message TEXT NOT NULL DEFAULT '',
                    progress INTEGER NOT NULL DEFAULT 0,
                    published_at INTEGER,
                    link TEXT,
                    updated INTEGER NOT NULL,
                    revision INTEGER NOT NULL DEFAULT 0
                )
            """)
            columns = {row[1] for row in connection.execute("PRAGMA table_info(posts)")}
            if "account" not in columns:
                connection.execute("ALTER TABLE posts ADD COLUMN account TEXT")
            # A posting interrupted by a crash has an unknown outcome on TikTok.
            connection.execute(
                "UPDATE posts SET state='review', message=?, progress=0 WHERE state='publishing'",
                (STOPPED_MESSAGE,),
            )

    # ── TikTok session ──────────────────────────────────────────────────

    def session_view(self):
        with self._state_lock:
            view = dict(self.tiktok)
            view["busy"] = self._login_active or self._check_active or self._publish_active
            return view

    def _apply_session_result(self, result):
        result = result or {}
        status = result.get("status") or "error"
        account = result.get("account")
        message = result.get("message") or ""
        if status == "connected":
            if account:
                message = ""
            else:
                status = "error"
                message = message or "TikTok did not report which account is signed in."
        if status == "not_connected" and not message:
            message = "TikTok is not signed in. Connect TikTok in CueFrame to post."
        with self._state_lock:
            self.tiktok = {
                "status": status,
                "account": account or None,
                "message": message,
                "checked_at": now(),
            }
            return self.session_view()

    def check_session_now(self):
        """Run a blocking session check (used by the tests and internal threads)."""
        with self._state_lock:
            if self._login_active or self._publish_active:
                raise Problem("Wait for the current TikTok operation to finish.", 409)
            self._check_active = True
            self.tiktok = {
                **self.tiktok,
                "status": "checking",
                "message": "Checking your TikTok connection…",
            }
        try:
            try:
                result = self.poster.check_session()
            except TikTokError as error:
                result = {"status": "error", "account": None, "message": str(error)}
            except Exception:
                logging.exception("Could not check the TikTok session")
                result = {
                    "status": "error",
                    "account": None,
                    "message": "Could not check the TikTok connection. Try Check connection again.",
                }
        finally:
            with self._state_lock:
                self._check_active = False
            self.wake.set()
        return self._apply_session_result(result)

    def start_session_check(self):
        with self._state_lock:
            if self._login_active or self._check_active or self._publish_active:
                return self.session_view()
            self._check_active = True
            self.tiktok = {
                **self.tiktok,
                "status": "checking",
                "message": "Checking your TikTok connection…",
            }
            view = self.session_view()
        threading.Thread(target=self._check_thread, name="CueFrameSessionCheck", daemon=True).start()
        return view

    def _check_thread(self):
        result = None
        try:
            try:
                result = self.poster.check_session()
            except TikTokError as error:
                result = {"status": "error", "account": None, "message": str(error)}
            except Exception:
                logging.exception("Could not check the TikTok session")
                result = {
                    "status": "error",
                    "account": None,
                    "message": "Could not check the TikTok connection. Try Check connection again.",
                }
        finally:
            with self._state_lock:
                self._check_active = False
            self.wake.set()
        self._apply_session_result(result)

    def start_login(self):
        with self._state_lock:
            if self._login_active:
                return self.session_view()
            if self._publish_active:
                raise Problem(
                    "CueFrame is posting a video to TikTok right now. Try again when it finishes.",
                    409,
                )
            if self._check_active:
                raise Problem("CueFrame is checking the TikTok connection. Try again in a moment.", 409)
            self._login_active = True
            self.tiktok = {
                **self.tiktok,
                "status": "logging_in",
                "message": "Chrome is open. Sign in to TikTok there.",
            }
            view = self.session_view()
        threading.Thread(target=self._login_thread, name="CueFrameTikTokLogin", daemon=True).start()
        return view

    def _login_thread(self):
        result = None

        def report(payload):
            if not isinstance(payload, dict):
                return
            with self._state_lock:
                if self.tiktok.get("status") != "logging_in":
                    return
                current = dict(self.tiktok)
                current.update(payload)
                self.tiktok = current

        try:
            try:
                result = self.poster.login(on_status=report)
            except TikTokError as error:
                result = {"status": "error", "account": None, "message": str(error)}
            except Exception:
                logging.exception("TikTok login failed")
                result = {
                    "status": "error",
                    "account": None,
                    "message": "Could not open the TikTok login window. Close any CueFrame Chrome window and try again.",
                }
            self._apply_session_result(result)
        finally:
            with self._state_lock:
                self._login_active = False
            self.wake.set()

    def reset_tiktok(self):
        """Forget the local Chrome profile (sign out of TikTok)."""
        with self._state_lock:
            if self._login_active or self._check_active or self._publish_active:
                raise Problem("Wait for the current TikTok operation to finish.", 409)
            self.tiktok = {
                "status": "not_connected",
                "account": None,
                "message": "The TikTok session was cleared. Connect TikTok to sign in again.",
                "checked_at": now(),
            }
        profile = getattr(self.poster, "profile_dir", None)
        if profile:
            try:
                import shutil
                shutil.rmtree(profile, ignore_errors=True)
            except Exception:
                logging.exception("Could not remove the Chrome profile")
        return self.session_view()

    def _require_connected(self):
        session = self.session_view()
        if session["status"] == "connected":
            return session
        explanations = {
            "checking": "CueFrame is checking your TikTok connection. Try again in a moment.",
            "unknown": "CueFrame is checking your TikTok connection. Try again in a moment.",
            "logging_in": "Finish signing in to TikTok in the Chrome window first.",
            "not_connected": "Connect TikTok before scheduling.",
            "error": session.get("message") or "The TikTok connection needs attention. Check the connection first.",
        }
        raise Problem(explanations.get(session["status"], "Connect TikTok before scheduling."), 409)

    # ── drafts ──────────────────────────────────────────────────────────

    def snapshot(self):
        with self.connect() as connection:
            return {
                "tiktok": self.session_view(),
                "posts": [dict(row) for row in connection.execute("SELECT * FROM posts ORDER BY updated DESC")],
            }

    def get(self, identifier):
        with self.connect() as connection:
            return get_post(connection, identifier)

    def save(self, identifier, revision, details, video):
        previous = None
        with self.connect(write=True) as connection:
            if revision == 0:
                if not video:
                    raise Problem("Choose a video first.")
                result = connection.execute("""
                    INSERT OR IGNORE INTO posts(id, media, filename, bytes, duration, poster, updated)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                """, (identifier, video["media"], video["filename"], video["bytes"], video["duration"],
                      video["poster"], now()))
                if not result.rowcount:
                    raise Problem("This video was already saved. Check your queue.", 409)
            post = get_post(connection, identifier)
            if post["state"] not in EDITABLE or revision != post["revision"]:
                raise Problem("This post changed. Reopen it from the queue.", 409)
            if video and revision:
                previous = post["media"]
            saved = update(connection, post, **(video or {}), **details,
                           state="draft", message="", progress=0)
        return saved, previous

    def enqueue(self, identifier, revision):
        with self.connect(write=True) as connection:
            post = get_post(connection, identifier)
            if post["state"] != "draft" or post["revision"] != revision:
                raise Problem("Only a current draft can be scheduled. Check your queue.", 409)
            if not post["due"] or post["due"] < now() + 120:
                raise Problem("Choose a time at least two minutes from now.")
            session = self._require_connected()
            account = session.get("account")
            if not account:
                raise Problem("Connect TikTok before scheduling.", 409)
            if not (self.videos / post["media"]).is_file():
                raise Problem("The saved video is missing. Upload the video again.", 409)
            post = update(connection, post, state="scheduled", message="", progress=0, account=account)
        self.wake.set()
        return post

    # ── queue actions ───────────────────────────────────────────────────

    def cancel(self, identifier, revision):
        with self.connect(write=True) as connection:
            post = get_post(connection, identifier)
            if revision != post["revision"]:
                raise Problem("This post changed. Check the latest status.", 409)
            if post["state"] == "publishing":
                raise Problem("CueFrame is posting this video to TikTok right now and cannot cancel it.", 409)
            if post["state"] != "scheduled":
                raise Problem("Only a scheduled post can be cancelled.", 409)
            return update(connection, post, state="draft", message="", progress=0)

    def reopen(self, identifier, revision, checked):
        """Return a Needs-review post to drafts after the user checked TikTok."""
        with self.connect(write=True) as connection:
            post = get_post(connection, identifier)
            if revision != post["revision"]:
                raise Problem("This post changed. Check the latest status.", 409)
            if post["state"] != "review":
                raise Problem("Only a post that needs review can be returned to drafts.", 409)
            if checked is not True:
                raise Problem("Confirm that you checked TikTok first.", 409)
            return update(connection, post, state="draft", message="", progress=0)

    def mark_posted(self, identifier, revision):
        """Resolve a Needs-review post that the user can see on TikTok."""
        with self.connect(write=True) as connection:
            post = get_post(connection, identifier)
            if revision != post["revision"]:
                raise Problem("This post changed. Check the latest status.", 409)
            if post["state"] != "review":
                raise Problem("Only a post that needs review can be marked as posted.", 409)
            return update(connection, post, state="published", published_at=now(),
                          message="", progress=100)

    def remove(self, identifier, revision, reviewed):
        with self.connect(write=True) as connection:
            post = get_post(connection, identifier)
            if revision != post["revision"]:
                raise Problem("This post changed. Reopen it from the queue.", 409)
            if post["state"] == "publishing":
                raise Problem("CueFrame is posting this video to TikTok right now. Wait for it to finish.", 409)
            if post["state"] == "scheduled":
                raise Problem("Cancel the schedule first, then delete the draft.", 409)
            if post["state"] == "review" and not reviewed:
                raise Problem("Check TikTok first, then confirm removing this entry.", 409)
            connection.execute("DELETE FROM posts WHERE id=?", (identifier,))
            return post["media"]

    def change(self, post, **changes):
        with self.connect(write=True) as connection:
            return update(connection, post, **changes)

    # ── publishing ──────────────────────────────────────────────────────

    def _publish_stage(self, identifier, text):
        with self.connect(write=True) as connection:
            connection.execute(
                "UPDATE posts SET message=? WHERE id=? AND state='publishing'",
                (str(text)[:500], identifier),
            )

    def process_one(self):
        """Mark missed posts, then publish at most one due post. True if work was done."""
        current = now()
        missed = False
        candidate = None
        with self.connect(write=True) as connection:
            rows = connection.execute(
                "SELECT * FROM posts WHERE state='scheduled' AND due IS NOT NULL AND due < ?",
                (current - MISSED_GRACE,),
            ).fetchall()
            for row in rows:
                update(connection, dict(row), state="missed", message=MISSED_MESSAGE, progress=0)
                missed = True
            row = connection.execute(
                "SELECT * FROM posts WHERE state='scheduled' AND due IS NOT NULL AND due <= ? "
                "ORDER BY due LIMIT 1",
                (current,),
            ).fetchone()
            if row is not None:
                candidate = dict(row)

        if candidate is None:
            return missed

        with self._state_lock:
            if self._login_active or self._check_active:
                return missed
        if not self._browser_lock.acquire(blocking=False):
            return missed
        with self._state_lock:
            self._publish_active = True
        post = None
        try:
            with self.connect(write=True) as connection:
                row = connection.execute(
                    "SELECT * FROM posts WHERE id=? AND state='scheduled' AND due IS NOT NULL AND due <= ?",
                    (candidate["id"], now()),
                ).fetchone()
                if row is None:
                    return True  # it was cancelled or rescheduled while we waited
                post = update(connection, dict(row), state="publishing",
                              message="Opening TikTok in Chrome…", progress=0)

            try:
                result = self.poster.post(
                    self.videos / post["media"],
                    post["caption"],
                    privacy=post.get("privacy") or "everyone",
                    expected_account=post.get("account"),
                    on_status=lambda text: self._publish_stage(post["id"], text),
                )
            except NotConnected as error:
                message = str(error) or "TikTok is not signed in. Connect TikTok and retry."
                self._apply_session_result({"status": "not_connected", "account": None, "message": message})
                self.change(post, state="failed", message=message, progress=0)
            except WrongAccount as error:
                message = str(error)
                self._apply_session_result({"status": "connected", "account": error.account, "message": ""})
                self.change(post, state="failed", message=message, progress=0)
            except PostUncertain as error:
                self.change(post, state="review",
                            message=str(error) or REVIEW_MESSAGE, progress=0)
            except PostFailed as error:
                self.change(post, state="failed",
                            message=str(error) or "TikTok did not accept the post. Try again.", progress=0)
            except Exception:
                logging.exception("Posting %s to TikTok failed unexpectedly", post["id"])
                self.change(post, state="review", message=REVIEW_MESSAGE, progress=0)
            else:
                result = result or {}
                if result.get("account"):
                    self._apply_session_result({
                        "status": "connected", "account": result.get("account"), "message": "",
                    })
                self.change(
                    post,
                    state="published",
                    published_at=now(),
                    link=result.get("link") or None,
                    message=result.get("note") or "",
                    progress=100,
                )
            return True
        finally:
            with self._state_lock:
                self._publish_active = False
            self._browser_lock.release()

    # ── worker loop ─────────────────────────────────────────────────────

    def run(self):
        self.start_session_check()
        while True:
            self.wake.clear()
            try:
                self.process_one()
            except Exception:
                logging.exception("Could not check the queue")
            self.wake.wait(2)
