"""In-memory stand-in for tiktok_poster.TikTokPoster used by the test-suite."""

from pathlib import Path

class FakePoster:
    """Records calls and simulates TikTok Studio answers.

    All behaviour is configured per instance so tests can set expected session
    states and posting results without launching Chrome.
    """

    def __init__(self, profile_dir=None):
        self.profile_dir = Path(profile_dir) if profile_dir else None

        self.check_results = [{"status": "connected", "account": "creator", "message": ""}]
        self.check_calls = 0

        self.login_result = {"status": "connected", "account": "creator", "message": ""}
        self.login_calls = 0
        self.login_statuses = []

        self.post_result = {
            "link": "https://www.tiktok.com/@creator/video/7280000000000000001",
            "note": "",
            "account": "creator",
        }
        self.post_calls = []
        self.post_error = None
        self.post_statuses = []
        self.post_hook = None

    # -- session -----------------------------------------------------------

    def check_session(self):
        self.check_calls += 1
        result = self.check_results[min(self.check_calls - 1, len(self.check_results) - 1)]
        if isinstance(result, Exception):
            raise result
        return dict(result)

    def login(self, on_status=None):
        self.login_calls += 1
        if on_status is not None:
            on_status({
                "status": "logging_in",
                "account": None,
                "message": "Chrome is open. Sign in to TikTok there.",
            })
            for payload in self.login_statuses:
                on_status(dict(payload))
        if isinstance(self.login_result, Exception):
            raise self.login_result
        return dict(self.login_result)

    # -- posting -----------------------------------------------------------

    def post(self, video_path, caption, privacy="everyone", expected_account=None, on_status=None):
        self.post_calls.append({
            "video": Path(video_path),
            "caption": caption,
            "privacy": privacy,
            "expected_account": expected_account,
        })
        if on_status is not None:
            for text in ("Uploading the video to TikTok…", "Posting to TikTok…"):
                self.post_statuses.append(text)
                on_status(text)
        if self.post_hook is not None:
            self.post_hook()
        if isinstance(self.post_error, BaseException):
            raise self.post_error
        return dict(self.post_result)
