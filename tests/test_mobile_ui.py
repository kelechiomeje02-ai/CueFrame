"""Headless-browser checks for the Android WebView UI (uses a stubbed native bridge)."""

import os
import unittest
from pathlib import Path

try:
    from playwright.sync_api import sync_playwright
except ImportError:  # pragma: no cover - optional local dependency
    sync_playwright = None


ROOT = Path(__file__).resolve().parents[1]
INDEX = ROOT / "android" / "app" / "src" / "main" / "assets" / "www" / "index.html"

STUB = r"""
(() => {
  window.__calls = [];
  window.__native = {
    posts: [], postingPlan: [],
    account: {signedIn:true, handle:'creator', nickname:'Creator'},
    tags: ['friend.one','friend.two'],
    notificationsAllowed:true, exactAlarmsAllowed:true,
    batteryOptimizationIgnored:true,
    tiktokInstalled:true
  };
  function nextFor(plan, excluded) {
    const occupied = new Set(window.__native.posts.filter(p => !['draft','failed','missed','published','sent','review'].includes(p.state) && p.id !== excluded && p.dueAt > 0).map(p => Math.floor(p.dueAt/60000)));
    const earliest = Date.now() + 120000;
    const start = new Date(earliest);
    for (let offset=0; offset<60; offset++) {
      const day = new Date(start.getFullYear(), start.getMonth(), start.getDate()+offset);
      for (const slot of plan) {
        if (slot.day !== day.getDay()) continue;
        const at = new Date(day.getFullYear(), day.getMonth(), day.getDate(), Math.floor(slot.minutes/60), slot.minutes%60, 0, 0).getTime();
        if (at >= earliest && !occupied.has(Math.floor(at/60000))) return at;
      }
    }
    return 0;
  }
  window.CueNative = {
    getState() {
      const b = window.__native;
      return JSON.stringify({posts:b.posts, notificationsAllowed:b.notificationsAllowed, exactAlarmsAllowed:b.exactAlarmsAllowed,
        batteryOptimizationIgnored:b.batteryOptimizationIgnored, tiktokInstalled:b.tiktokInstalled, version:'2.0.2', tags:b.tags,
        tiktokAccount:b.account, postingPlan:b.postingPlan, nextSlotAt:nextFor(b.postingPlan, null)});
    },
    previewNextSlot(id) { return JSON.stringify({ok:true, at:nextFor(window.__native.postingPlan, id || null)}); },
    savePlan(json) { const plan=JSON.parse(json); window.__calls.push({method:'savePlan', value:plan}); window.__native.postingPlan=plan; return JSON.stringify({ok:true}); },
    saveDraft(p) { window.__calls.push({method:'saveDraft', value:JSON.parse(p)}); return JSON.stringify({ok:true, postId:'draft-1'}); },
    schedulePost(p) { const data=JSON.parse(p); window.__calls.push({method:'schedulePost', value:data}); return JSON.stringify({ok:true, postId:'post-1', exact:true}); },
    autoPostNow(id) { window.__calls.push({method:'autoPostNow', value:id}); return JSON.stringify({ok:true}); },
    cancelSchedule(id) { window.__calls.push({method:'cancelSchedule', value:id}); return JSON.stringify({ok:true}); },
    deletePost(id) { window.__calls.push({method:'deletePost', value:id}); return JSON.stringify({ok:true}); },
    openBatterySettings() { window.__calls.push({method:'openBatterySettings'}); return JSON.stringify({ok:true}); },
    requestNotifications() { window.__calls.push({method:'requestNotifications'}); return 'false'; },
    openExactAlarmSettings() { window.__calls.push({method:'openExactAlarmSettings'}); return 'true'; },
    saveTags(json) { return JSON.stringify({ok:true,tags:JSON.parse(json)}); },
    signInTikTok() { return JSON.stringify({ok:true}); }, signOutTikTok() { return JSON.stringify({ok:true}); },
    pickVideo() { return JSON.stringify({pending:true}); }, sendNow(id) { return JSON.stringify({ok:true}); },
    openLink(url) { return JSON.stringify({ok:true}); }, snooze(id) { return JSON.stringify({ok:true,exact:true}); }
  };
})();
"""

VIDEO = {
    "videoId": "11111111-1111-1111-1111-111111111111",
    "videoName": "my clip.mp4",
    "videoSize": 5242880,
    "durationMs": 15000,
    "mime": "video/mp4",
    "width": 1080,
    "height": 1920,
    "frameRate": 30,
    "bitrate": 6000000,
    "videoCodec": "video/avc",
    "audioCodec": "audio/mp4a-latm",
    "sha256": "abc",
}


@unittest.skipIf(sync_playwright is None, "playwright is not installed")
class MobileUiTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.pw = sync_playwright().start()
        try:
            cls.browser = cls.pw.chromium.launch(headless=True)
        except Exception:
            roots = Path(os.environ.get("LOCALAPPDATA", "")) / "ms-playwright"
            candidates = sorted(roots.glob("chromium-*/chrome-win*/chrome.exe"), reverse=True)
            if not candidates:
                cls.pw.stop()
                raise unittest.SkipTest("No Playwright Chromium build is available")
            cls.browser = cls.pw.chromium.launch(headless=True, executable_path=str(candidates[0]))

    @classmethod
    def tearDownClass(cls):
        cls.browser.close()
        cls.pw.stop()

    def setUp(self):
        self.page = self.browser.new_page(viewport={"width": 430, "height": 1400})
        self.errors = []
        self.page.on("pageerror", lambda error: self.errors.append(str(error)))
        self.page.add_init_script(STUB)
        self.page.goto(INDEX.as_uri())
        self.page.wait_for_timeout(100)

    def tearDown(self):
        self.assertEqual([], self.errors)
        self.page.close()

    def last_call(self):
        return self.page.evaluate("window.__calls[window.__calls.length - 1]")

    def choose_video(self):
        self.page.evaluate("video => window.CueFrame.onVideo(video)", VIDEO)

    def test_ui_needs_no_buffer_key_or_api_prompt(self):
        text = self.page.locator("body").inner_text()
        self.assertNotIn("Buffer", text)
        self.assertNotIn("Paste", text)
        self.assertNotIn("Get a key", text)
        self.assertNotIn("Connect Buffer", text)
        self.assertEqual(0, self.page.locator("#buffer-card").count())
        self.assertEqual(0, self.page.locator("#buffer-token").count())
        self.assertEqual(
            ["Automatic — post from this phone", "Remind me — finish in TikTok"],
            self.page.locator("#mode option").all_text_contents(),
        )
        self.assertIn("No API keys", text)
        self.assertEqual(0, self.page.locator("#control-card").count())
        self.assertEqual(0, self.page.locator("#control-btn").count())
        self.assertEqual(1, self.page.locator("#setup-card").count())
        self.assertNotIn("TikTok app control", text)
        self.assertNotIn("Android Accessibility", text)
        self.assertNotIn("Accessibility settings", text)
        self.assertIn("No Accessibility service", text)

    def test_phone_setup_card_reports_and_fixes_permissions(self):
        self.assertEqual("READY", self.page.locator("#setup-badge").text_content())
        self.assertEqual("On", self.page.locator("#setup-notifications-state").text_content())
        self.assertEqual("On", self.page.locator("#setup-exact-state").text_content())
        self.assertEqual("Unrestricted", self.page.locator("#setup-battery-state").text_content())
        for button in ("#setup-notifications-btn", "#setup-exact-btn", "#setup-battery-btn"):
            self.assertTrue(self.page.locator(button).is_hidden(), button)

        self.page.evaluate("""() => {
          const n = window.__native;
          n.notificationsAllowed = false;
          n.exactAlarmsAllowed = false;
          n.batteryOptimizationIgnored = false;
          window.CueFrame.onNativeChange();
        }""")
        self.page.wait_for_timeout(80)
        self.assertEqual("3 TO FIX", self.page.locator("#setup-badge").text_content())
        self.assertEqual("Off", self.page.locator("#setup-notifications-state").text_content())
        self.assertEqual("Off", self.page.locator("#setup-exact-state").text_content())
        self.assertEqual("Optimized", self.page.locator("#setup-battery-state").text_content())
        for button in ("#setup-notifications-btn", "#setup-exact-btn", "#setup-battery-btn"):
            self.assertFalse(self.page.locator(button).is_hidden(), button)
        self.page.locator("#setup-notifications-btn").click()
        self.assertEqual("requestNotifications", self.last_call()["method"])
        self.page.locator("#setup-exact-btn").click()
        self.assertEqual("openExactAlarmSettings", self.last_call()["method"])
        self.page.locator("#setup-battery-btn").click()
        self.assertEqual("openBatterySettings", self.last_call()["method"])

        self.page.evaluate("""() => {
          const n = window.__native;
          n.notificationsAllowed = true;
          n.exactAlarmsAllowed = true;
          n.batteryOptimizationIgnored = true;
          window.CueFrame.onNativeChange();
        }""")
        self.page.wait_for_timeout(80)
        self.assertEqual("READY", self.page.locator("#setup-badge").text_content())
        self.assertEqual("On", self.page.locator("#setup-notifications-state").text_content())
        self.assertEqual("On", self.page.locator("#setup-exact-state").text_content())
        self.assertEqual("Unrestricted", self.page.locator("#setup-battery-state").text_content())
        for button in ("#setup-notifications-btn", "#setup-exact-btn", "#setup-battery-btn"):
            self.assertTrue(self.page.locator(button).is_hidden(), button)

    def test_automatic_requires_tiktok_signin_but_remind_me_does_not(self):
        self.page.evaluate("""() => {
          window.__native.account = {signedIn:false, handle:'', nickname:''};
          window.CueFrame.onNativeChange();
        }""")
        self.page.wait_for_timeout(80)
        self.assertIn("Automatic needs your TikTok sign-in", self.page.locator("#mode-hint").text_content())
        self.assertIn("Remind me doesn’t need it", self.page.locator("#account-sub").text_content())
        self.choose_video()
        self.page.fill("#caption", "Remind me works without signing in here")
        self.assertEqual("auto", self.page.locator("#mode").input_value())
        self.page.evaluate("window.__calls = []")
        self.page.click("#schedule-btn")
        self.page.wait_for_timeout(80)
        self.assertEqual([], self.page.evaluate("window.__calls"))
        self.assertIn("Sign in to TikTok first", self.page.locator("#error").text_content())

        self.page.select_option("#mode", "notify")
        self.page.wait_for_timeout(50)
        self.assertIn("Remind me", self.page.locator("#mode-hint").text_content())
        self.page.click("#schedule-btn")
        self.page.wait_for_timeout(80)
        call = self.last_call()
        self.assertEqual("schedulePost", call["method"])
        self.assertEqual("notify", call["value"]["mode"])
        self.assertTrue(self.page.locator("#error").is_hidden())

    def test_plan_fills_next_slot_and_auto_payload_has_metadata(self):
        self.page.select_option("#plan-day", "weekdays")
        self.page.fill("#plan-time", "09:00")
        self.page.click("#plan-add-btn")
        self.page.wait_for_timeout(80)
        self.assertEqual("5 SLOTS", self.page.locator("#plan-badge").text_content())
        self.assertEqual("queue", self.page.locator(".seg-btn.selected").get_attribute("data-timing"))
        self.assertEqual(5, len(self.last_call()["value"]))

        self.choose_video()
        self.page.fill("#caption", "Morning coffee #fyp #coffee")
        self.page.click("#schedule-btn")
        self.page.wait_for_timeout(80)
        call = self.last_call()
        self.assertEqual("schedulePost", call["method"])
        payload = call["value"]
        self.assertEqual("auto", payload["mode"])
        self.assertTrue(payload["useNextSlot"])
        self.assertEqual(1080, payload["width"])
        self.assertEqual(1920, payload["height"])
        self.assertEqual("video/avc", payload["videoCodec"])
        self.assertEqual("audio/mp4a-latm", payload["audioCodec"])

    def test_remind_me_schedules_without_tiktok_web_signin(self):
        self.choose_video()
        self.page.fill("#caption", "Add a trending sound when CueFrame reminds me")
        self.page.select_option("#mode", "notify")
        self.page.wait_for_timeout(50)
        self.assertIn("Remind me", self.page.locator("#mode-hint").text_content())
        self.assertEqual("Schedule reminder →", self.page.locator("#schedule-btn").text_content())
        self.page.click("#schedule-btn")
        self.page.wait_for_timeout(80)
        call = self.last_call()
        self.assertEqual("schedulePost", call["method"])
        self.assertEqual("notify", call["value"]["mode"])
        self.assertFalse(call["value"]["useNextSlot"])

    def test_plan_remove_updates_queue(self):
        self.page.select_option("#plan-day", "weekends")
        self.page.fill("#plan-time", "19:00")
        self.page.click("#plan-add-btn")
        self.page.wait_for_timeout(60)
        self.assertEqual(2, self.page.locator(".plan-slot").count())
        self.page.locator(".plan-slot button").first.click()
        self.page.wait_for_timeout(60)
        self.assertEqual(1, self.page.locator(".plan-slot").count())
        self.assertEqual("savePlan", self.last_call()["method"])
        self.assertEqual(1, len(self.last_call()["value"]))

    def test_queue_shows_route_actions_progress_and_no_buffer_actions(self):
        self.page.evaluate("""() => {
          const n=window.__native, now=Date.now();
          const base={videoId:'v',videoName:'clip.mp4',videoSize:5242880,durationMs:15000,mime:'video/mp4',createdAt:now,privacy:'everyone'};
          n.posts=[
            Object.assign({},base,{id:'p1',caption:'Auto posting now',dueAt:now,state:'posting',mode:'auto',progress:42,message:'Uploading the video to TikTok… 42%',account:'creator'}),
            Object.assign({},base,{id:'p2',caption:'Notify later',dueAt:now+7200000,state:'scheduled',mode:'notify',privacy:'friends',account:'creator'}),
            Object.assign({},base,{id:'p3',caption:'Auto scheduled',dueAt:now+10800000,state:'scheduled',mode:'auto',account:'creator'}),
            Object.assign({},base,{id:'p4',caption:'Posted video',dueAt:now-3600000,publishedAt:now-3500000,state:'published',mode:'auto',link:'https://www.tiktok.com/@creator/video/1',uploadMs:12000,account:'creator'})
          ];
          window.CueFrame.onNativeChange();
        }""")
        self.page.wait_for_timeout(80)
        self.assertEqual(4, self.page.locator(".post").count())
        card1 = self.page.locator(".post").nth(0)
        self.assertIn("42%", card1.inner_text())
        self.assertEqual(0, card1.locator(".act").count())
        card2 = self.page.locator(".post").nth(1)
        self.assertEqual(["Edit", "Open TikTok", "Cancel"], card2.locator(".act").all_text_contents())
        card3 = self.page.locator(".post").nth(2)
        self.assertEqual(["Edit", "Post now", "Cancel"], card3.locator(".act").all_text_contents())
        card4 = self.page.locator(".post").nth(3)
        self.assertIn("upload 12s", card4.inner_text())
        self.assertEqual(0, self.page.locator("[data-action='sync']").count())
        self.assertNotIn("Buffer", self.page.locator("#queue-list").inner_text())


if __name__ == "__main__":
    unittest.main()
