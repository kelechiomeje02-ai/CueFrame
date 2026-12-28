"""Static release-safety checks for the Android-only parts of CueFrame 2.0.3."""

import re
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
ANDROID = ROOT / "android"
MAIN = ANDROID / "app/src/main"
JAVA = MAIN / "java/io/github/kelechiomeje02ai/cueframe"
WWW = MAIN / "assets/www"


class MobileReleaseTests(unittest.TestCase):
    def read(self, path):
        return Path(path).read_text(encoding="utf-8")

    def test_version_and_manifest_are_release_ready(self):
        gradle = self.read(ANDROID / "app/build.gradle")
        self.assertRegex(gradle, r'versionCode\s+15\b')
        self.assertRegex(gradle, r'versionName\s+"2\.0\.3"')
        manifest = self.read(MAIN / "AndroidManifest.xml")
        self.assertNotIn('usesCleartextTraffic="true"', manifest)
        self.assertIn('android:allowBackup="false"', manifest)
        self.assertIn('android:name=".AutoPostService"', manifest)
        self.assertIn('android:foregroundServiceType="dataSync"', manifest)
        main = self.read(JAVA / "MainActivity.java")
        self.assertIn('out.put("version", "2.0.3")', main)

    def test_app_has_no_accessibility_or_overlay_dependency(self):
        for removed in (
            JAVA / "TikTokControlService.java",
            MAIN / "res/xml/tiktok_control_service.xml",
        ):
            self.assertFalse(removed.exists(), str(removed))
        manifest = self.read(MAIN / "AndroidManifest.xml")
        for forbidden in (
            "BIND_ACCESSIBILITY_SERVICE",
            "android.accessibilityservice",
            "TikTokControlService",
            "SYSTEM_ALERT_WINDOW",
        ):
            self.assertNotIn(forbidden, manifest)
        strings = self.read(MAIN / "res/values/strings.xml")
        self.assertNotIn("tiktok_control", strings)
        for path in JAVA.glob("*.java"):
            text = self.read(path)
            for forbidden in (
                "TikTokControlService",
                "AccessibilityService",
                "BIND_ACCESSIBILITY_SERVICE",
                "canDrawOverlays",
                "ACTION_ACCESSIBILITY_SETTINGS",
                "ACTION_MANAGE_OVERLAY_PERMISSION",
            ):
                self.assertNotIn(forbidden, text, f"{forbidden} in {path.name}")
        main = self.read(JAVA / "MainActivity.java")
        self.assertNotIn("openTikTokControlSettings", main)
        self.assertIn("batteryOptimizationIgnored", main)
        self.assertIn("openBatterySettings", main)
        service = self.read(JAVA / "AutoPostService.java")
        self.assertIn("startStudioPoster", service)
        self.assertNotIn("TikTokShare", service)
        self.assertNotIn("Posting through the TikTok app", service)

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
            'MessageDigest.getInstance("SHA-256")',
            "normalizeMode",
            "useNextSlot",
            "AlarmScheduler.schedule(this, post)",
        ):
            self.assertIn(needle, main)
        self.assertNotIn("bufferEligibilityProblem", main)
        service = self.read(JAVA / "AutoPostService.java")
        for needle in (
            "MAX_LOCAL_ATTEMPTS = 3",
            "RETRY_DELAYS_MS",
            "post.attempts < MAX_LOCAL_ATTEMPTS",
            "post.state = Post.REVIEW",
            "claimLocalScheduled",
        ):
            self.assertIn(needle, service)
        self.assertNotIn("Buffer", service)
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
        self.assertIn('if ("buffer".equals(post.mode) || "staging".equals(post.state))', store)
        receiver = self.read(JAVA / "ReminderReceiver.java")
        self.assertIn('"notify".equals(post.mode)', receiver)
        self.assertNotIn("syncBuffer", receiver)

    def test_modes_progress_and_setup_checklist_exist_in_ui(self):
        index = self.read(WWW / "index.html")
        ids = re.findall(r'\bid="([^"]+)"', index)
        self.assertEqual(len(ids), len(set(ids)), "duplicate HTML ids")
        for element_id in (
            "plan-card", "plan-slots", "mode", "timing-mode", "video-quality", "mode-hint", "schedule-footnote",
            "setup-card", "setup-badge", "setup-notifications-state", "setup-notifications-btn",
            "setup-exact-state", "setup-exact-btn", "setup-battery-state", "setup-battery-btn", "setup-note",
        ):
            self.assertIn(f'id="{element_id}"', index)
        for value in ("auto", "notify"):
            self.assertIn(f'<option value="{value}">', index)
        self.assertNotIn('<option value="buffer">', index)
        self.assertIn('<progress max="100"', index)
        self.assertIn("Schedule reminder →", index)
        self.assertIn("No API keys", index)
        self.assertIn("No Accessibility service", index)
        self.assertIn("batteryOptimizationIgnored", index)
        self.assertIn("openBatterySettings", index)
        self.assertIn("openExactAlarmSettings", index)
        self.assertIn("requestNotifications", index)
        self.assertIn("Automatic needs your TikTok sign-in", index)
        self.assertNotIn("control-card", index)
        self.assertNotIn("TikTok app control", index)
        self.assertNotIn("Android Accessibility", index)
        self.assertNotIn("Accessibility settings", index)
        self.assertNotIn("Allow display over other apps", index)
        self.assertNotIn("openTikTokControlSettings", index)
        self.assertNotIn("tiktokControl", index)

    def test_progress_bridge_is_valid_js(self):
        auto = self.read(WWW / "tiktok_auto.js")
        self.assertIn("CuePostBridge.progress(value)", auto)
        self.assertIn("reportProgress(100)", auto)
        self.assertIn("uploadMs: uploadMs", auto)
        poster = self.read(JAVA / "TikTokAutoPoster.java")
        self.assertIn("void onProgress(int percent)", poster)
        self.assertIn("public void progress(float percent)", poster)

    def test_uploader_injects_video_without_webview_file_picker(self):
        auto = self.read(WWW / "tiktok_auto.js")
        for needle in (
            "/__cueframe_video__",
            "new DataTransfer()",
            "fileInput.files = transfer.files",
            "fileInput.dispatchEvent(new Event('input', { bubbles: true }))",
            "fileInput.dispatchEvent(new Event('change', { bubbles: true }))",
            "Could not load the saved video into TikTok Studio",
            "TikTok Studio didn't start the upload",
        ):
            self.assertIn(needle, auto)
        # A background WebView cannot open Chromium's file chooser from script.
        self.assertNotIn("Select videos", auto)
        self.assertNotIn("selectButton", auto)
        poster = self.read(JAVA / "TikTokAutoPoster.java")
        for needle in (
            'MEDIA_PATH = "/__cueframe_video__"',
            "private WebResourceResponse videoResponse()",
            "new FileInputStream(file)",
            'job.put("videoName"',
            'job.put("mime"',
            "Access-Control-Allow-Origin",
        ):
            self.assertIn(needle, poster)


if __name__ == "__main__":
    unittest.main()
