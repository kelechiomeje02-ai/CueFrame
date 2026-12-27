"""Static release-safety checks for the Android-only parts of CueFrame 2.0."""

import re
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
ANDROID = ROOT / "android"
JAVA = ANDROID / "app/src/main/java/io/github/kelechiomeje02ai/cueframe"
WWW = ANDROID / "app/src/main/assets/www"


class MobileReleaseTests(unittest.TestCase):
    def read(self, path):
        return Path(path).read_text(encoding="utf-8")

    def test_version_and_manifest_are_release_ready(self):
        gradle = self.read(ANDROID / "app/build.gradle")
        self.assertRegex(gradle, r'versionCode\s+12\b')
        self.assertRegex(gradle, r'versionName\s+"2\.0\.0"')
        manifest = self.read(ANDROID / "app/src/main/AndroidManifest.xml")
        self.assertNotIn("usesCleartextTraffic=\"true\"", manifest)
        self.assertIn('android:allowBackup="false"', manifest)
        self.assertIn('android:name=".AutoPostService"', manifest)
        self.assertIn("android:foregroundServiceType=\"dataSync\"", manifest)
        main = self.read(JAVA / "MainActivity.java")
        self.assertIn('out.put("version", "2.0.0")', main)

    def test_buffer_secret_never_enters_ui_state_or_a_post(self):
        config = self.read(JAVA / "BufferConfig.java")
        to_json = config[config.index("public JSONObject toJson"):]
        self.assertNotIn('put("token"', to_json)
        self.assertNotIn('put("api_key"', to_json)
        self.assertNotIn("token()", to_json)
        self.assertIn('private static final String PREFS = "cueframe_buffer_v1"', config)
        post = self.read(JAVA / "Post.java")
        self.assertNotIn("bufferToken", post)
        self.assertNotIn("apiKey", post)
        index = self.read(WWW / "index.html")
        # The key input is deliberately type=password and only passed to the native bridge.
        self.assertIn('id="buffer-token" type="password"', index)
        self.assertIn("callNativeJson('connectBuffer', token)", index)

    def test_buffer_uses_public_tus_and_graphql_contracts(self):
        client = self.read(JAVA / "BufferClient.java")
        for needle in (
            'https://api.buffer.com',
            'https://uploads.buffer.com/uploads',
            '"Tus-Resumable"',
            '"Upload-Length"',
            '"Upload-Metadata"',
            '"Upload-Offset"',
            '"Content-Type", "application/offset+octet-stream"',
            '"mode", "customScheduled"',
            '"schedulingType", "automatic"',
            '"saveToDraft", false',
            '"metadata", metadata',
            'CHUNK = 48 * 1024 * 1024',
            'Instant.ofEpochMilli(post.dueAt)',
            'new BufferUncertain(',
            'headOffset(location, token)',
        ):
            self.assertIn(needle, client)
        self.assertIn("assets:write", client)
        self.assertIn("account:read", client)
        self.assertIn("posts:read", client)
        self.assertIn("posts:write", client)
        self.assertNotIn("http://", client.replace("https://", ""))

    def test_buffer_preflight_rules_are_present(self):
        main = self.read(JAVA / "MainActivity.java")
        for needle in (
            "post.caption != null && post.caption.length() > 2200",
            "if (tags > 5)",
            "post.durationMs < 3000 || post.durationMs > 600000",
            "post.width < 360 || post.height < 360",
            "post.videoSize > MAX_VIDEO_BYTES",
            "Buffer's TikTok rules",
            "MediaExtractor",
            "MessageDigest.getInstance(\"SHA-256\")",
        ):
            self.assertIn(needle, main)

    def test_posting_plan_and_pipeline_are_wired(self):
        plan = self.read(JAVA / "PostingPlan.java")
        self.assertIn("repeats every", plan.lower())
        self.assertIn("one post per time", self.read(WWW / "index.html"))
        self.assertIn("Calendar.DAY_OF_YEAR", plan)
        self.assertIn("occupied.add(post.dueAt / 60000L)", plan)
        service = self.read(JAVA / "AutoPostService.java")
        for needle in (
            "MAX_LOCAL_ATTEMPTS = 3",
            "RETRY_DELAYS_MS",
            "BufferClient.uploadVideo",
            "BufferClient.createPost",
            "BufferClient.status",
            "BufferClient.cancel",
            "scheduleBufferCheck(this, post",
        ):
            self.assertIn(needle, service)
        self.assertIn("Post.STAGING.equals(post.state)", service)
        self.assertIn("post.attempts < MAX_LOCAL_ATTEMPTS", service)
        main = self.read(JAVA / "MainActivity.java")
        for needle in (
            "PostingPlan.nextAvailable",
            "reflowPostingPlan",
            "savePostingPlan",
            "queueManaged = useNextSlot",
            "AutoPostService.stageBuffer",
            "AutoPostService.syncBuffer",
        ):
            self.assertIn(needle, main)

    def test_modes_progress_and_feature_cards_exist_in_ui(self):
        index = self.read(WWW / "index.html")
        ids = re.findall(r'\bid="([^"]+)"', index)
        self.assertEqual(len(ids), len(set(ids)), "duplicate HTML ids")
        for element_id in (
            "buffer-card", "buffer-token", "plan-card", "plan-slots", "mode",
            "timing-mode", "video-quality", "mode-hint", "schedule-footnote",
        ):
            self.assertIn(f'id="{element_id}"', index)
        for value in ("auto", "notify", "buffer"):
            self.assertIn(f'<option value="{value}">', index)
        self.assertIn("Uploading to Buffer", index)
        self.assertIn("<progress max=\"100\"", index)
        self.assertIn("finish in TikTok", index)
        self.assertIn("Next-slot queue", index)

    def test_progress_bridge_is_valid_js(self):
        auto = self.read(WWW / "tiktok_auto.js")
        self.assertIn("CuePostBridge.progress(value)", auto)
        self.assertIn("reportProgress(100)", auto)
        self.assertIn("uploadMs: uploadMs", auto)
        poster = self.read(JAVA / "TikTokAutoPoster.java")
        self.assertIn("void onProgress(int percent)", poster)
        self.assertIn("public void progress(float percent)", poster)

    def test_cloud_work_survives_interrupted_processes(self):
        store = self.read(JAVA / "PostStore.java")
        for needle in (
            "Check Buffer before trying again",
            "Nothing was queued in Buffer; tap Retry now",
            "includeNotStarted",
        ):
            self.assertIn(needle, store)
        service = self.read(JAVA / "AutoPostService.java")
        self.assertIn("store.recoverInterrupted(false)", service)
        receiver = self.read(JAVA / "ReminderReceiver.java")
        self.assertIn("cueframe_buffer_check", receiver)
        self.assertIn('"notify".equals(post.mode)', receiver)

    def test_state_mutation_safety_regressions_are_guarded(self):
        client = self.read(JAVA / "BufferClient.java")
        # A Buffer create/delete mutation is never resent after an ambiguous send.
        self.assertIn("if (uncertain) {", client)
        self.assertIn("Never resend", client)
        self.assertIn("retryOnConnectionFailure(false)", client)
        self.assertIn("BufferUncertain", client)
        self.assertIn("BufferNotFound", client)
        self.assertIn('"UNEXPECTED".equals(code)', client)
        self.assertIn("graphql(token, DELETE, variables, true)", client)
        service = self.read(JAVA / "AutoPostService.java")
        # An active POSTING/STAGING upload must never be treated as idle by reconcile().
        self.assertIn("Post.STAGING.equals(post.state) || Post.POSTING.equals(post.state)", service)
        self.assertIn("EARLY_WAKE_TOLERANCE_MS", service)
        self.assertIn("current.dueAt <= System.currentTimeMillis() + 120000L", service)
        self.assertIn("error instanceof BufferClient.BufferNotFound", service)
        self.assertIn("completeBufferCancelUncertain", service)
        self.assertIn("(!Post.SCHEDULED.equals(post.state) && !Post.REVIEW.equals(post.state))", service)
        self.assertIn("claimLocalScheduled", service)
        self.assertIn("bufferBindingMatches", service)
        self.assertIn("Always arm the real due-time check again", service)
        store = self.read(JAVA / "PostStore.java")
        self.assertIn("rescheduleQueued", store)
        self.assertIn("claimLocalScheduled", store)
        self.assertIn("only if it is still", store)
        main = self.read(JAVA / "MainActivity.java")
        self.assertIn("store.rescheduleQueued(post.id, at)", main)


if __name__ == "__main__":
    unittest.main()
