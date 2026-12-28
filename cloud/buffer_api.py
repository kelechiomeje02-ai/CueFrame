"""Small Buffer public API client for CueFrame Cloud.

Uses Buffer's GraphQL API (personal API keys) and its tus upload service:
- https://developers.buffer.com/guides/posts-and-scheduling.md
- https://developers.buffer.com/guides/hosting-media.html

The caller supplies the user's Buffer key; this module never logs or returns it.
"""
from __future__ import annotations

import base64
import json
import os
import time
from datetime import datetime, timezone

import requests

API = "https://api.buffer.com"
UPLOADS = "https://uploads.buffer.com/uploads"
CHUNK = 48 * 1024 * 1024
MAX_VIDEO = 1024 * 1024 * 1024
TIMEOUT = (15, 300)

POST_FIELDS = "id channelId status schedulingType dueAt sentAt externalLink error { message }"
ORGANIZATIONS = "query Workspaces { account { organizations { id name } } }"
CHANNELS = (
    "query Profiles($org: OrganizationId!) { channels(input: {organizationId: $org}) { "
    "id name displayName service type isDisconnected isLocked isQueuePaused allowedActions } }"
)
CREATE = (
    "mutation Schedule($input: CreatePostInput!) { createPost(input: $input) { "
    "... on PostActionSuccess { post { " + POST_FIELDS + " } } "
    "... on MutationError { __typename message } } }"
)
STATUS = "query Status($id: PostId!) { post(input: {id: $id}) { " + POST_FIELDS + " } }"
DELETE = (
    "mutation Cancel($id: PostId!) { deletePost(input: {id: $id}) { "
    "... on DeletePostSuccess { id } ... on MutationError { message } } }"
)

UNCERTAIN_CODES = {"UNEXPECTED", "INTERNAL_SERVER_ERROR", "INTERNAL", "SERVICE_UNAVAILABLE",
                   "BAD_GATEWAY", "GATEWAY_TIMEOUT", "TIMEOUT"}


class BufferError(Exception):
    pass


class BufferUncertain(BufferError):
    """Buffer may have accepted a state-changing request; never retry it blindly."""


class BufferNotFound(BufferError):
    """Buffer definitively reported the object does not exist."""


def _redact(message: str, token: str) -> str:
    text = "" if message is None else str(message)
    if token:
        text = text.replace(token, "[hidden]")
    return text[:600]


def _error_detail(response: requests.Response) -> str:
    try:
        body = response.json()
    except Exception:
        return ""
    if not isinstance(body, dict):
        return ""
    if body.get("error"):
        return str(body["error"])
    if body.get("message"):
        return str(body["message"])
    errors = body.get("errors")
    if isinstance(errors, list) and errors and isinstance(errors[0], dict):
        return str(errors[0].get("message") or "")
    return ""


def _api_error(response: requests.Response, token: str) -> BufferError:
    detail = _error_detail(response)
    if detail == "insufficient_scope":
        detail = ("The Buffer API key is missing a required scope. Create a key with "
                  "account:read, posts:read, posts:write and assets:write.")
    if detail == "Access token is not valid":
        detail = "Buffer rejected the API key. Check it, or create a new key in Buffer."
    if not detail:
        detail = {
            400: "Buffer rejected a value in the request.",
            401: "Buffer rejected the API key. Check it, or create a new key in Buffer.",
            403: ("Buffer refused access. Check the key's account:read, posts:read, posts:write "
                  "and assets:write scopes and its channel access."),
            409: "Buffer's upload offset was out of date.",
            413: "This video is larger than Buffer will accept.",
            415: "Buffer does not support this video format. Try an H.264 MP4.",
            422: "Buffer could not process this video. Try exporting it as an H.264 MP4.",
            429: "Buffer is rate-limiting requests. Wait a moment and try again.",
        }.get(response.status_code, f"Buffer returned HTTP {response.status_code}.")
    if response.status_code in (401, 403):
        detail = _redact(detail, token)
    return BufferError(_redact(detail, token))


def _parse_object(text: str):
    try:
        value = json.loads(text)
        return value if isinstance(value, dict) else None
    except Exception:
        return None


def _retry_after(response: requests.Response, attempt: int) -> float:
    try:
        seconds = int(str(response.headers.get("Retry-After", "")).strip())
        if seconds > 0:
            return min(seconds, 30)
    except ValueError:
        pass
    return 1.5 * (attempt + 1)


def graphql(token: str, query: str, variables: dict | None = None, mutation: bool = False) -> dict:
    body = {"query": query}
    if variables:
        body["variables"] = variables
    headers = {
        "Authorization": f"Bearer {token}",
        "User-Agent": "CueFrameCloud/1.0",
        "Accept": "application/json",
        "Content-Type": "application/json; charset=utf-8",
    }
    response = None
    attempts = 1 if mutation else 3
    for attempt in range(attempts):
        try:
            response = requests.post(API, json=body, headers=headers, timeout=TIMEOUT,
                                     allow_redirects=False)
        except requests.RequestException:
            if mutation:
                raise BufferUncertain("Buffer did not confirm whether the change was applied. "
                                      "Check Buffer before trying again.") from None
            if attempt == attempts - 1:
                raise BufferError("Could not reach Buffer. Check the connection and try again.") from None
            time.sleep(1.0 * (attempt + 1))
            continue
        if response.status_code == 429 or response.status_code >= 500:
            if mutation:
                raise BufferUncertain("Buffer returned a server error during a state-changing "
                                      "request. Check Buffer before trying again.")
            if attempt == attempts - 1:
                raise _api_error(response, token) from None
            time.sleep(_retry_after(response, attempt))
            continue
        if response.status_code >= 400:
            raise _api_error(response, token)
        break
    if response is None:
        raise BufferError("Buffer did not respond.")
    payload = _parse_object(response.text)
    if payload is None:
        if mutation:
            raise BufferUncertain("Buffer returned an unreadable response to a state-changing request.")
        raise BufferError("Buffer returned an unreadable response.")
    errors = payload.get("errors")
    if isinstance(errors, list) and errors:
        first = errors[0] if isinstance(errors[0], dict) else {}
        message = str(first.get("message") or "")
        extensions = first.get("extensions") if isinstance(first.get("extensions"), dict) else {}
        code = str(extensions.get("code") or "")
        if code == "NOT_FOUND":
            raise BufferNotFound(_redact(message or "Buffer could not find that item.", token))
        if mutation and code in UNCERTAIN_CODES:
            raise BufferUncertain(_redact(message or "Buffer could not confirm whether the change was applied.", token))
        raise BufferError(_redact(message or "Buffer rejected the request.", token))
    data = payload.get("data")
    if not isinstance(data, dict):
        if mutation:
            raise BufferUncertain("Buffer did not confirm whether the change was applied.")
        raise BufferError("Buffer did not return the requested data.")
    return data


def channel_issue(channel: dict) -> str:
    if channel.get("isDisconnected"):
        return "Reconnect this TikTok channel in Buffer."
    if channel.get("isLocked"):
        return "This TikTok channel is locked in Buffer."
    if channel.get("isQueuePaused"):
        return "Resume this channel's queue in Buffer first."
    allowed = channel.get("allowedActions")
    if isinstance(allowed, list) and "scheduleUpdates" not in allowed:
        return "This Buffer account cannot schedule posts for that channel."
    return ""


def discover_channels(token: str) -> list[dict]:
    data = graphql(token, ORGANIZATIONS)
    account = data.get("account") if isinstance(data.get("account"), dict) else {}
    organizations = account.get("organizations")
    if not isinstance(organizations, list):
        raise BufferError("Buffer did not return any workspaces for this API key.")
    result = []
    for organization in organizations:
        if not isinstance(organization, dict):
            continue
        org_id = str(organization.get("id") or "")
        if not org_id:
            continue
        workspace = str(organization.get("name") or "")
        channels = graphql(token, CHANNELS, {"org": org_id}).get("channels")
        if not isinstance(channels, list):
            continue
        for channel in channels:
            if not isinstance(channel, dict):
                continue
            if str(channel.get("service") or "").lower() != "tiktok":
                continue
            channel_id = str(channel.get("id") or "")
            if not channel_id:
                continue
            result.append({
                "id": channel_id,
                "name": str(channel.get("name") or ""),
                "displayName": str(channel.get("displayName") or ""),
                "organizationId": org_id,
                "workspace": workspace,
                "issue": channel_issue(channel),
            })
    if not result:
        raise BufferError("No TikTok channel is connected to Buffer. Connect your TikTok in Buffer first, then try again.")
    return result


def _safe_filename(proposed: str) -> str:
    name = (proposed or "").replace("\\", "/")
    name = name.rsplit("/", 1)[-1]
    for bad in ("\r", "\n", "\x00"):
        name = name.replace(bad, "")
    name = name.strip()
    lower = name.lower()
    if not lower.endswith((".mp4", ".mov", ".m4v", ".avi", ".webm")):
        name = "video.mp4"
    if len(name) > 180:
        ext = name[name.rfind("."):]
        name = name[:max(1, 180 - len(ext))] + ext
    return name or "video.mp4"


def _asset_id(response: requests.Response) -> str:
    asset = _parse_object(response.text)
    if (asset is None or asset.get("type") != "video" or asset.get("status") != "ready"
            or not asset.get("id")):
        raise BufferError("Buffer did not confirm that the video is stored and ready.")
    return str(asset["id"])


def _head_offset(location: str, token: str) -> int:
    try:
        response = requests.head(location, headers={"Authorization": f"Bearer {token}",
                                                     "Tus-Resumable": "1.0.0"}, timeout=TIMEOUT)
        if response.status_code == 200:
            return int(response.headers.get("Upload-Offset", "-1"))
    except (requests.RequestException, ValueError):
        pass
    return -1


def upload_video(path: str, display_filename: str, token: str, organization_id: str) -> str:
    """Upload a local file to Buffer and return the ready asset id. The caller owns the file."""
    try:
        length = os.path.getsize(path)
    except OSError:
        raise BufferError("The video upload could not be read. Try again.") from None
    if length <= 0 or length > MAX_VIDEO:
        raise BufferError("Buffer requires a nonempty video no larger than 1 GB.")
    metadata = ("filename " + base64.b64encode(_safe_filename(display_filename).encode()).decode()
                + ",organizationId " + base64.b64encode(organization_id.encode()).decode())
    common = {"Authorization": f"Bearer {token}", "User-Agent": "CueFrameCloud/1.0",
              "Tus-Resumable": "1.0.0", "Upload-Length": str(length), "Upload-Metadata": metadata}
    with open(path, "rb") as handle:
        if length <= CHUNK:
            data = handle.read()
            headers = dict(common)
            headers["Content-Type"] = "application/offset+octet-stream"
            last = None
            for attempt in range(3):
                try:
                    last = requests.post(UPLOADS, headers=headers, data=data, timeout=TIMEOUT,
                                         allow_redirects=False)
                except requests.RequestException:
                    if attempt == 2:
                        raise BufferError("Could not reach Buffer while uploading the video. Try again.") from None
                    time.sleep(1.0 * (attempt + 1))
                    continue
                if last.status_code == 201:
                    return _asset_id(last)
                if last.status_code == 429 or last.status_code >= 500:
                    if attempt == 2:
                        raise _api_error(last, token) from None
                    time.sleep(_retry_after(last, attempt))
                    continue
                raise _api_error(last, token)
            raise BufferError("Buffer did not complete the video upload.")
        for run in range(2):
            try:
                init = requests.post(UPLOADS, headers=common, data=b"", timeout=TIMEOUT,
                                     allow_redirects=False)
                if init.status_code == 429 or init.status_code >= 500:
                    raise BufferError(_api_error(init, token).args[0])
                if init.status_code != 201:
                    raise _api_error(init, token)
                raw_location = init.headers.get("Location", "")
                if not raw_location:
                    raise BufferError("Buffer did not return an upload address.")
                from urllib.parse import urljoin, urlparse
                location = urljoin(UPLOADS + "/", raw_location)
                parsed = urlparse(location)
                if parsed.scheme != "https" or parsed.netloc != "uploads.buffer.com" or not parsed.path.startswith("/uploads/"):
                    raise BufferError("Buffer returned an invalid upload address.")
                offset = 0
                final = None
                while offset < length:
                    handle.seek(offset)
                    part = handle.read(min(CHUNK, length - offset))
                    advanced = False
                    for attempt in range(4):
                        headers = {"Authorization": f"Bearer {token}", "User-Agent": "CueFrameCloud/1.0",
                                   "Tus-Resumable": "1.0.0", "Content-Type": "application/offset+octet-stream",
                                   "Upload-Offset": str(offset)}
                        try:
                            result = requests.patch(location, headers=headers, data=part, timeout=TIMEOUT,
                                                    allow_redirects=False)
                        except requests.RequestException:
                            if attempt == 3:
                                raise BufferError("Could not reach Buffer while uploading the video. Try again.")
                            remote = _head_offset(location, token)
                            if offset < remote <= offset + len(part):
                                offset = remote
                                advanced = True
                                break
                            time.sleep(1.0 * (attempt + 1))
                            continue
                        final_part = offset + len(part) >= length
                        if (final_part and result.status_code == 200) or (not final_part and result.status_code == 204):
                            offset += len(part)
                            if final_part:
                                final = result
                            advanced = True
                            break
                        if result.status_code == 429 or result.status_code >= 500:
                            if attempt == 3:
                                raise BufferError("The video upload was interrupted repeatedly. Try again.")
                            time.sleep(_retry_after(result, attempt))
                            continue
                        raise _api_error(result, token)
                    if not advanced:
                        raise BufferError("The video upload was interrupted repeatedly. Try again.")
                if final is None:
                    raise BufferError("Buffer did not complete the video upload.")
                return _asset_id(final)
            except BufferError:
                if run == 1:
                    raise
                continue
    raise BufferError("Buffer did not complete the video upload.")


def _due_iso(due_ms: int) -> str:
    dt = datetime.fromtimestamp(due_ms / 1000.0, tz=timezone.utc)
    return dt.isoformat(timespec="milliseconds").replace("+00:00", "Z")


def create_post(token: str, channel_id: str, caption: str, due_ms: int, asset_id: str) -> dict:
    variables = {"input": {
        "channelId": channel_id,
        "assets": [{"video": {"id": asset_id}}],
        "text": caption or "",
        "mode": "customScheduled",
        "schedulingType": "automatic",
        "dueAt": _due_iso(due_ms),
        "saveToDraft": False,
        "needsApproval": False,
        "metadata": {"tiktok": {
            "isAiGenerated": False,
            "isBrandedContent": False,
            "isBrandOrganic": False,
        }},
    }}
    data = graphql(token, CREATE, variables, mutation=True)
    result = data.get("createPost")
    if not isinstance(result, dict):
        raise BufferUncertain("Buffer did not confirm whether the post was scheduled. Check Buffer before trying again.")
    message = str(result.get("message") or "")
    if message:
        kind = str(result.get("__typename") or "")
        safe = _redact(message, token)
        if kind in ("UnexpectedError", "RestProxyError"):
            raise BufferUncertain(safe)
        raise BufferError(safe)
    post = result.get("post")
    if not isinstance(post, dict) or not post.get("id"):
        raise BufferUncertain("Buffer did not return a post ID. Check Buffer before trying again.")
    return post


def get_post(token: str, post_id: str) -> dict:
    data = graphql(token, STATUS, {"id": post_id})
    post = data.get("post")
    if not isinstance(post, dict) or str(post.get("id") or "") != post_id:
        raise BufferNotFound("Buffer no longer lists this post. It may have been removed there.")
    return post


def delete_post(token: str, post_id: str) -> None:
    data = graphql(token, DELETE, {"id": post_id}, mutation=True)
    result = data.get("deletePost")
    if not isinstance(result, dict) or str(result.get("id") or "") != post_id:
        message = "" if not isinstance(result, dict) else str(result.get("message") or "")
        raise BufferError(_redact(message or "Buffer did not confirm the cancellation.", token))


def remote_error(remote: dict) -> str:
    error = remote.get("error") if isinstance(remote.get("error"), dict) else {}
    return str(error.get("message") or "")


def map_status(remote: dict) -> tuple[str, str]:
    """Return (queue state, message) for a Buffer post status."""
    raw = str(remote.get("status") or "").lower()
    if raw in ("sent", "published", "complete", "completed"):
        return "posted", "Buffer has sent this to TikTok. TikTok may still be processing visibility."
    if raw in ("error", "failed"):
        return "failed", remote_error(remote) or "Buffer reported that this post failed."
    if raw in ("scheduled", "sending", "processing", "publishing", "pending", "queued"):
        return "scheduled", "Scheduled in Buffer."
    return "review", f"Buffer reports status \u201c{raw or 'unknown'}\u201d. Check Buffer before retrying."
