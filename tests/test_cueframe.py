"""CueFrame test-suite (TikTok-only, local posting).

Runs with the standard library only:

    python -m unittest discover -s tests -v

A fake TikTok poster (tests/fakes.py) stands in for Chrome automation. The
Flask tests exercise the real upload route, FFprobe/FFmpeg inspection and media
serving using tests/fixtures/sample.mp4.
"""

import io
import re
import shutil
import sqlite3
import sys
import tempfile
import time
import unittest
import uuid
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TESTS = Path(__file__).resolve().parent
for entry in (str(ROOT), str(TESTS)):
    if entry not in sys.path:
        sys.path.insert(0, entry)

from app import create_app
from fakes import FakePoster
from scheduler import (
    MISSED_GRACE,
    MISSED_MESSAGE,
    Problem,
    REVIEW_MESSAGE,
    STOPPED_MESSAGE,
    Scheduler,
    now,
)
from tiktok_poster import (
    NotConnected,
    PostFailed,
    PostUncertain,
    WrongAccount,
)

SAMPLE = TESTS / "fixtures" / "sample.mp4"
BASE_URL = "http://127.0.0.1:5271"
ACCOUNT = "creator"


def make_video(queue, name="clip.mp4"):
    """Put a copy of the sample clip in the queue's video folder."""
    queue.videos.mkdir(parents=True, exist_ok=True)
    target = queue.videos / name
    shutil.copyfile(SAMPLE, target)
    return {
        "media": target.name,
        "filename": name,
        "bytes": target.stat().st_size,
        "duration": 1.5,
        "poster": 0,
    }


def details(**overrides):
    """The fields app.post_details() hands to Scheduler.save()."""
    value = {"caption": "A caption", "privacy": "everyone", "due": now() + 3600}
    value.update(overrides)
    return value


def wait_until(predicate, timeout=8.0, interval=0.05):
    deadline = time.time() + timeout
    while time.time() < deadline:
        if predicate():
            return True
        time.sleep(interval)
    return bool(predicate())


# ─────────────────────────────────────────────────────────────────────────────
# Scheduler state machine
# ─────────────────────────────────────────────────────────────────────────────


class SchedulerTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.folder = Path(self.tmp.name)
        self.poster = FakePoster(profile_dir=self.folder / "browser-profile")
        self.queue = Scheduler(self.folder, poster=self.poster)
        self.queue.check_session_now()  # connected by default
        self.video = make_video(self.queue)

    def new_draft(self, identifier, **overrides):
        saved, previous = self.queue.save(identifier, 0, details(**overrides), self.video)
        self.assertIsNone(previous)
        return saved

    def enqueued(self, identifier="p1", **overrides):
        saved = self.new_draft(identifier, **overrides)
        return self.queue.enqueue(identifier, saved["revision"])

    def make_due(self, identifier, due):
        with self.queue.connect(write=True) as connection:
            connection.execute("UPDATE posts SET due=? WHERE id=?", (due, identifier))

    def make_review(self, identifier):
        self.enqueued(identifier)
        self.make_due(identifier, now() - 1)
        self.poster.post_error = PostUncertain("CueFrame lost track after clicking Post.")
        self.assertTrue(self.queue.process_one())
        self.poster.post_error = None
        post = self.queue.get(identifier)
        self.assertEqual(post["state"], "review")
        return post

    # -- TikTok session -----------------------------------------------------

    def test_session_check_maps_every_status(self):
        self.poster.check_results = [
            {"status": "connected", "account": ACCOUNT, "message": ""},
            {"status": "not_connected", "account": None, "message": ""},
            {"status": "error", "account": None, "message": "TikTok did not load."},
            {"status": "connected", "account": "another_creator", "message": ""},
            {"status": "connected", "account": "", "message": ""},
        ]
        self.poster.check_calls = 0

        view = self.queue.check_session_now()
        self.assertEqual(view["status"], "connected")
        self.assertEqual(view["account"], ACCOUNT)
        self.assertFalse(view["busy"])

        view = self.queue.check_session_now()
        self.assertEqual(view["status"], "not_connected")
        self.assertIn("not signed in", view["message"])

        view = self.queue.check_session_now()
        self.assertEqual(view["status"], "error")
        self.assertEqual(view["message"], "TikTok did not load.")

        # Any signed-in TikTok account is accepted and becomes the connected account.
        view = self.queue.check_session_now()
        self.assertEqual(view["status"], "connected")
        self.assertEqual(view["account"], "another_creator")

        # A connected answer without an account is not usable.
        view = self.queue.check_session_now()
        self.assertEqual(view["status"], "error")
        self.assertIn("did not report", view["message"])

    def test_background_check_login_and_reset(self):
        self.poster.check_results = [{"status": "connected", "account": ACCOUNT, "message": ""}]
        self.poster.check_calls = 0
        view = self.queue.start_session_check()
        self.assertEqual(view["status"], "checking")
        self.assertTrue(wait_until(lambda: not self.queue.session_view()["busy"]))
        self.assertEqual(self.queue.session_view()["status"], "connected")
        self.assertEqual(self.queue.session_view()["account"], ACCOUNT)

        # Signing in to a different TikTok account connects that account.
        self.poster.login_result = {"status": "connected", "account": "new_creator", "message": ""}
        self.poster.login_statuses = []
        self.poster.login_calls = 0
        view = self.queue.start_login()
        self.assertEqual(view["status"], "logging_in")
        self.assertTrue(wait_until(lambda: not self.queue.session_view()["busy"]))
        signed_in = self.queue.session_view()
        self.assertEqual(signed_in["status"], "connected")
        self.assertEqual(signed_in["account"], "new_creator")
        self.assertEqual(self.poster.login_calls, 1)

        # Reset deletes the local Chrome profile and forgets the session.
        profile = self.folder / "browser-profile"
        profile.mkdir(parents=True, exist_ok=True)
        (profile / "marker").write_text("x", encoding="utf-8")
        view = self.queue.reset_tiktok()
        self.assertEqual(view["status"], "not_connected")
        self.assertFalse(profile.exists())

    # -- drafts -------------------------------------------------------------

    def test_save_requires_video_and_enforces_revision(self):
        with self.assertRaises(Problem) as caught:
            self.queue.save("p1", 0, details(), None)
        self.assertIn("Choose a video", str(caught.exception))

        saved, previous = self.queue.save("p1", 0, details(caption="first", privacy="friends"), self.video)
        self.assertIsNone(previous)
        self.assertEqual(saved["state"], "draft")
        self.assertEqual(saved["revision"], 1)
        self.assertEqual(saved["media"], self.video["media"])
        self.assertEqual(saved["privacy"], "friends")

        with self.assertRaises(Problem) as caught:
            self.queue.save("p1", 0, details(caption="again"), self.video)
        self.assertEqual(caught.exception.status, 409)
        self.assertIn("already saved", str(caught.exception))

        with self.assertRaises(Problem) as caught:
            self.queue.save("p1", 99, details(caption="stale"), None)
        self.assertEqual(caught.exception.status, 409)
        self.assertIn("This post changed", str(caught.exception))

        again, previous = self.queue.save("p1", saved["revision"], details(caption="second"), None)
        self.assertIsNone(previous)
        self.assertEqual(again["caption"], "second")
        self.assertEqual(again["privacy"], "everyone")
        self.assertEqual(again["revision"], saved["revision"] + 1)

    def test_replacing_video_returns_the_old_media(self):
        saved = self.new_draft("p1")
        replacement = make_video(self.queue, name="clip2.mp4")
        changed, previous = self.queue.save("p1", saved["revision"], details(), replacement)
        self.assertEqual(changed["media"], "clip2.mp4")
        self.assertEqual(previous, "clip.mp4")
        self.assertEqual(changed["filename"], "clip2.mp4")

    # -- scheduling rules ---------------------------------------------------

    def test_enqueue_requires_connection_and_a_future_time(self):
        saved = self.new_draft("p1")

        self.poster.check_results = [{"status": "not_connected", "account": None, "message": ""}]
        self.poster.check_calls = 0
        self.queue.check_session_now()
        with self.assertRaises(Problem) as caught:
            self.queue.enqueue("p1", saved["revision"])
        self.assertEqual(caught.exception.status, 409)
        self.assertIn("Connect TikTok", str(caught.exception))

        self.poster.check_results = [{"status": "connected", "account": ACCOUNT, "message": ""}]
        self.poster.check_calls = 0
        self.queue.check_session_now()

        late = self.new_draft("p2", due=now() - 5)
        with self.assertRaises(Problem) as caught:
            self.queue.enqueue("p2", late["revision"])
        self.assertIn("two minutes", str(caught.exception))

        queued = self.queue.enqueue("p1", saved["revision"])
        self.assertEqual(queued["state"], "scheduled")
        self.assertEqual(queued["revision"], saved["revision"] + 1)
        self.assertEqual(queued["account"], ACCOUNT)
        self.assertEqual(self.queue.snapshot()["tiktok"]["status"], "connected")

        with self.assertRaises(Problem) as caught:
            self.queue.enqueue("p1", saved["revision"])
        self.assertEqual(caught.exception.status, 409)

    def test_missing_media_blocks_scheduling(self):
        saved = self.new_draft("p1")
        (self.queue.videos / saved["media"]).unlink()
        with self.assertRaises(Problem) as caught:
            self.queue.enqueue("p1", saved["revision"])
        self.assertIn("saved video is missing", str(caught.exception))

    # -- the main pipeline --------------------------------------------------

    def test_due_post_is_published_with_link_and_post_details(self):
        saved = self.new_draft("p1", caption="Hello TikTok", privacy="friends")
        self.queue.enqueue("p1", saved["revision"])
        self.make_due("p1", now() - 1)

        self.assertTrue(self.queue.process_one())
        post = self.queue.get("p1")
        self.assertEqual(post["state"], "published")
        self.assertEqual(post["link"], self.poster.post_result["link"])
        self.assertIsNotNone(post["published_at"])
        self.assertEqual(post["progress"], 100)
        self.assertEqual(post["message"], "")

        self.assertEqual(len(self.poster.post_calls), 1)
        call = self.poster.post_calls[0]
        self.assertEqual(call["video"], self.queue.videos / self.video["media"])
        self.assertEqual(call["caption"], "Hello TikTok")
        self.assertEqual(call["privacy"], "friends")
        self.assertEqual(post["account"], ACCOUNT)
        self.assertEqual(call["expected_account"], ACCOUNT)
        self.assertTrue(self.queue.videos.joinpath(self.video["media"]).is_file())

        self.assertFalse(self.queue.process_one())

    def test_publishing_state_is_visible_and_uncertain_outcome_needs_review(self):
        saved = self.new_draft("p1")
        self.queue.enqueue("p1", saved["revision"])
        self.make_due("p1", now() - 1)

        seen = {}

        def hook():
            with self.queue.connect() as connection:
                row = connection.execute(
                    "SELECT state, message FROM posts WHERE id='p1'"
                ).fetchone()
                seen.update(dict(row))

        self.poster.post_hook = hook
        self.poster.post_error = PostUncertain("CueFrame lost track after clicking Post.")
        self.assertTrue(self.queue.process_one())

        self.assertEqual(seen["state"], "publishing")
        self.assertEqual(seen["message"], "Posting to TikTok…")
        post = self.queue.get("p1")
        self.assertEqual(post["state"], "review")
        self.assertEqual(post["message"], "CueFrame lost track after clicking Post.")
        self.assertIsNone(post["link"])

    def test_not_connected_and_wrong_account_at_post_time_mark_failed(self):
        # Session expired between scheduling and posting.
        saved = self.new_draft("p1")
        self.queue.enqueue("p1", saved["revision"])
        self.make_due("p1", now() - 1)
        self.poster.post_error = NotConnected(
            "TikTok is not signed in. Connect TikTok in CueFrame and try again."
        )
        self.assertTrue(self.queue.process_one())
        post = self.queue.get("p1")
        self.assertEqual(post["state"], "failed")
        self.assertIn("not signed in", post["message"])
        self.assertEqual(self.queue.session_view()["status"], "not_connected")

        # Reconnect, edit the failed post (which resets it to draft) and retry.
        self.poster.check_results = [{"status": "connected", "account": ACCOUNT, "message": ""}]
        self.poster.check_calls = 0
        self.queue.check_session_now()
        self.poster.post_error = None
        draft, _ = self.queue.save("p1", post["revision"], details(due=now() + 600), None)
        self.assertEqual(draft["state"], "draft")
        self.queue.enqueue("p1", draft["revision"])
        self.make_due("p1", now() - 1)
        self.assertTrue(self.queue.process_one())
        self.assertEqual(self.queue.get("p1")["state"], "published")

        # If TikTok is now signed in as another account, the queued post is not
        # sent and the session reports the account that is actually signed in.
        saved = self.new_draft("p2")
        self.queue.enqueue("p2", saved["revision"])
        self.make_due("p2", now() - 1)
        self.poster.post_error = WrongAccount("someone", ACCOUNT)
        self.assertTrue(self.queue.process_one())
        failed = self.queue.get("p2")
        self.assertEqual(failed["state"], "failed")
        self.assertIn("@someone", failed["message"])
        session = self.queue.session_view()
        self.assertEqual(session["status"], "connected")
        self.assertEqual(session["account"], "someone")

    def test_definite_failure_and_unexpected_error(self):
        saved = self.new_draft("p1")
        self.queue.enqueue("p1", saved["revision"])
        self.make_due("p1", now() - 1)
        self.poster.post_error = PostFailed("TikTok reported that the post failed.")
        self.assertTrue(self.queue.process_one())
        self.assertEqual(self.queue.get("p1")["state"], "failed")
        self.assertEqual(self.queue.get("p1")["message"], "TikTok reported that the post failed.")

        saved = self.new_draft("p2")
        self.queue.enqueue("p2", saved["revision"])
        self.make_due("p2", now() - 1)
        self.poster.post_error = RuntimeError("boom")
        self.assertTrue(self.queue.process_one())
        post = self.queue.get("p2")
        self.assertEqual(post["state"], "review")
        self.assertEqual(post["message"], REVIEW_MESSAGE)

    def test_missed_when_the_time_has_passed_beyond_grace(self):
        saved = self.new_draft("p1")
        self.queue.enqueue("p1", saved["revision"])
        self.make_due("p1", now() - MISSED_GRACE - 5)
        self.assertTrue(self.queue.process_one())
        post = self.queue.get("p1")
        self.assertEqual(post["state"], "missed")
        self.assertEqual(post["message"], MISSED_MESSAGE)
        self.assertEqual(self.poster.post_calls, [])

        # Just a little late is still posted.
        saved = self.new_draft("p2")
        self.queue.enqueue("p2", saved["revision"])
        self.make_due("p2", now() - 10)
        self.assertTrue(self.queue.process_one())
        self.assertEqual(self.queue.get("p2")["state"], "published")
        self.assertEqual(len(self.poster.post_calls), 1)

    def test_missed_and_failed_posts_are_editable_again(self):
        saved = self.new_draft("p1")
        self.queue.enqueue("p1", saved["revision"])
        self.make_due("p1", now() - MISSED_GRACE - 5)
        self.queue.process_one()
        missed = self.queue.get("p1")
        self.assertEqual(missed["state"], "missed")
        fixed, _ = self.queue.save("p1", missed["revision"], details(due=now() + 3600), None)
        self.assertEqual(fixed["state"], "draft")
        self.assertEqual(fixed["message"], "")

    # -- queue actions ------------------------------------------------------

    def test_cancel_returns_a_scheduled_post_to_drafts(self):
        saved = self.new_draft("p1")
        queued = self.queue.enqueue("p1", saved["revision"])
        result = self.queue.cancel("p1", queued["revision"])
        self.assertEqual(result["state"], "draft")
        self.assertEqual(result["message"], "")
        self.assertEqual(result["progress"], 0)
        self.assertEqual(result["revision"], queued["revision"] + 1)
        self.assertEqual(self.poster.post_calls, [])

        with self.assertRaises(Problem) as caught:
            self.queue.cancel("p1", queued["revision"])
        self.assertEqual(caught.exception.status, 409)
        with self.assertRaises(Problem) as caught:
            self.queue.cancel("p1", result["revision"])
        self.assertIn("Only a scheduled post", str(caught.exception))

    def test_review_reopen_mark_posted_and_remove(self):
        review = self.make_review("p1")
        self.assertIsNone(review["link"])

        with self.assertRaises(Problem) as caught:
            self.queue.reopen("p1", review["revision"], False)
        self.assertEqual(caught.exception.status, 409)
        self.assertIn("checked TikTok", str(caught.exception))
        self.assertEqual(self.queue.get("p1")["state"], "review")

        reopened = self.queue.reopen("p1", review["revision"], True)
        self.assertEqual(reopened["state"], "draft")
        self.assertEqual(reopened["message"], "")
        self.assertEqual(reopened["revision"], review["revision"] + 1)

        # Wrong revision is refused.
        second = self.make_review("p2")
        with self.assertRaises(Problem) as caught:
            self.queue.mark_posted("p2", second["revision"] - 1)
        self.assertEqual(caught.exception.status, 409)
        posted = self.queue.mark_posted("p2", second["revision"])
        self.assertEqual(posted["state"], "published")
        self.assertIsNotNone(posted["published_at"])
        self.assertIsNone(posted["link"])

        third = self.make_review("p3")
        posted_third = self.queue.mark_posted("p3", third["revision"])
        self.assertEqual(posted_third["state"], "published")
        with self.assertRaises(Problem) as caught:
            self.queue.mark_posted("p3", posted_third["revision"])
        self.assertIn("needs review", str(caught.exception))

    def test_remove_rules_and_review_confirmation(self):
        saved = self.new_draft("p1")
        queued = self.queue.enqueue("p1", saved["revision"])
        with self.assertRaises(Problem) as caught:
            self.queue.remove("p1", queued["revision"], False)
        self.assertIn("Cancel the schedule first", str(caught.exception))
        cancelled = self.queue.cancel("p1", queued["revision"])
        with self.assertRaises(Problem) as caught:
            self.queue.remove("p1", cancelled["revision"] - 1, False)
        self.assertEqual(caught.exception.status, 409)
        removed = self.queue.remove("p1", cancelled["revision"], False)
        self.assertEqual(removed, self.video["media"])
        with self.assertRaises(Problem):
            self.queue.get("p1")

        review = self.make_review("p2")
        with self.assertRaises(Problem) as caught:
            self.queue.remove("p2", review["revision"], False)
        self.assertEqual(caught.exception.status, 409)
        self.assertIn("Check TikTok first", str(caught.exception))
        media = self.queue.remove("p2", review["revision"], True)
        self.assertEqual(media, self.video["media"])

        # Published entries can be removed (the TikTok post itself is untouched).
        saved = self.new_draft("p3")
        self.queue.enqueue("p3", saved["revision"])
        self.make_due("p3", now() - 1)
        self.queue.process_one()
        published = self.queue.get("p3")
        self.assertEqual(published["state"], "published")
        self.assertEqual(self.queue.remove("p3", published["revision"], False), self.video["media"])

    # -- recovery / migration ------------------------------------------------

    def test_interrupted_publishing_becomes_review_on_startup(self):
        self.enqueued("p1")
        with self.queue.connect(write=True) as connection:
            connection.execute("UPDATE posts SET state='publishing', message='Posting to TikTok…' WHERE id='p1'")
        restarted = Scheduler(self.folder, poster=FakePoster(profile_dir=self.folder / "browser-profile"))
        post = restarted.get("p1")
        self.assertEqual(post["state"], "review")
        self.assertEqual(post["message"], STOPPED_MESSAGE)
        self.assertEqual(post["progress"], 0)

    def test_legacy_buffer_database_is_moved_aside(self):
        legacy = self.folder / "legacy"
        legacy.mkdir()
        database = legacy / "queue.sqlite3"
        connection = sqlite3.connect(database)
        connection.execute("CREATE TABLE account (id INTEGER PRIMARY KEY, secret BLOB, channels TEXT)")
        connection.execute("CREATE TABLE posts (id TEXT, service TEXT, channel_id TEXT)")
        connection.commit()
        connection.close()

        restarted = Scheduler(legacy, poster=FakePoster(profile_dir=legacy / "browser-profile"))
        self.assertTrue((legacy / "queue.sqlite3.buffer-backup").exists())
        self.assertEqual(restarted.snapshot()["posts"], [])
        with restarted.connect() as connection:
            columns = {row[1] for row in connection.execute("PRAGMA table_info(posts)")}
        self.assertIn("privacy", columns)
        self.assertNotIn("service", columns)
        self.assertNotIn("channel_id", columns)


# ─────────────────────────────────────────────────────────────────────────────
# HTTP layer
# ─────────────────────────────────────────────────────────────────────────────


class WebTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.folder = Path(self.tmp.name)
        self.poster = FakePoster(profile_dir=self.folder / "browser-profile")
        self.queue = Scheduler(self.folder, poster=self.poster)
        self.queue.check_session_now()  # connected by default
        self.app = create_app(self.queue)
        self.app.testing = True
        self.client = self.app.test_client()

        page = self.client.get("/", base_url=BASE_URL)
        self.assertEqual(page.status_code, 200)
        self.page_html = page.get_data(as_text=True)
        match = re.search(r'data-session-key="([^"]+)"', self.page_html)
        self.assertIsNotNone(match)
        self.key = match.group(1)
        self.headers = {"X-CueFrame": self.key, "Origin": BASE_URL}
        page.close()

    # -- helpers ------------------------------------------------------------

    def snapshot(self):
        response = self.client.get("/api/queue", base_url=BASE_URL, headers=self.headers)
        self.assertEqual(response.status_code, 200)
        return response.get_json()

    def post_json(self, path, payload):
        return self.client.post(path, json=payload, base_url=BASE_URL, headers=self.headers)

    def upload_post(self, identifier, revision=0, *, video=True, filename="clip.mp4", raw=None, **fields):
        data = {
            "revision": str(revision),
            "caption": "Hello from CueFrame",
            "privacy": "everyone",
            "due": str(now() + 3600),
        }
        data.update({key: str(value) for key, value in fields.items()})
        if video:
            data["video"] = (io.BytesIO(SAMPLE.read_bytes() if raw is None else raw), filename)
        return self.client.post(
            f"/api/posts/{identifier}", data=data, base_url=BASE_URL,
            headers=self.headers, content_type="multipart/form-data",
        )

    def make_due(self, identifier, due):
        with self.queue.connect(write=True) as connection:
            connection.execute("UPDATE posts SET due=? WHERE id=?", (due, identifier))

    # -- the shell ----------------------------------------------------------

    def test_index_security_headers_and_request_boundaries(self):
        self.assertIn("CueFrame", self.page_html)
        self.assertNotIn("data-handle=", self.page_html)
        self.assertNotIn("@{{ handle }}", self.page_html)
        self.assertIn("Connect TikTok", self.page_html)
        self.assertIn("/static/app.js", self.page_html)
        self.assertIn("/static/style.css", self.page_html)
        self.assertNotIn("buffer", self.page_html.lower())
        self.assertNotIn("data-categories=", self.page_html)

        page = self.client.get("/", base_url=BASE_URL)
        csp = page.headers["Content-Security-Policy"]
        self.assertIn("default-src 'self'", csp)
        self.assertIn("frame-ancestors 'none'", csp)
        self.assertIn("object-src 'none'", csp)
        self.assertEqual(page.headers["X-Content-Type-Options"], "nosniff")
        self.assertEqual(page.headers["Cache-Control"], "no-store")
        page.close()

        self.assertEqual(self.client.get("/api/queue", base_url=BASE_URL).status_code, 403)
        self.assertEqual(
            self.client.get("/api/queue", base_url=BASE_URL, headers={"X-CueFrame": "wrong"}).status_code,
            403,
        )
        self.assertEqual(self.client.get("/api/queue", base_url=BASE_URL, headers=self.headers).status_code, 200)

        cross_origin = {"X-CueFrame": self.key, "Origin": "https://evil.example"}
        self.assertEqual(
            self.client.get("/api/queue", base_url=BASE_URL, headers=cross_origin).status_code, 403
        )
        self.assertEqual(self.client.get("/", base_url="http://localhost:5271").status_code, 403)

        asset = self.client.get("/static/app.js", base_url=BASE_URL)
        self.assertEqual(asset.status_code, 200)
        self.assertIn("Content-Security-Policy", asset.headers)
        self.assertEqual(asset.headers["X-Content-Type-Options"], "nosniff")
        asset.close()

    # -- TikTok session routes ---------------------------------------------

    def test_tiktok_check_login_and_reset_routes(self):
        self.poster.check_results = [{"status": "connected", "account": ACCOUNT, "message": ""}]
        self.poster.check_calls = 0
        response = self.post_json("/api/tiktok/check", {})
        self.assertEqual(response.status_code, 200)
        self.assertIn("tiktok", response.get_json())
        self.assertTrue(wait_until(
            lambda: self.queue.session_view()["status"] == "connected" and not self.queue.session_view()["busy"]
        ))
        tiktok = self.snapshot()["tiktok"]
        self.assertEqual(tiktok["status"], "connected")
        self.assertEqual(tiktok["account"], ACCOUNT)

        self.poster.check_results = [{"status": "not_connected", "account": None, "message": ""}]
        self.poster.check_calls = 0
        response = self.post_json("/api/tiktok/check", {})
        self.assertEqual(response.status_code, 200)
        self.assertTrue(wait_until(
            lambda: self.queue.session_view()["status"] == "not_connected" and not self.queue.session_view()["busy"]
        ))
        signed_out = self.snapshot()["tiktok"]
        self.assertIsNone(signed_out["account"])
        self.assertIn("not signed in", signed_out["message"])

        self.poster.login_result = {"status": "connected", "account": "new_creator", "message": ""}
        self.poster.login_statuses = []
        response = self.post_json("/api/tiktok/login", {})
        self.assertEqual(response.status_code, 202)
        self.assertEqual(response.get_json()["tiktok"]["status"], "logging_in")
        self.assertTrue(wait_until(
            lambda: self.queue.session_view()["status"] == "connected" and not self.queue.session_view()["busy"]
        ))
        self.assertEqual(self.poster.login_calls, 1)
        self.assertEqual(self.snapshot()["tiktok"]["account"], "new_creator")

        profile = self.folder / "browser-profile"
        profile.mkdir(parents=True, exist_ok=True)
        (profile / "marker").write_text("x", encoding="utf-8")
        response = self.post_json("/api/tiktok/reset", {})
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.get_json()["tiktok"]["status"], "not_connected")
        self.assertFalse(profile.exists())

    # -- the full journey ---------------------------------------------------

    def test_full_lifecycle_from_upload_to_posted(self):
        pid = str(uuid.uuid4())
        response = self.upload_post(pid, caption="Launch day clip", privacy="friends")
        self.assertEqual(response.status_code, 200, response.get_data(as_text=True))
        post = response.get_json()
        self.assertEqual(post["state"], "draft")
        self.assertEqual(post["revision"], 1)
        self.assertEqual(post["filename"], "clip.mp4")
        self.assertEqual(post["privacy"], "friends")
        self.assertEqual(post["bytes"], SAMPLE.stat().st_size)
        self.assertAlmostEqual(post["duration"], 1.5, places=1)
        self.assertEqual(post["poster"], 1)

        media = self.client.get(f"/media/{pid}/video", base_url=BASE_URL)
        self.assertEqual(media.status_code, 200)
        self.assertEqual(media.get_data(), SAMPLE.read_bytes())
        media.close()
        poster = self.client.get(f"/media/{pid}/poster", base_url=BASE_URL)
        self.assertEqual(poster.status_code, 200)
        self.assertEqual(poster.mimetype, "image/jpeg")
        poster.close()
        self.assertEqual(self.client.get(f"/media/{pid}/unknown", base_url=BASE_URL).status_code, 404)
        self.assertEqual(len(list(self.queue.videos.iterdir())), 2)

        response = self.post_json(f"/api/posts/{pid}/schedule", {"revision": post["revision"]})
        self.assertEqual(response.status_code, 202, response.get_data(as_text=True))
        queued = response.get_json()
        self.assertEqual(queued["state"], "scheduled")
        self.assertEqual(queued["revision"], post["revision"] + 1)

        self.make_due(pid, now() - 1)
        self.assertTrue(self.queue.process_one())
        posted = next(item for item in self.snapshot()["posts"] if item["id"] == pid)
        self.assertEqual(posted["state"], "published")
        self.assertEqual(posted["link"], self.poster.post_result["link"])
        self.assertIsNotNone(posted["published_at"])
        self.assertEqual(self.poster.post_calls[0]["caption"], "Launch day clip")
        self.assertEqual(self.poster.post_calls[0]["privacy"], "friends")
        self.assertEqual(self.poster.post_calls[0]["video"], self.queue.videos / posted["media"])

        response = self.client.delete(
            f"/api/posts/{pid}", json={"revision": posted["revision"], "reviewed": False},
            base_url=BASE_URL, headers=self.headers,
        )
        self.assertEqual(response.status_code, 204)
        self.assertEqual(self.snapshot()["posts"], [])
        self.assertEqual(list(self.queue.videos.iterdir()), [])

    def test_replacing_a_video_cleans_up_the_old_files(self):
        pid = str(uuid.uuid4())
        first = self.upload_post(pid, caption="v1").get_json()
        old_media = first["media"]
        self.assertTrue((self.queue.videos / old_media).exists())
        self.assertTrue((self.queue.videos / (old_media + ".jpg")).exists())

        response = self.upload_post(
            pid, revision=first["revision"], video=True, filename="replacement.mp4",
            caption="v2", raw=SAMPLE.read_bytes(),
        )
        self.assertEqual(response.status_code, 200, response.get_data(as_text=True))
        second = response.get_json()
        self.assertEqual(second["filename"], "replacement.mp4")
        self.assertNotEqual(second["media"], old_media)
        self.assertFalse((self.queue.videos / old_media).exists())
        self.assertFalse((self.queue.videos / (old_media + ".jpg")).exists())
        self.assertEqual(
            sorted(path.name for path in self.queue.videos.iterdir()),
            sorted([second["media"], second["media"] + ".jpg"]),
        )

    # -- validation ---------------------------------------------------------

    def test_upload_rejections_leave_the_queue_and_folder_clean(self):
        pid = str(uuid.uuid4())

        response = self.upload_post(pid, filename="notes.txt")
        self.assertEqual(response.status_code, 400)
        self.assertIn("MP4", response.get_json()["error"])

        response = self.upload_post(pid, filename="fake.mp4", raw=b"this is definitely not a video")
        self.assertEqual(response.status_code, 400)
        self.assertIn("Cannot read this video", response.get_json()["error"])

        response = self.upload_post(pid, filename="empty.mp4", raw=b"")
        self.assertEqual(response.status_code, 400)

        response = self.upload_post(pid, caption="x" * 4001)
        self.assertEqual(response.status_code, 400)
        self.assertIn("Shorten the caption", response.get_json()["error"])

        response = self.upload_post(pid, privacy="public")
        self.assertEqual(response.status_code, 400)
        self.assertIn("privacy", response.get_json()["error"])

        response = self.upload_post(pid, due="not-a-date")
        self.assertEqual(response.status_code, 400)
        self.assertIn("date and time", response.get_json()["error"])

        self.assertEqual(self.snapshot()["posts"], [])
        self.assertEqual(list(self.queue.videos.iterdir()), [])

    def test_saving_requires_video_and_checks_revisions(self):
        pid = str(uuid.uuid4())
        response = self.upload_post(pid, video=False)
        self.assertEqual(response.status_code, 400)
        self.assertIn("Choose a video first", response.get_json()["error"])

        first = self.upload_post(pid, caption="v1").get_json()

        response = self.upload_post(pid, revision=0, video=False, caption="stale")
        self.assertEqual(response.status_code, 400)
        self.assertIn("Choose a video first", response.get_json()["error"])

        response = self.upload_post(pid, revision=0, caption="stale")
        self.assertEqual(response.status_code, 409)
        self.assertIn("already saved", response.get_json()["error"])

        response = self.upload_post(pid, revision=99, video=False, caption="stale")
        self.assertEqual(response.status_code, 409)
        self.assertIn("This post changed", response.get_json()["error"])

        response = self.upload_post(pid, revision=first["revision"], video=False, caption="v2")
        self.assertEqual(response.status_code, 200)
        second = response.get_json()
        self.assertEqual(second["caption"], "v2")
        self.assertEqual(second["revision"], first["revision"] + 1)

        response = self.post_json(f"/api/posts/{pid}/schedule", {"revision": first["revision"]})
        self.assertEqual(response.status_code, 409)
        self.assertEqual(self.snapshot()["posts"][0]["state"], "draft")

    def test_scheduling_is_blocked_when_tiktok_is_not_connected(self):
        pid = str(uuid.uuid4())
        post = self.upload_post(pid).get_json()

        self.poster.check_results = [{"status": "not_connected", "account": None, "message": ""}]
        self.poster.check_calls = 0
        self.queue.check_session_now()

        response = self.post_json(f"/api/posts/{pid}/schedule", {"revision": post["revision"]})
        self.assertEqual(response.status_code, 409)
        self.assertIn("Connect TikTok", response.get_json()["error"])
        self.assertEqual(self.snapshot()["posts"][0]["state"], "draft")
        self.assertEqual(self.snapshot()["tiktok"]["status"], "not_connected")

    # -- actions over HTTP ---------------------------------------------------

    def test_review_actions_over_http(self):
        pid = str(uuid.uuid4())
        post = self.upload_post(pid).get_json()
        self.post_json(f"/api/posts/{pid}/schedule", {"revision": post["revision"]})
        self.make_due(pid, now() - 1)
        self.poster.post_error = PostUncertain("Unclear TikTok result.")
        self.assertTrue(self.queue.process_one())
        self.poster.post_error = None
        reviewed = self.snapshot()["posts"][0]
        self.assertEqual(reviewed["state"], "review")

        response = self.post_json(f"/api/posts/{pid}/cancel", {"revision": reviewed["revision"]})
        self.assertEqual(response.status_code, 409)

        response = self.client.delete(
            f"/api/posts/{pid}", json={"revision": reviewed["revision"], "reviewed": False},
            base_url=BASE_URL, headers=self.headers,
        )
        self.assertEqual(response.status_code, 409)

        response = self.post_json(
            f"/api/posts/{pid}/reopen", {"revision": reviewed["revision"], "checked": False}
        )
        self.assertEqual(response.status_code, 409)
        self.assertIn("checked TikTok", response.get_json()["error"])

        response = self.post_json(
            f"/api/posts/{pid}/reopen", {"revision": reviewed["revision"], "checked": True}
        )
        self.assertEqual(response.status_code, 200, response.get_data(as_text=True))
        reopened = response.get_json()
        self.assertEqual(reopened["state"], "draft")
        self.assertEqual(reopened["message"], "")

        # A second review resolved by "Mark as posted".
        pid2 = str(uuid.uuid4())
        post2 = self.upload_post(pid2).get_json()
        self.post_json(f"/api/posts/{pid2}/schedule", {"revision": post2["revision"]})
        self.make_due(pid2, now() - 1)
        self.poster.post_error = PostUncertain("Unclear TikTok result.")
        self.assertTrue(self.queue.process_one())
        self.poster.post_error = None
        reviewed2 = next(item for item in self.snapshot()["posts"] if item["id"] == pid2)
        self.assertEqual(reviewed2["state"], "review")

        response = self.post_json(
            f"/api/posts/{pid2}/mark-posted", {"revision": reviewed2["revision"] - 1}
        )
        self.assertEqual(response.status_code, 409)

        response = self.post_json(
            f"/api/posts/{pid2}/mark-posted", {"revision": reviewed2["revision"]}
        )
        self.assertEqual(response.status_code, 200, response.get_data(as_text=True))
        marked = response.get_json()
        self.assertEqual(marked["state"], "published")
        self.assertIsNotNone(marked["published_at"])

    def test_cancel_route_returns_a_scheduled_post_to_drafts(self):
        pid = str(uuid.uuid4())
        post = self.upload_post(pid).get_json()
        response = self.post_json(f"/api/posts/{pid}/schedule", {"revision": post["revision"]})
        self.assertEqual(response.status_code, 202)
        scheduled = response.get_json()

        response = self.post_json(f"/api/posts/{pid}/cancel", {"revision": scheduled["revision"]})
        self.assertEqual(response.status_code, 200, response.get_data(as_text=True))
        back = response.get_json()
        self.assertEqual(back["state"], "draft")
        self.assertEqual(self.poster.post_calls, [])

        response = self.post_json(f"/api/posts/{pid}/cancel", {"revision": back["revision"]})
        self.assertEqual(response.status_code, 409)


if __name__ == "__main__":
    unittest.main()
