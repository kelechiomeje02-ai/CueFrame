import json
import logging
import math
import msvcrt
import os
import secrets
import subprocess
import sys
import threading
import webbrowser
from pathlib import Path
from uuid import uuid4

from flask import Flask, jsonify, render_template, request, send_file
from werkzeug.exceptions import HTTPException
from werkzeug.serving import make_server

from scheduler import Problem, Scheduler


HOST = "127.0.0.1"
PORT = 5271
ADDRESS = f"http://{HOST}:{PORT}"
MAX_VIDEO = 1024**3
FORMATS = {".mp4": "mov", ".mov": "mov", ".m4v": "mov", ".avi": "avi", ".webm": "webm"}


def clean_media(folder, name):
    for path in (folder / name, folder / (name + ".jpg")):
        try:
            path.unlink(missing_ok=True)
        except OSError:
            logging.warning("Could not remove local media %s", path.name)


def run_media_tool(command):
    return subprocess.run(command, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                          stderr=subprocess.DEVNULL, timeout=45, check=True,
                          creationflags=subprocess.CREATE_NO_WINDOW)


def inspect_video(path, filename):
    length = path.stat().st_size
    if not 0 < length <= MAX_VIDEO:
        raise Problem("Use a nonempty video no larger than 1 GB.")
    source = ["-v", "error", "-protocol_whitelist", "file", "-format_whitelist",
              "mov,mp4,m4a,3gp,3g2,mj2,matroska,webm,avi", "-i", str(path)]
    try:
        result = run_media_tool(["ffprobe", *source, "-select_streams", "V:0", "-show_entries",
                                 "stream=width,height,duration:format=format_name,duration", "-of", "json"])
        info = json.loads(result.stdout)
        stream = info["streams"][0]
        if FORMATS[path.suffix] not in info["format"]["format_name"].split(","):
            raise Problem("The file extension does not match the video format.")
        duration = float(info["format"].get("duration") or stream["duration"])
        if not math.isfinite(duration) or duration <= 0 or not stream["width"] or not stream["height"]:
            raise ValueError
    except FileNotFoundError:
        raise Problem("Install FFmpeg and FFprobe and restart CueFrame.", 503) from None
    except (subprocess.SubprocessError, ValueError, KeyError, IndexError, TypeError):
        raise Problem("Cannot read this video. Try exporting it as an H.264 MP4.") from None
    poster = Path(str(path) + ".jpg")
    try:
        run_media_tool(["ffmpeg", "-ss", str(min(1, duration / 4)), *source, "-map", "0:V:0",
                        "-frames:v", "1", "-vf", "scale=480:480:force_original_aspect_ratio=decrease",
                        "-q:v", "4", "-update", "1", str(poster)])
    except (subprocess.SubprocessError, FileNotFoundError):
        poster.unlink(missing_ok=True)
    return dict(media=path.name, filename=filename, bytes=length, duration=duration,
                poster=int(poster.exists() and poster.stat().st_size > 0))


def fields():
    data = request.get_json()
    if not isinstance(data, dict):
        raise Problem("Expected a JSON object.")
    return data


def revision(data):
    value = data.get("revision")
    if type(value) is not int or not 0 <= value <= 2**31:
        raise Problem("Invalid revision. Reload this post.")
    return value


def post_details(form):
    caption = form.get("caption", "").replace("\r\n", "\n").replace("\r", "\n").strip()
    units = len(caption.encode("utf-16-le")) // 2
    if units > 4000:
        raise Problem("Shorten the caption to 4,000 characters for TikTok.")
    privacy = form.get("privacy", "everyone")
    if privacy not in ("everyone", "friends", "private"):
        raise Problem("Check the selected privacy option.")
    due = form.get("due", "")
    if due and (not due.isdecimal() or len(due) > 11 or not 0 < int(due) < 32503680000):
        raise Problem("Choose a valid date and time.")
    return dict(caption=caption, privacy=privacy, due=int(due) if due else None)


def create_app(queue):
    app = Flask(__name__)
    app.config.update(MAX_CONTENT_LENGTH=MAX_VIDEO + 1024**2, MAX_FORM_PARTS=24)
    session_key = secrets.token_urlsafe(32)

    @app.before_request
    def protect():
        if request.host != f"{HOST}:{PORT}" or request.headers.get("Origin", ADDRESS) != ADDRESS:
            raise Problem("Open CueFrame from its local address.", 403)
        if request.headers.get("Sec-Fetch-Site") == "cross-site":
            raise Problem("Open CueFrame directly.", 403)
        if request.path.startswith("/api/") and request.headers.get("X-CueFrame") != session_key:
            raise Problem("CueFrame restarted. Reload this tab.", 403)
        if request.endpoint != "save_draft":
            request.max_content_length = 32 * 1024

    @app.after_request
    def protect_response(response):
        response.headers.update({
            "Content-Security-Policy": "default-src 'self'; img-src 'self' blob:; media-src 'self' blob:; "
                                       "frame-ancestors 'none'; object-src 'none'; base-uri 'none'; form-action 'self'",
            "X-Content-Type-Options": "nosniff",
            "Cross-Origin-Resource-Policy": "same-origin",
            "Referrer-Policy": "no-referrer",
            "Cache-Control": "no-store",
        })
        return response

    @app.errorhandler(Problem)
    def handle_input(error):
        return jsonify(error=str(error)), error.status

    @app.errorhandler(HTTPException)
    def handle_http(error):
        message = "Use a video no larger than 1 GB." if error.code == 413 else error.description
        return jsonify(error=message), error.code

    @app.errorhandler(Exception)
    def handle_failure(error):
        logging.exception("Could not process request")
        return jsonify(error="Could not complete this action. Check the queue before trying again."), 500

    @app.get("/")
    def index():
        return render_template("index.html", session_key=session_key)

    @app.get("/api/queue")
    def snapshot():
        return queue.snapshot()

    @app.post("/api/tiktok/check")
    def tiktok_check():
        return jsonify(tiktok=queue.start_session_check())

    @app.post("/api/tiktok/login")
    def tiktok_login():
        return jsonify(tiktok=queue.start_login()), 202

    @app.post("/api/tiktok/reset")
    def tiktok_reset():
        return jsonify(tiktok=queue.reset_tiktok())

    @app.get("/media/<uuid:identifier>/<kind>")
    def media(identifier, kind):
        post = queue.get(str(identifier))
        name = post["media"]
        if kind == "poster" and post["poster"]:
            name += ".jpg"
        elif kind != "video":
            raise Problem("Preview unavailable.", 404)
        path = queue.videos / name
        if not path.is_file():
            raise Problem("This local video is missing.", 404)
        return send_file(path, conditional=True)

    @app.post("/api/posts/<uuid:identifier>")
    def save_draft(identifier):
        form = request.form
        version = revision({"revision": form.get("revision", type=int)})
        details = post_details(form)
        files = request.files.getlist("video")
        if len(files) > 1:
            raise Problem("Choose one video per post.")
        video = None
        new_name = None
        try:
            if files:
                upload = files[0]
                filename = Path(upload.filename or "").name
                extension = Path(filename).suffix.lower()
                if extension not in FORMATS or len(filename) > 255:
                    raise Problem("Choose an MP4, MOV, M4V, WebM or AVI file.")
                new_name = uuid4().hex + extension
                path = queue.videos / new_name
                upload.save(path, buffer_size=1024**2)
                video = inspect_video(path, filename)
            saved, previous = queue.save(str(identifier), version, details, video)
        except Exception:
            if new_name:
                clean_media(queue.videos, new_name)
            raise
        if previous:
            clean_media(queue.videos, previous)
        return saved

    @app.post("/api/posts/<uuid:identifier>/schedule")
    def schedule(identifier):
        data = fields()
        return queue.enqueue(str(identifier), revision(data)), 202

    @app.post("/api/posts/<uuid:identifier>/cancel")
    def cancel(identifier):
        return queue.cancel(str(identifier), revision(fields()))

    @app.post("/api/posts/<uuid:identifier>/reopen")
    def reopen(identifier):
        data = fields()
        return queue.reopen(str(identifier), revision(data), data.get("checked") is True)

    @app.post("/api/posts/<uuid:identifier>/mark-posted")
    def mark_posted(identifier):
        data = fields()
        return queue.mark_posted(str(identifier), revision(data))

    @app.delete("/api/posts/<uuid:identifier>")
    def remove(identifier):
        data = fields()
        name = queue.remove(str(identifier), revision(data), data.get("reviewed") is True)
        clean_media(queue.videos, name)
        return "", 204

    return app


def main():
    folder = Path(os.environ["LOCALAPPDATA"]) / "CueFrame"
    folder.mkdir(parents=True, exist_ok=True)
    open_tab = "--no-browser" not in sys.argv
    with (folder / "instance.lock").open("a+b") as lock:
        try:
            msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        except OSError:
            if open_tab:
                webbrowser.open(ADDRESS)
            return
        logging.basicConfig(filename=folder / "cueframe.log", level=logging.WARNING,
                            format="%(asctime)s %(levelname)s %(message)s")
        queue = Scheduler(folder)
        try:
            server = make_server(HOST, PORT, create_app(queue), threaded=True)
        except OSError as error:
            print(f"CueFrame could not start on {ADDRESS}. Is port {PORT} already in use?\n{error}")
            raise SystemExit(1) from None
        threading.Thread(target=queue.run, daemon=True, name="CueFrame").start()
        print(f"CueFrame is running at {ADDRESS}\nKeep this window open until posts show Posted.")
        if open_tab:
            webbrowser.open(ADDRESS)
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass
        finally:
            server.server_close()


if __name__ == "__main__":
    main()
