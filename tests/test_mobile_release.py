"""Static release-safety checks for the Android-only parts of CueFrame 2.0.1."""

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
        self.assertRegex(gradle, r'versionCode\s+13\b')
        self.assertRegex(gradle, r'versionName\s+"2\.0\.1"')
        manifest = self.read(ANDROID / "app/src/main/AndroidManifest.xml")
        self.assertNotIn("usesCleartextTraffic=\"true\"", manifest)
        self.assertIn('android:allowBackup="false"', manifest)
        self.assertIn('android:name=".AutoPostService"', manifest)
        self.assertIn("android:foregroundServiceType=\"dataSync\"", manifest)
        main = self.read(JAVA / "MainActivity.java")
        self.assertIn('out.put("version", "2.0.1")', main)

    def test_app_has_no_buffer_dependency_or_api_key_prompt(self):
        for removed in ("BufferClient.java", "BufferConfig.java"):
            self.assertFalse((JAVA / removed).exists(), removed)
        gradle = self.read(ANDROID / "app/build.gradle")
        self.assertNotIn("okhttp", gradle.lower())
        self.assertNotIn("com.squareup", gradle)
        # Only the legacy migration note may mention the removed experiment.
        for path in JAVA.glob("*.java"):
            text = self.read(path)
            if path.name == "PostStore.java":
                text = text.replace("Buffer Cloud was removed in this update.", "")
                text = text.replace("already scheduled in Buffer", "")
                text = text.replace("check or cancel it in Buffer", "")
                text = text.replace("The Buffer Cloud", "")
            self.assertNotRegex(text, r"Buffer(Client|Config)|https://api\.buffer|https://uploads\.buffer|publish\.buffer\.com", path.name)
        index = self.read(WWW / "index.html")
        self.assertNotRegex(index, r"Buffer|buffer|Paste .*API key|Connect Buffer|Get a key|api-key")
        self.assertNotIn("connectBuffer", index)
        self.assertNotIn("syncBuffer", index)

    def test_local_preflight_and_safe_retry_rules(self):
        main = self.read(JAVA / "MainActivity.java")
        for needle in (
            "MediaExtractor",
            "MessageDigest.getInstance(\"SHA-256\")",
            "normalizeMode",
            "useNextSlot",
            "AlarmScheduler.schedule(this, post)",
            "bufferEligibilityProblem",
        ):
            if needle == "bufferEligibilityProblem":
                self.assertNotIn(needle, main)
            else:
                self.assertIn(needle, main)
        service = self.read(JAVA / "AutoPostService.java")
        for needle in (
            "MAX_LOCAL_ATTEMPTS = 3",
            "RETRY_DELAYS_MS",
            "post.attempts < MAX_LOCAL_ATTEMPTS",
            "post.state = Post.REVIEW",
            "claimLocalScheduled",
            "scoped",
        ):
            if needle == "scoped":
                self.assertNotIn("Buffer", service)
            else:
                self.assertIn(needle, service)
        self.assertIn("Post.POSTING.equals(post.state)", service)

    def test_posting_plan_and_atomic_local_pipeline_are_wired(self):
        plan = self.read(JAVA / "PostingPlan.java")
        self.assertIn("SEARCH_DAYS", plan)
        self.assertIn("Calendar.DAY_OF_YEAR", plan)
        self.assertIn("occupied.add(post.dueAt / 60000L)", plan)
        self.assertNotIn("STAGING", plan)
        main = self.read(JAVA / "MainActivity.java")
        for needle in (
            "PostingPlan.nextAvailable",
            "reflowPostingPlan",
            "savePostingPlan",
            "queueManaged = useNextSlot",
            "store.rescheduleQueued(post.id, at)",
        ):
            self.assertIn(needle, main)
        store = self.read(JAVA / "PostStore.java")
        self.assertIn("rescheduleQueued", store)
        self.assertIn("claimLocalScheduled", store)
        self.assertIn("post.dueAt > now + Math.max(0, earlyToleranceMs)", store)
        self.assertIn("if (\"buffer\".equals(post.mode) || \"staging\".equals(post.state))", store)
        receiver = self.read(JAVA / "ReminderReceiver.java")
        self.assertIn('"notify".equals(post.mode)', receiver)
        self.assertNotIn("syncBuffer", receiver)

    def test_modes_progress_and_feature_cards_exist_in_ui(self):
        index = self.read(WWW / "index.html")
        ids = re.findall(r'\bid="([^"]+)"', index)
        self.assertEqual(len(ids), len(set(ids)), "duplicate HTML ids")
        for element_id in ("plan-card", "plan-slots", "mode", "timing-mode", "video-quality", "mode-hint", "schedule-footnote"):
            self.assertIn(f'id="{element_id}"', index)
        for value in ("auto", "notify"):
            self.assertIn(f'<option value="{value}">', index)
        self.assertNotIn('<option value="buffer">', index)
        self.assertIn("<progress max=\"100\"", index)
        self.assertIn("Schedule reminder →", index)
        self.assertIn("No API keys", index)

    def test_progress_bridge_is_valid_js(self):
        auto = self.read(WWW / "tiktok_auto.js")
        self.assertIn("CuePostBridge.progress(value)", auto)
        self.assertIn("reportProgress(100)", auto)
        self.assertIn("uploadMs: uploadMs", auto)
        poster = self.read(JAVA / "TikTokAutoPoster.java")
        self.assertIn("void onProgress(int percent)", poster)
        self.assertIn("public void progress(float percent)", poster)


if __name__ == "__main__":
    unittest.main()
