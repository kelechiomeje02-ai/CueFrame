"""Tests for the hosted CueFrame Cloud app (Buffer-backed, no video storage)."""
import io
import json
import os
import shutil
import tempfile
import time
import unittest
from pathlib import Path
from unittest.mock import Mock, patch

from cloud import buffer_api
from cloud.app import create_app


class CloudAppTests(unittest.TestCase):
    def setUp(self):
        self.data_dir = tempfile.mkdtemp(prefix="cueframe-cloud-test-")
        self.app = create_app({
            "DATA_DIR": self.data_dir,
            "SECRET_KEY": "test-secret-key-for-cueframe-cloud",
            "COOKIE_SECURE": False,
            "MAX_VIDEO_MB": 1,
            "TESTING": True,
            "RATE_LIMIT_ENABLED": False,
        })
        self.client = self.app.test_client()
        self.csrf = ""
        self.uploaded = []
        self.created = []
        self.remote = {}
        self.gone = []
        self.discovered = []
        self.deleted = []

        def discover(token):
            self.discovered.append(token)
            if token != "buffer-good-key":
                raise buffer_api.BufferError("Buffer rejected the API key. Check it, or create a new key in Buffer.")
            return [{
                "id": "chan-1", "name": "creator", "displayName": "Creator",
                "organizationId": "org-1", "workspace": "My workspace", "issue": "",
            }]

        def upload(path, filename, token, org):
            self.uploaded.append({"path": path, "filename": filename, "token": token, "org": org,
                                  "exists": os.path.exists(path), "size": os.path.getsize(path)})
            return "asset-1"

        def create(token, channel_id, caption, due_ms, asset_id):
            self.created.append({"token": token, "channel_id": channel_id, "caption": caption,
                                 "due_ms": due_ms, "asset_id": asset_id})
            return {"id": "post-1", "status": "scheduled", "channelId": channel_id, "dueAt": str(due_ms)}

        def get(token, post_id):
            action = self.remote.pop("action", "return") if isinstance(self.remote, dict) else "return"
            if action == "not_found":
                raise buffer_api.BufferNotFound("Buffer no longer lists this post.")
            if action == "error":
                raise buffer_api.BufferUncertain("Buffer did not respond.")
            return self.remote.get("post", {"id": post_id, "status": "scheduled"})

        def delete(token, post_id):
            self.deleted.append(post_id)
            action = self.remote.pop("delete", "ok") if isinstance(self.remote, dict) else "ok"
            if action == "not_found":
                raise buffer_api.BufferNotFound("gone")
            if action == "error":
                raise buffer_api.BufferError("Buffer did not confirm the cancellation.")

        self.patches = [
            patch.object(buffer_api, "discover_channels", side_effect=discover),
            patch.object(buffer_api, "upload_video", side_effect=upload),
            patch.object(buffer_api, "create_post", side_effect=create),
            patch.object(buffer_api, "get_post", side_effect=get),
            patch.object(buffer_api, "delete_post", side_effect=delete),
        ]
        for p in self.patches:
            p.start()

    def tearDown(self):
        for p in self.patches:
            p.stop()
        shutil.rmtree(self.data_dir, ignore_errors=True)

    # ── helpers ─────────────────────────────────────────────────────────
    def signup(self):
        response = self.client.post("/api/register", json={"email": "creator@example.com", "password": "correct horse battery"})
        self.assertEqual(200, response.status_code, response.get_json())
        data = response.get_json()
        self.csrf = data["csrf"]
        return data

    def connect(self):
        response = self.client.post("/api/buffer/connect",
                                    json={"apiKey": "buffer-good-key", "channelId": "chan-1"},
                                    headers={"X-CSRF-Token": self.csrf})
        self.assertEqual(200, response.status_code, response.get_json())

    def post_video(self, *, caption="Morning coffee #fyp", due_ms=None, filename="clip.mp4", data=b"fake-mp4-bytes"):
        if due_ms is None:
            due_ms = int(time.time() * 1000) + 600_000
        payload = {"video": (io.BytesIO(data), filename), "caption": caption, "due_at": str(due_ms)}
        return self.client.post("/api/posts", data=payload, content_type="multipart/form-data",
                                headers={"X-CSRF-Token": self.csrf})

    # ── tests ───────────────────────────────────────────────────────────
    def test_health_and_ui_are_served(self):
        self.assertEqual(200, self.client.get("/healthz").status_code)
        response = self.client.get("/")
        self.assertEqual(200, response.status_code)
        html = response.get_data(as_text=True)
        self.assertIn("CueFrame Cloud", html)
        self.assertIn("composer-form", html)
        self.assertIn("buffer-form", html)
        self.assertIn("Sign in", html)
        self.assertIn("default-src 'self'", response.headers.get("Content-Security-Policy", ""))
        self.assertNotIn("http://", html)
        js = self.client.get("/static/app.js").get_data(as_text=True)
        self.assertIn("X-CSRF-Token", js)
        self.assertIn("/api/posts", js)
        self.assertIn("Uploading your video", js)

    def test_register_login_logout_and_csrf(self):
        data = self.signup()
        self.assertEqual("creator@example.com", data["user"]["email"])
        self.assertFalse(data["buffer"]["connected"])
        self.assertNotIn("buffer-good-key", json.dumps(data))
        me = self.client.get("/api/me")
        self.assertEqual(200, me.status_code)
        self.assertEqual(data["csrf"], me.get_json()["csrf"])
        self.assertEqual(409, self.client.post("/api/register", json={"email": "creator@example.com", "password": "another good password"}).status_code)
        self.assertEqual(400, self.client.post("/api/register", json={"email": "bad", "password": "another good password"}).status_code)
        # CSRF required for mutations.
        self.assertEqual(403, self.client.post("/api/posts/refresh-all").status_code)
        # No Buffer connection yet.
        self.assertEqual(400, self.client.post("/api/posts", headers={"X-CSRF-Token": self.csrf}).status_code)
        self.assertEqual(200, self.client.post("/api/logout", headers={"X-CSRF-Token": self.csrf}).status_code)
        self.assertEqual(401, self.client.get("/api/me").status_code)
        self.assertEqual(401, self.client.post("/api/login", json={"email": "creator@example.com", "password": "wrong password"}).status_code)
        login = self.client.post("/api/login", json={"email": "creator@example.com", "password": "correct horse battery"})
        self.assertEqual(200, login.status_code)
        self.assertTrue(login.get_json()["ok"])

    def test_buffer_discovery_connection_and_encrypted_key(self):
        self.signup()
        bad = self.client.post("/api/buffer/discover", json={"apiKey": "bad-key"}, headers={"X-CSRF-Token": self.csrf})
        self.assertEqual(400, bad.status_code)
        self.assertIn("Buffer rejected the API key", bad.get_json()["error"])
        good = self.client.post("/api/buffer/discover", json={"apiKey": "buffer-good-key"}, headers={"X-CSRF-Token": self.csrf})
        self.assertEqual(200, good.status_code)
        channels = good.get_json()["channels"]
        self.assertEqual("chan-1", channels[0]["id"])
        self.assertEqual(400, self.client.post("/api/buffer/connect", json={"apiKey": "buffer-good-key", "channelId": "missing"}, headers={"X-CSRF-Token": self.csrf}).status_code)
        self.connect()
        me = self.client.get("/api/me").get_json()
        self.assertTrue(me["buffer"]["connected"])
        self.assertEqual("@creator", me["buffer"]["accountLabel"])
        # The browser never receives the key; it is encrypted at rest.
        self.assertNotIn("buffer-good-key", json.dumps(me))
        with self.app.app_context():
            import sqlite3
            conn = sqlite3.connect(self.app.config["DATABASE"])
            enc = conn.execute("SELECT buffer_token_enc FROM users").fetchone()[0]
            conn.close()
        self.assertNotEqual("buffer-good-key", enc)
        self.assertNotIn("buffer-good-key", enc)
        decrypted = self.app.config["FERNET"].decrypt(enc.encode()).decode()
        self.assertEqual("buffer-good-key", decrypted)
        self.assertEqual(200, self.client.post("/api/buffer/disconnect", headers={"X-CSRF-Token": self.csrf}).status_code)
        self.assertFalse(self.client.get("/api/me").get_json()["buffer"]["connected"])

    def test_schedule_relays_video_to_buffer_and_deletes_temp(self):
        self.signup()
        self.connect()
        due_ms = int(time.time() * 1000) + 900_000
        response = self.post_video(caption="Morning coffee #fyp", due_ms=due_ms, data=b"0123456789abcdef")
        self.assertEqual(201, response.status_code, response.get_json())
        post = response.get_json()["post"]
        self.assertEqual("scheduled", post["status"])
        self.assertEqual("post-1", post["bufferPostId"])
        self.assertEqual("asset-1", post["bufferAssetId"])
        self.assertEqual(16, post["videoSize"])
        self.assertEqual(due_ms, post["dueAt"])
        self.assertEqual("chan-1", post["channelId"])
        self.assertEqual("creator", post["channelName"])
        self.assertEqual(1, len(self.uploaded))
        uploaded = self.uploaded[0]
        self.assertTrue(uploaded["exists"])
        self.assertEqual(16, uploaded["size"])
        self.assertEqual("clip.mp4", uploaded["filename"])
        self.assertEqual("buffer-good-key", uploaded["token"])
        self.assertEqual("org-1", uploaded["org"])
        self.assertFalse(os.path.exists(uploaded["path"]), "temporary upload must be deleted")
        self.assertEqual(1, len(self.created))
        self.assertEqual("asset-1", self.created[0]["asset_id"])
        self.assertEqual(due_ms, self.created[0]["due_ms"])
        self.assertEqual("Morning coffee #fyp", self.created[0]["caption"])
        # No video is left in the persistent data directory and there is no uploads folder.
        files = list(Path(self.data_dir).rglob("*"))
        self.assertFalse(any(p.is_file() and p.suffix.lower() in (".mp4", ".mov", ".m4v", ".webm", ".avi") for p in files))
        self.assertFalse((Path(self.data_dir) / "uploads").exists())
        listed = self.client.get("/api/posts").get_json()["posts"]
        self.assertEqual(1, len(listed))
        self.assertEqual("post-1", listed[0]["bufferPostId"])

    def test_validation_limits(self):
        self.signup()
        self.connect()
        future = int(time.time() * 1000) + 900_000
        self.assertEqual(400, self.post_video(caption="x" * 2201, due_ms=future).status_code)
        self.assertEqual(400, self.post_video(caption="#a #b #c #d #e #f", due_ms=future).status_code)
        self.assertEqual(400, self.post_video(due_ms=int(time.time() * 1000) + 1000).status_code)
        self.assertEqual(400, self.post_video(filename="notes.txt", due_ms=future).status_code)
        self.assertEqual(413, self.post_video(data=b"x" * (1024 * 1024 + 1), due_ms=future).status_code)
        self.assertEqual(400, self.client.post("/api/posts", data={"caption": "x", "due_at": str(future)},
                                               content_type="multipart/form-data", headers={"X-CSRF-Token": self.csrf}).status_code)
        # None of those attempts reached Buffer.
        self.assertEqual([], self.uploaded)
        self.assertEqual([], self.created)

    def test_status_refresh_maps_buffer_states(self):
        self.signup()
        self.connect()
        post = self.post_video().get_json()["post"]
        self.remote = {"post": {"id": "post-1", "status": "sent", "externalLink": "https://www.tiktok.com/@creator/video/123", "sentAt": "2026-12-29T01:00:00Z"}}
        refreshed = self.client.post(f"/api/posts/{post['id']}/refresh", headers={"X-CSRF-Token": self.csrf})
        self.assertEqual(200, refreshed.status_code, refreshed.get_json())
        updated = refreshed.get_json()["post"]
        self.assertEqual("posted", updated["status"])
        self.assertEqual("https://www.tiktok.com/@creator/video/123", updated["link"])
        self.assertGreater(updated["publishedAt"], 0)
        self.remote = {"post": {"id": "post-1", "status": "error", "error": {"message": "TikTok rejected the video"}}}
        refreshed = self.client.post(f"/api/posts/{post['id']}/refresh", headers={"X-CSRF-Token": self.csrf})
        self.assertEqual("failed", refreshed.get_json()["post"]["status"])
        self.assertIn("TikTok rejected", refreshed.get_json()["post"]["message"])
        self.remote = {"action": "not_found"}
        refreshed = self.client.post(f"/api/posts/{post['id']}/refresh", headers={"X-CSRF-Token": self.csrf})
        self.assertEqual("review", refreshed.get_json()["post"]["status"])
        self.assertIn("no longer lists", refreshed.get_json()["post"]["message"])

    def test_uncertain_create_becomes_review_and_is_not_retried(self):
        self.signup()
        self.connect()
        with patch.object(buffer_api, "create_post", side_effect=buffer_api.BufferUncertain("Buffer did not confirm.")):
            response = self.post_video()
        self.assertEqual(502, response.status_code)
        data = response.get_json()
        self.assertTrue(data["review"])
        self.assertEqual("review", data["post"]["status"])
        self.assertEqual("", data["post"]["bufferPostId"])
        self.assertEqual(1, len(self.client.get("/api/posts").get_json()["posts"]))
        self.assertEqual([], self.created or [])
        # The temporary video was still deleted even when scheduling was uncertain.
        self.assertTrue(all(not os.path.exists(u["path"]) for u in self.uploaded))
        self.assertEqual(1, len(self.uploaded))

    def test_cancel_and_delete_rules(self):
        self.signup()
        self.connect()
        post = self.post_video().get_json()["post"]
        # Deleting a live scheduled post without cancelling is refused.
        self.assertEqual(400, self.client.delete(f"/api/posts/{post['id']}", headers={"X-CSRF-Token": self.csrf}).status_code)
        self.remote = {"delete": "error"}
        self.assertEqual(502, self.client.post(f"/api/posts/{post['id']}/cancel", headers={"X-CSRF-Token": self.csrf}).status_code)
        self.assertEqual(1, len(self.client.get("/api/posts").get_json()["posts"]))
        self.remote = {"delete": "ok"}
        cancelled = self.client.post(f"/api/posts/{post['id']}/cancel", headers={"X-CSRF-Token": self.csrf})
        self.assertEqual(200, cancelled.status_code, cancelled.get_json())
        self.assertEqual([], self.client.get("/api/posts").get_json()["posts"])
        self.assertEqual(["post-1", "post-1"], self.deleted)
        # A posted row can be deleted locally; Buffer is untouched.
        post2 = self.post_video().get_json()["post"]
        self.remote = {"post": {"id": "post-1", "status": "sent"}}
        # create_post returns post-1 again; refresh marks it posted.
        self.client.post(f"/api/posts/{post2['id']}/refresh", headers={"X-CSRF-Token": self.csrf})
        self.assertEqual(200, self.client.delete(f"/api/posts/{post2['id']}", headers={"X-CSRF-Token": self.csrf}).status_code)
        self.assertEqual([], self.client.get("/api/posts").get_json()["posts"])

    def test_account_password_change(self):
        self.signup()
        bad = self.client.post("/api/account/password", json={"current": "wrong password", "new": "a new long password"}, headers={"X-CSRF-Token": self.csrf})
        self.assertEqual(400, bad.status_code)
        good = self.client.post("/api/account/password", json={"current": "correct horse battery", "new": "a new long password"}, headers={"X-CSRF-Token": self.csrf})
        self.assertEqual(200, good.status_code)
        self.client.post("/api/logout", headers={"X-CSRF-Token": self.csrf})
        self.assertEqual(401, self.client.post("/api/login", json={"email": "creator@example.com", "password": "correct horse battery"}).status_code)
        self.assertEqual(200, self.client.post("/api/login", json={"email": "creator@example.com", "password": "a new long password"}).status_code)
        csrf = self.client.get("/api/me").get_json()["csrf"]
        self.assertEqual(400, self.client.post("/api/account/delete", json={"password": "wrong"}, headers={"X-CSRF-Token": csrf}).status_code)
        self.assertEqual(200, self.client.post("/api/account/delete", json={"password": "a new long password"}, headers={"X-CSRF-Token": csrf}).status_code)
        self.assertEqual(401, self.client.get("/api/me").status_code)
        self.assertEqual(401, self.client.post("/api/login", json={"email": "creator@example.com", "password": "a new long password"}).status_code)


class BufferClientTests(unittest.TestCase):
    def test_discover_channels_and_error_mapping(self):
        orgs = {"data": {"account": {"organizations": [{"id": "org-1", "name": "My workspace"}]}}}
        channels = {"data": {"channels": [
            {"id": "chan-1", "name": "creator", "displayName": "Creator", "service": "tiktok",
             "isDisconnected": False, "isLocked": False, "isQueuePaused": False, "allowedActions": ["scheduleUpdates"]},
            {"id": "chan-2", "name": "ig", "service": "instagram"},
        ]}}
        responses = [Mock(status_code=200, text=json.dumps(orgs), headers={}),
                     Mock(status_code=200, text=json.dumps(channels), headers={})]
        with patch.object(buffer_api.requests, "post", side_effect=responses) as post:
            found = buffer_api.discover_channels("secret-token")
        self.assertEqual(1, len(found))
        self.assertEqual("chan-1", found[0]["id"])
        self.assertEqual("My workspace", found[0]["workspace"])
        self.assertEqual(2, post.call_count)
        self.assertEqual("Bearer secret-token", post.call_args.kwargs["headers"]["Authorization"])
        unauthorized = Mock(status_code=401, text='{"errors":[{"message":"Access token is not valid"}]}', headers={})
        unauthorized.json.return_value = {"errors": [{"message": "Access token is not valid"}]}
        with patch.object(buffer_api.requests, "post", return_value=unauthorized):
            with self.assertRaises(buffer_api.BufferError) as caught:
                buffer_api.discover_channels("secret-token")
        self.assertNotIn("secret-token", str(caught.exception))

    def test_small_tus_upload_and_create_post_payload(self):
        asset = {"id": "asset-9", "status": "ready", "type": "video"}
        upload_reply = Mock(status_code=201, text=json.dumps(asset), headers={})
        created = {"data": {"createPost": {"__typename": "PostActionSuccess", "post": {"id": "post-9", "status": "scheduled"}}}}
        create_reply = Mock(status_code=200, text=json.dumps(created), headers={})
        create_reply.json.return_value = created
        path = os.path.join(tempfile.gettempdir(), "cueframe-cloud-buffer-test.mp4")
        with open(path, "wb") as handle:
            handle.write(b"1234567890")
        try:
            with patch.object(buffer_api.requests, "post", return_value=upload_reply) as post:
                found = buffer_api.upload_video(path, "clip.mp4", "token-1", "org-1")
            self.assertEqual("asset-9", found)
            headers = post.call_args.kwargs["headers"]
            self.assertEqual("Bearer token-1", headers["Authorization"])
            self.assertEqual("10", headers["Upload-Length"])
            self.assertIn("organizationId", headers["Upload-Metadata"])
            with patch.object(buffer_api.requests, "post", return_value=create_reply) as post:
                remote = buffer_api.create_post("token-1", "chan-1", "Hello #fyp", 1798500000000, "asset-9")
            self.assertEqual("post-9", remote["id"])
            body = post.call_args.kwargs["json"]
            self.assertIn("mutation Schedule", body["query"])
            self.assertIn("createPost(input: $input)", body["query"])
            data = body["variables"]["input"]
            self.assertEqual("chan-1", data["channelId"])
            self.assertEqual("Hello #fyp", data["text"])
            self.assertEqual("customScheduled", data["mode"])
            self.assertEqual("automatic", data["schedulingType"])
            self.assertEqual([{"video": {"id": "asset-9"}}], data["assets"])
            self.assertTrue(data["dueAt"].endswith("Z"))
            self.assertEqual("Bearer token-1", post.call_args.kwargs["headers"]["Authorization"])
        finally:
            os.remove(path)

    def test_mutation_is_never_retried_after_a_network_error(self):
        with patch.object(buffer_api.requests, "post", side_effect=buffer_api.requests.ConnectionError("lost")) as post:
            with self.assertRaises(buffer_api.BufferUncertain):
                buffer_api.create_post("token-1", "chan-1", "Hello", 1798500000000, "asset-9")
        self.assertEqual(1, post.call_count)


if __name__ == "__main__":
    unittest.main()
