"""Post to TikTok by driving TikTok Studio in Google Chrome.

CueFrame keeps its own persistent Chrome profile (under the app's data folder).
It never touches the user's everyday Chrome profile.  Any TikTok account can
connect; the signed-in handle is read from TikTok and verified before anything
is uploaded or posted.
"""

from __future__ import annotations

import logging
import os
import time
from contextlib import contextmanager
from pathlib import Path

HOME_URL = "https://www.tiktok.com/"
LOGIN_URL = "https://www.tiktok.com/login"
UPLOAD_URL = "https://www.tiktok.com/tiktokstudio/upload"
CONTENT_URL = "https://www.tiktok.com/tiktokstudio/content"

# Values shown in TikTok Studio's "Who can see this post" menu.
VISIBILITY = {"everyone": "Everyone", "friends": "Friends", "private": "Only you"}

# TikTok Studio shows a product tour (react-joyride) that blocks clicks and
# keeps reappearing; neutralise its overlay in this automation browser.
JOYRIDE_CSS = (
    "#react-joyride-portal, .react-joyride__overlay, .react-joyride__tooltip "
    "{ display: none !important; pointer-events: none !important; }"
)

# The current signed-in TikTok account (if any) is in the universal data block.
ACCOUNT_SCRIPT = """
() => {
  try {
    const element = document.querySelector('#__UNIVERSAL_DATA_FOR_REHYDRATION__');
    if (!element) return null;
    const data = JSON.parse(element.textContent);
    const scope = data && data.__DEFAULT_SCOPE__;
    const context = scope && scope['webapp.app-context'];
    const user = context && context.user;
    if (user && user.uniqueId) {
      return {uniqueId: String(user.uniqueId), nickname: user.nickName || ''};
    }
  } catch (error) { return null; }
  return null;
}
"""

ROW_TEXT_SCRIPT = """
e => {
  let p = e;
  for (let i = 0; i < 14 && p; i++) {
    if (p.getAttribute && p.getAttribute('data-tt') === 'components_RowLayout_FlexRow') {
      return p.innerText || '';
    }
    p = p.parentElement;
  }
  return '';
}
"""


class TikTokError(Exception):
    """Something went wrong while talking to TikTok."""


class NotConnected(TikTokError):
    """TikTok is not signed in, or the session expired."""


class WrongAccount(TikTokError):
    """TikTok is signed in as a different account than the post was queued for."""

    def __init__(self, account, expected):
        self.account = account
        self.expected = expected
        super().__init__(
            f"TikTok is now signed in as @{account}, but this post was scheduled for @{expected}. "
            f"Sign in as @{expected} and retry."
        )


class PostFailed(TikTokError):
    """Nothing was posted; it is safe to retry."""


class PostUncertain(TikTokError):
    """The Post action was started but TikTok did not confirm the result."""


def find_chrome():
    """Return the path to Google Chrome, or raise a readable TikTokError."""
    configured = os.environ.get("CUEFRAME_CHROME")
    candidates = [configured] if configured else []
    for root_name in ("ProgramFiles", "ProgramFiles(x86)", "LOCALAPPDATA"):
        root = os.environ.get(root_name)
        if root:
            candidates.append(str(Path(root) / "Google" / "Chrome" / "Application" / "chrome.exe"))
    for candidate in candidates:
        if candidate and Path(candidate).is_file():
            return candidate
    raise TikTokError(
        "Google Chrome was not found on this PC. Install Chrome, then try again."
    )


class TikTokPoster:
    """Headless (or headed for login) TikTok Studio automation."""

    def __init__(self, profile_dir, chrome_path=None, headless=True):
        self.profile_dir = Path(profile_dir)
        self.chrome_path = chrome_path
        self.headless = bool(headless)

    # ── browser plumbing ────────────────────────────────────────────────

    @contextmanager
    def _browser(self, headless):
        try:
            from playwright.sync_api import Error as PlaywrightError
            from playwright.sync_api import sync_playwright
        except ImportError:
            raise TikTokError(
                "Playwright is not installed. Run setup.bat, then start CueFrame again."
            ) from None

        chrome = self.chrome_path or find_chrome()
        self.profile_dir.mkdir(parents=True, exist_ok=True)
        playwright = sync_playwright().start()
        context = None
        try:
            try:
                context = playwright.chromium.launch_persistent_context(
                    str(self.profile_dir),
                    executable_path=chrome,
                    headless=headless,
                    args=[
                        "--disable-blink-features=AutomationControlled",
                        "--no-first-run",
                        "--no-default-browser-check",
                    ],
                    viewport={"width": 1280, "height": 900},
                    locale="en-US",
                )
            except PlaywrightError as error:
                text = str(error)
                if any(marker in text for marker in ("ProcessSingleton", "SingletonLock", "already in use", "already running")):
                    raise TikTokError(
                        "CueFrame's Chrome profile is already open. Close the CueFrame Chrome window and try again."
                    ) from None
                raise TikTokError(
                    "Could not open Google Chrome for TikTok. Check that Chrome is installed and try again."
                ) from None
            yield context
        finally:
            if context is not None:
                try:
                    context.close()
                except Exception:
                    pass
            try:
                playwright.stop()
            except Exception:
                pass

    @staticmethod
    def _page(context):
        return context.pages[0] if context.pages else context.new_page()

    @staticmethod
    def _safe_body(page):
        try:
            return page.locator("body").inner_text(timeout=4000)
        except Exception:
            return ""

    @staticmethod
    def _safe_text(locator):
        try:
            return locator.inner_text(timeout=3000)
        except Exception:
            return ""

    @staticmethod
    def _user_on(page):
        try:
            return page.evaluate(ACCOUNT_SCRIPT)
        except Exception:
            return None

    @staticmethod
    def _is_login_url(url):
        return "/login" in (url or "")

    def _first_user(self, context):
        for page in reversed(list(context.pages)):
            if page.is_closed():
                continue
            user = self._user_on(page)
            if user and user.get("uniqueId"):
                return user
        return None

    def _verify_account(self, user, expected=None):
        if not user:
            raise NotConnected("TikTok is not signed in. Connect TikTok in CueFrame and try again.")
        account = user.get("uniqueId") or ""
        if expected and account.lower() != str(expected).lower():
            raise WrongAccount(account, expected)
        return account

    # ── session check ───────────────────────────────────────────────────

    def check_session(self):
        """Return {status, account, message}; never raises for expected states."""
        try:
            with self._browser(headless=self.headless) as context:
                page = self._page(context)
                try:
                    page.goto(HOME_URL, wait_until="domcontentloaded", timeout=90000)
                except Exception:
                    raise TikTokError(
                        "TikTok did not load. Check your internet connection and try again."
                    ) from None
                page.wait_for_timeout(3500)
                user = self._user_on(page)
                if not user:
                    # A logged-out home page has no user object. Confirm via the
                    # Studio upload page, which redirects to /login when signed out.
                    try:
                        page.goto(UPLOAD_URL, wait_until="domcontentloaded", timeout=90000)
                        page.wait_for_timeout(1800)
                    except Exception:
                        pass
                    if self._is_login_url(page.url):
                        return {
                            "status": "not_connected",
                            "account": None,
                            "message": "TikTok is not signed in. Connect TikTok in CueFrame to post.",
                        }
                    user = self._user_on(page)
                if not user:
                    return {
                        "status": "error",
                        "account": None,
                        "message": "TikTok loaded, but CueFrame could not read the signed-in account. Try Check connection again.",
                    }
                account = user.get("uniqueId") or ""
                if not account:
                    return {
                        "status": "error",
                        "account": None,
                        "message": "TikTok loaded, but CueFrame could not read the signed-in account. Try Check connection again.",
                    }
                return {"status": "connected", "account": account, "message": ""}
        except TikTokError as error:
            return {"status": "error", "account": None, "message": str(error)}
        except Exception:
            logging.exception("TikTok session check failed")
            return {
                "status": "error",
                "account": None,
                "message": "Could not check the TikTok connection. Try Check connection again.",
            }

    # ── interactive login ───────────────────────────────────────────────

    def login(self, on_status=None, timeout=600):
        """Open a visible Chrome window on TikTok's login page and wait for a
        TikTok account to sign in.  on_status receives status dicts.
        """
        def report(payload):
            if on_status is not None:
                try:
                    on_status(payload)
                except Exception:
                    logging.exception("TikTok login status callback failed")

        deadline = time.time() + timeout
        try:
            with self._browser(headless=False) as context:
                page = self._page(context)
                try:
                    page.goto(LOGIN_URL, wait_until="domcontentloaded", timeout=90000)
                except Exception:
                    raise TikTokError(
                        "TikTok's login page did not load. Check your internet connection and try again."
                    ) from None
                report({
                    "status": "logging_in",
                    "account": None,
                    "message": "Chrome is open. Sign in to TikTok there.",
                })
                while time.time() < deadline:
                    try:
                        pages = [item for item in context.pages if not item.is_closed()]
                    except Exception:
                        pages = []
                    if not pages:
                        return {
                            "status": "not_connected",
                            "account": None,
                            "message": "The TikTok login window was closed before sign-in finished.",
                        }
                    user = self._first_user(context)
                    if user and user.get("uniqueId"):
                        return {"status": "connected", "account": user["uniqueId"], "message": ""}
                    time.sleep(2)
                return {
                    "status": "not_connected",
                    "account": None,
                    "message": "The login window timed out. Click Connect TikTok to try again.",
                }
        except TikTokError as error:
            return {"status": "error", "account": None, "message": str(error)}
        except Exception:
            logging.exception("TikTok login failed")
            return {
                "status": "error",
                "account": None,
                "message": "Could not open the TikTok login window. Close any CueFrame Chrome window and try again.",
            }

    # ── posting ─────────────────────────────────────────────────────────

    def _wait_for_upload(self, page, timeout=240):
        deadline = time.time() + timeout
        while time.time() < deadline:
            body = self._safe_body(page)
            if "Turn on automatic content checks?" in body:
                buttons = page.get_by_role("button", name="Cancel", exact=True)
                for index in range(buttons.count() - 1, -1, -1):
                    try:
                        if buttons.nth(index).is_visible():
                            buttons.nth(index).click()
                            page.wait_for_timeout(500)
                            break
                    except Exception:
                        pass
            holder = page.locator('[data-e2e="upload_status_container"]')
            status = self._safe_text(holder) if holder.count() else ""
            lowered = status.lower()
            if "uploaded" in lowered and "uploading" not in lowered and "left" not in lowered:
                return True
            page.wait_for_timeout(1500)
        raise PostFailed(
            "TikTok did not finish receiving the video in time. Check your connection and try again."
        )

    @staticmethod
    def _caption_matches(text, caption):
        return " ".join((text or "").split()) == " ".join((caption or "").split())

    def _fill_caption(self, page, caption):
        editor = page.locator("div.public-DraftEditor-content").first
        editor.wait_for(state="visible", timeout=20000)
        for attempt in range(2):
            try:
                editor.fill(caption)
            except Exception:
                # Fallback for a stubborn editor: clear it by keyboard, then type.
                editor.click()
                page.keyboard.press("Control+A")
                page.keyboard.press("Backspace")
                lines = caption.split("\n")
                for index, line in enumerate(lines):
                    if line:
                        page.keyboard.insert_text(line)
                    if index < len(lines) - 1:
                        page.keyboard.press("Shift+Enter")
            page.wait_for_timeout(500)
            text = self._safe_text(editor)
            if self._caption_matches(text, caption):
                return text
            logging.warning(
                "Caption did not stick (attempt %s): wanted %r, got %r",
                attempt + 1, caption[:80], text[:80],
            )
        raise PostFailed("Could not write the caption into TikTok. Nothing was posted; try again.")

    def _set_visibility(self, page, wanted):
        label = VISIBILITY.get(wanted or "everyone", "Everyone")
        holder = page.locator('[data-e2e="video_visibility_container"]').first
        if not holder.count():
            return False
        current = self._safe_text(holder)
        if label in current:
            return True
        trigger = holder.locator("button, [role=button], [tabindex]").first
        try:
            trigger.click()
        except Exception:
            return False
        page.wait_for_timeout(700)
        clicked = False
        options = page.locator("li, [role=option], [role=menuitem], [role=radio]")
        for index in range(options.count() - 1, -1, -1):
            try:
                text = options.nth(index).inner_text(timeout=1000).strip()
                if text.startswith(label) and options.nth(index).is_visible():
                    options.nth(index).click()
                    clicked = True
                    break
            except Exception:
                pass
        if not clicked:
            exact = page.get_by_text(label, exact=True)
            for index in range(exact.count() - 1, -1, -1):
                try:
                    if exact.nth(index).is_visible():
                        exact.nth(index).click()
                        clicked = True
                        break
                except Exception:
                    pass
        page.wait_for_timeout(600)
        return clicked and label in self._safe_text(holder)

    def post(self, video_path, caption, privacy="everyone", expected_account=None, on_status=None):
        """Upload, caption and post a video to TikTok Studio.

        If expected_account is given, the signed-in TikTok handle must match it.
        Returns {'link': str|None, 'note': str, 'account': str}.  Raises
        NotConnected / WrongAccount / PostFailed / PostUncertain.
        """
        video = Path(video_path)
        if not video.is_file():
            raise PostFailed("The saved video is missing from CueFrame's videos folder.")

        def report(text):
            if on_status is not None:
                try:
                    on_status(text)
                except Exception:
                    logging.exception("TikTok posting status callback failed")

        try:
            context_manager = self._browser(headless=self.headless)
            context = context_manager.__enter__()
        except TikTokError as error:
            raise PostFailed(str(error)) from None

        clicked_post = False
        try:
            page = self._page(context)
            report("Checking the TikTok account…")
            try:
                page.goto(HOME_URL, wait_until="domcontentloaded", timeout=90000)
            except Exception:
                raise PostFailed("TikTok did not load. Check your internet connection and try again.") from None
            page.wait_for_timeout(3500)
            user = self._user_on(page)
            if not user:
                # Home may not render for a signed-out session; confirm on upload.
                try:
                    page.goto(UPLOAD_URL, wait_until="domcontentloaded", timeout=90000)
                    page.wait_for_timeout(1500)
                except Exception:
                    pass
                if self._is_login_url(page.url):
                    raise NotConnected("TikTok is not signed in. Connect TikTok in CueFrame and try again.")
                user = self._user_on(page)
            account = self._verify_account(user, expected_account)

            report("Opening TikTok Studio…")
            try:
                page.goto(UPLOAD_URL, wait_until="domcontentloaded", timeout=90000)
            except Exception:
                raise PostFailed("TikTok Studio did not load. Check your connection and try again.") from None
            page.wait_for_timeout(3000)
            try:
                page.add_style_tag(content=JOYRIDE_CSS)
            except Exception:
                pass

            file_input = page.locator("input[type=file]").first
            try:
                file_input.wait_for(state="attached", timeout=25000)
            except Exception:
                if self._is_login_url(page.url):
                    raise NotConnected("TikTok is not signed in. Connect TikTok in CueFrame and try again.") from None
                raise PostFailed("TikTok Studio's upload box did not appear. Try again.") from None
            file_input.set_input_files(str(video))

            report("Uploading the video to TikTok…")
            self._wait_for_upload(page)
            try:
                page.add_style_tag(content=JOYRIDE_CSS)
            except Exception:
                pass

            report("Writing the caption…")
            self._fill_caption(page, caption)

            report("Setting who can see the post…")
            if not self._set_visibility(page, privacy):
                label = VISIBILITY.get(privacy or "everyone", "Everyone")
                raise PostFailed(f"Could not set TikTok visibility to “{label}”. Nothing was posted.")
            current_caption = self._safe_text(page.locator("div.public-DraftEditor-content").first)
            if not self._caption_matches(current_caption, caption):
                raise PostFailed("TikTok lost the caption before posting. Nothing was posted; try again.")

            button = page.locator('[data-e2e="post_video_button"]').first
            button.wait_for(state="visible", timeout=20000)
            ready_deadline = time.time() + 30
            while time.time() < ready_deadline and button.is_disabled():
                page.wait_for_timeout(500)
            if button.is_disabled():
                raise PostFailed("TikTok is not ready to publish this video yet. Try again.")

            report("Posting to TikTok…")
            button.click()
            clicked_post = True

            report("Confirming on TikTok…")
            deadline = time.time() + 120
            while time.time() < deadline:
                page.wait_for_timeout(1200)
                if self._is_login_url(page.url):
                    raise NotConnected("TikTok asked you to sign in again. Connect TikTok and retry.")
                if "/tiktokstudio/content" in page.url:
                    break
                text = self._safe_body(page).lower()
                if any(phrase in text for phrase in (
                    "couldn't post", "couldn't upload", "something went wrong", "failed to post",
                )):
                    raise PostFailed("TikTok reported that the post failed. Nothing was published; try again.")
            else:
                raise PostUncertain(
                    "TikTok did not confirm the post in time. Check your TikTok profile before trying again."
                )

            link = None
            note = ""
            needle = " ".join((caption or "").split())[:32].strip().lower()
            if needle:
                # Only link the row whose text matches this post's caption; the
                # Studio list can show old rows before the new one renders.
                content_deadline = time.time() + 75
                matched = False
                while time.time() < content_deadline:
                    anchors = page.locator("a[href*='/video/']")
                    for index in range(min(anchors.count(), 30)):
                        anchor = anchors.nth(index)
                        try:
                            href = anchor.get_attribute("href")
                            if not href:
                                continue
                            row_text = " ".join(anchor.evaluate(ROW_TEXT_SCRIPT).split()).lower()
                            if needle not in row_text:
                                continue
                            link = href if href.startswith("http") else "https://www.tiktok.com" + href
                            if "under review" in row_text:
                                note = "TikTok is reviewing this post before it is public."
                            matched = True
                            break
                        except Exception:
                            continue
                    if matched:
                        break
                    page.wait_for_timeout(1200)
                if not matched:
                    raise PostUncertain(
                        "TikTok did not show the new post in Studio. Check your TikTok profile before trying again."
                    )
            return {"link": link, "note": note, "account": account}

        except (NotConnected, WrongAccount, PostFailed, PostUncertain):
            raise
        except Exception:
            logging.exception("TikTok posting flow failed")
            if clicked_post:
                raise PostUncertain(
                    "CueFrame lost track after clicking Post. Check your TikTok profile before trying again."
                ) from None
            raise PostFailed(
                "CueFrame could not prepare the post in TikTok. Nothing was posted; try again."
            ) from None
        finally:
            try:
                context_manager.__exit__(None, None, None)
            except Exception:
                pass
