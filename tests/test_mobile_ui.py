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
  const now = Date.now();
  window.__calls = [];
  window.__native = {
    posts: [], postingPlan: [], buffer: {connected:false, workspace:'', channelId:'', channelName:'', displayName:'', accountLabel:'', connecting:false, error:'', pendingChoice:false, channels:[]},
    account: {signedIn:true, handle:'creator', nickname:'Creator'},
    tags: ['friend.one','friend.two'],
    notificationsAllowed:true, exactAlarmsAllowed:true,
    tiktokInstalled:true, tiktokControlEnabled:false, tiktokControlConnected:false,
    overlayAllowed:false, tiktokControlReady:false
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
        tiktokInstalled:b.tiktokInstalled, tiktokControlEnabled:b.tiktokControlEnabled, tiktokControlConnected:b.tiktokControlConnected,
        overlayAllowed:b.overlayAllowed, tiktokControlReady:b.tiktokControlReady, version:'2.0.0', tags:b.tags,
        tiktokAccount:b.account, buffer:b.buffer, postingPlan:b.postingPlan, nextSlotAt:b.nextSlotAt || nextFor(b.postingPlan, null)});
    },
    previewNextSlot(id) { return JSON.stringify({ok:true, at:nextFor(window.__native.postingPlan, id || null)}); },
    savePlan(json) { const plan=JSON.parse(json); window.__calls.push({method:'savePlan', value:plan}); window.__native.postingPlan=plan; return JSON.stringify({ok:true}); },
    saveDraft(p) { window.__calls.push({method:'saveDraft', value:JSON.parse(p)}); return JSON.stringify({ok:true, postId:'draft-1'}); },
    schedulePost(p) { const data=JSON.parse(p); window.__calls.push({method:'schedulePost', value:data}); return JSON.stringify({ok:true, postId:'post-1', exact:true, staging:data.mode==='buffer'}); },
    autoPostNow(id) { window.__calls.push({method:'autoPostNow', value:id}); return JSON.stringify({ok:true}); },
    syncBuffer(id) { window.__calls.push({method:'syncBuffer', value:id}); return JSON.stringify({ok:true,pending:true}); },
    cancelSchedule(id) { window.__calls.push({method:'cancelSchedule', value:id}); return JSON.stringify({ok:true}); },
    deletePost(id) { window.__calls.push({method:'deletePost', value:id}); return JSON.stringify({ok:true}); },
    connectBuffer(token) { window.__calls.push({method:'connectBuffer', value:token}); return JSON.stringify({ok:true,pending:true}); },
    chooseBufferChannel(id) { window.__calls.push({method:'chooseBufferChannel', value:id}); return JSON.stringify({ok:true}); },
    disconnectBuffer() { window.__calls.push({method:'disconnectBuffer'}); return JSON.stringify({ok:true}); },
    openBufferApiSettings() { window.__calls.push({method:'openBufferApiSettings'}); return JSON.stringify({ok:true}); },
    openTikTokControlSettings() { return JSON.stringify({ok:true}); },
    requestNotifications() { return 'false'; }, openExactAlarmSettings() { return 'true'; },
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

    def test_plan_fills_next_slot_and_auto_payload_has_metadata(self):
        self.select = self.page.select_option
        self.select("#plan-day", "weekdays")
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

    def test_buffer_route_validation_and_staging(self):
        self.choose_video()
        self.page.fill("#caption", "Buffer route test #fyp")
        self.page.select_option("#mode", "buffer")
        self.page.click("#schedule-btn")
        self.page.wait_for_timeout(80)
        # Buffer is not connected, so the composer must explain that before calling native.
        self.assertIn("Connect Buffer Cloud", self.page.locator("#error").text_content())
        self.assertEqual(0, self.page.evaluate("window.__calls.length"))

        self.page.evaluate("""() => {
          const n=window.__native;
          n.buffer={connected:true,workspace:'My Workspace',channelId:'ch1',channelName:'creator',displayName:'Creator',accountLabel:'@creator',connecting:false,error:'',pendingChoice:false,channels:[]};
          window.CueFrame.onNativeChange();
        }""")
        self.page.wait_for_timeout(80)
        self.assertEqual("ON", self.page.locator("#buffer-badge").text_content())
        self.assertEqual("2,200", self.page.locator("#count-max").text_content())
        self.page.fill("#caption", "#one #two #three #four #five #six too many")
        self.page.click("#schedule-btn")
        self.page.wait_for_timeout(50)
        self.assertIn("up to 5 hashtags", self.page.locator("#error").text_content())
        self.page.fill("#caption", "Buffer route test #fyp")
        self.page.click("#schedule-btn")
        self.page.wait_for_timeout(80)
        call = self.last_call()
        self.assertEqual("buffer", call["value"]["mode"])
        self.assertTrue(call["value"]["useNextSlot"] is False)

    def test_queue_shows_routes_progress_and_route_specific_actions(self):
        self.page.evaluate("""() => {
          const n=window.__native, now=Date.now();
          const base={videoId:'v',videoName:'clip.mp4',videoSize:5242880,durationMs:15000,mime:'video/mp4',createdAt:now,privacy:'everyone'};
          n.posts=[
            Object.assign({},base,{id:'p1',caption:'Buffer uploading',dueAt:now+3600000,state:'staging',mode:'buffer',progress:42,message:'Uploading to Buffer… 42%',account:'@creator'}),
            Object.assign({},base,{id:'p2',caption:'Notify later',dueAt:now+7200000,state:'scheduled',mode:'notify',privacy:'friends',account:'creator'}),
            Object.assign({},base,{id:'p3',caption:'Buffer scheduled',dueAt:now+10800000,state:'scheduled',mode:'buffer',bufferRemoteId:'r1',remoteStatus:'scheduled',uploadMs:4300,message:'Upload complete.',account:'@creator'}),
            Object.assign({},base,{id:'p4',caption:'Posted video',dueAt:now-3600000,publishedAt:now-3500000,state:'published',mode:'auto',link:'https://www.tiktok.com/@creator/video/1',uploadMs:12000,account:'creator'})
          ];
          window.CueFrame.onNativeChange();
        }""")
        self.page.wait_for_timeout(80)
        self.assertEqual(4, self.page.locator(".post").count())
        card1 = self.page.locator(".post").nth(0)
        self.assertIn("Uploading to Buffer", card1.inner_text())
        self.assertIn("42%", card1.inner_text())
        self.assertEqual(0, card1.locator(".act").count())
        card2 = self.page.locator(".post").nth(1)
        self.assertEqual(["Edit", "Open TikTok", "Cancel"], card2.locator(".act").all_text_contents())
        card3 = self.page.locator(".post").nth(2)
        self.assertEqual(["Sync result", "Cancel"], card3.locator(".act").all_text_contents())
        self.assertIn("upload 4.3s", card3.inner_text())
        self.assertIn("Posted video", self.page.locator(".post").nth(3).inner_text())

    def test_buffer_connect_and_channel_choice_flow(self):
        self.page.fill("#buffer-token", "buf_test_secret")
        self.page.click("#buffer-connect-btn")
        self.page.wait_for_timeout(80)
        self.assertEqual("connectBuffer", self.last_call()["method"])
        self.assertEqual("buf_test_secret", self.last_call()["value"])
        # Simulate native finishing discovery with two channels, one requiring reconnect.
        self.page.evaluate("""() => {
          const n=window.__native;
          n.buffer={connected:false,workspace:'',channelId:'',channelName:'',displayName:'',accountLabel:'',connecting:false,error:'',pendingChoice:true,channels:[
            {id:'ch1',name:'creator',displayName:'Creator',workspace:'My Workspace',issue:''},
            {id:'ch2',name:'old',displayName:'Old',workspace:'My Workspace',issue:'Reconnect this TikTok channel in Buffer.'}
          ]};
          window.CueFrame.onNativeChange();
        }""")
        self.page.wait_for_timeout(80)
        self.assertIn("Choose a TikTok channel", self.page.locator("#buffer-title").text_content())
        self.assertEqual(2, self.page.locator("[data-buffer-channel]").count())
        self.assertTrue(self.page.locator("[data-buffer-channel='ch2']").is_disabled())
        self.page.click("#buffer-choose-btn")
        self.page.wait_for_timeout(50)
        self.assertEqual("chooseBufferChannel", self.last_call()["method"])
        self.assertEqual("ch1", self.last_call()["value"])


if __name__ == "__main__":
    unittest.main()
