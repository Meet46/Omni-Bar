#!/usr/bin/env python3
"""
Omni-Bar Windows receiver
Receives text from the Omni-Bar Android app and puts it on the Windows clipboard.

Run:   python omni_windows_receiver.py 4821        (4821 = the PIN shown in the app)
Optional port:  python omni_windows_receiver.py 4821 8765
The PIN and port are remembered (%APPDATA%\\Omni-Bar\\receiver.json): next time a plain
`python omni_windows_receiver.py` (or double-clicking it) uses them again.

First time on a laptop:  python omni_windows_receiver.py --install 4821 8765
(sets it to start by itself with Windows and starts it; --uninstall undoes that).

Hands-free (receiver 5.2+): start it hidden with pythonw.exe (no window) from the Startup folder;
it shows an Omni-Bar icon next to the clock: indigo = on (PIN, address; Stop, Restart), grey =
off (Start). It writes what it would print to %APPDATA%\\Omni-Bar\\receiver.log. Only one runs
at a time. --keepalive (for a Task Scheduler task every few minutes): starts it if it isn't
running at all. Also used: --wait (a restart waits for the old one to go).

Built-in modules only. No pip install needed.

Listens on IPv4 and IPv6 (an iPhone hotspot gives phones IPv6 only) and answers the phone's
"Find my laptop" call ("OMNI?" over UDP on the same port) with where to reach it (no PIN).

Endpoints (all need header X-Omni-Pin):
  GET  /ping            -> {"ok": true, "host": "..."}
  POST /clip  {"text"}  -> phone -> PC clipboard
  POST /clip/image      -> raw JPEG / PNG body (up to 30 MB): saved in Pictures\\Omni-Bar and put
                           on the clipboard as a picture (and as that file)  {"ok", "message", "saved"}
                           With header X-Omni-Open: 1 (v6, Fling) it opens on screen at once and
                           goes on the clipboard in the background; it may be any common type (JPEG,
                           PNG, WebP, HEIC, AVIF, GIF) up to 64 MB, kept as sent, and X-Omni-Name
                           (URL-encoded) keeps the photo's own file name (v6.2).
  GET  /pull            -> PC clipboard -> phone  {"ok": true, "text": "..."}
                           With header X-Omni-Accept-Image: 1 and no text on the clipboard, a picture
                           (snip, copied picture, or one copied .png/.jpg file) comes back as image/png
                           or image/jpeg bytes instead.
  POST /cmd   {"cmd", "arg"}  -> allow-listed laptop actions: lock, open, search, and (v6, Fling)
                                 youtube with arg {"title", "channel", "seconds", "music"}: finds
                                 that video and opens it at that second
  POST /cmd   {"cmd":"unlock", "ts", "nonce", "mac"}
                              -> forwarded to the Omni-Bar login plugin (it checks the signature)
  GET  /lockstate       -> {"ok": true, "locked": bool, "unlock_ready": bool}  (only reads)
  GET  /catch[?pause=1] -> Fling's catch (v6.3): what's in the laptop's front window
                           {"ok", "kind": "video"|"page"|"picture", "app", "title", "thumb" (JPEG
                           base64), "url", "seconds", "paused", "name", "size", "original"};
                           409 when the laptop is locked. pause=1 presses YouTube's Pause.
  GET  /catch/file      -> the caught picture's bytes (a photo's own file, or the window as PNG)
  POST /ghost/start {"app"}    -> opens the Ghost Keyboard window  {"ok", "session"}
  GET  /ghost/poll?session=N&since=K  -> waits up to 20 s for new text
                                         {"ok", "seq", "text", "done", "send", "send_text"}
  POST /ghost/stop  {"session"}       -> closes the Ghost Keyboard window
  POST /ghost/sent  {"session", "send", "ok", "cleared", "message"}
                                      -> the phone's answer to Enter (sent or not)

Ghost Keyboard only sends what you type INSIDE its own small window.
It never listens to the rest of your keyboard.
In its window: Enter = send (the phone taps the app's Send button),
Shift+Enter = new line, Esc = finish.
"""
import hmac
import json
import os
import random
import re
import socket
import subprocess
import sys
import threading
import queue
import time
import urllib.parse
import urllib.request
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

APP_DIR = os.path.join(os.environ.get("APPDATA") or os.path.expanduser("~"), "Omni-Bar")
SETTINGS_FILE = os.path.join(APP_DIR, "receiver.json")   # the PIN and port, remembered
LOG_FILE = os.path.join(APP_DIR, "receiver.log")          # what it prints, when started hidden
FLAGS = {a for a in sys.argv[1:] if a.startswith("--")}
ARGS = [a for a in sys.argv[1:] if not a.startswith("--")]
DEFAULT_PORT = 8765


def load_settings():
    """PIN and port: from the command line, else the ones remembered from last time, else a new
    random PIN. Also returns the remembered ones ({} if none)."""
    saved = {}
    try:
        with open(SETTINGS_FILE, encoding="utf-8") as f:
            saved = json.load(f)
        if not isinstance(saved, dict):
            saved = {}
    except (OSError, ValueError):
        pass
    pin = ARGS[0] if ARGS else str(saved.get("pin") or f"{random.randint(0, 9999):04d}")
    try:
        port = int(ARGS[1]) if len(ARGS) > 1 else int(saved.get("port") or DEFAULT_PORT)
    except ValueError:
        port = DEFAULT_PORT
    return pin, port, saved


def save_settings():
    """Remembers the PIN and port, so a plain start (or a double-click) uses them again."""
    if SAVED.get("pin") == PIN and SAVED.get("port") == PORT:
        return
    try:
        os.makedirs(APP_DIR, exist_ok=True)
        with open(SETTINGS_FILE, "w", encoding="utf-8") as f:
            json.dump({"pin": PIN, "port": PORT}, f)
    except OSError as e:
        print(f"Could not remember the PIN: {e}")


PIN, PORT, SAVED = load_settings()
MAX_BYTES = 1_000_000  # 1 MB of text is plenty


def local_ip():
    """Find the laptop's Wi-Fi/LAN IPv4. No packets are actually sent."""
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))
        return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"
    finally:
        s.close()


def set_clipboard(text):
    """Put Unicode text (₹, emoji, Hindi...) on the Windows clipboard."""
    if os.environ.get("OMNI_FAKE_CLIP"):  # test mode on non-Windows machines
        with open(os.environ["OMNI_FAKE_CLIP"], "w", encoding="utf-8") as f:
            f.write(text)
        return
    # Windows' own clipboard calls (clip.exe kept its byte-order mark, an invisible U+FEFF that
    # got pasted in front of every beam).
    import ctypes
    from ctypes import wintypes
    user32 = ctypes.WinDLL("user32", use_last_error=True)
    kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel32.GlobalAlloc.argtypes = [wintypes.UINT, ctypes.c_size_t]
    kernel32.GlobalAlloc.restype = wintypes.HGLOBAL
    kernel32.GlobalLock.argtypes = [wintypes.HGLOBAL]
    kernel32.GlobalLock.restype = wintypes.LPVOID
    kernel32.GlobalUnlock.argtypes = [wintypes.HGLOBAL]
    kernel32.GlobalFree.argtypes = [wintypes.HGLOBAL]
    user32.OpenClipboard.argtypes = [wintypes.HWND]
    user32.SetClipboardData.argtypes = [wintypes.UINT, wintypes.HANDLE]
    user32.SetClipboardData.restype = wintypes.HANDLE
    CF_UNICODETEXT, GMEM_MOVEABLE = 13, 0x0002
    data = text.encode("utf-16-le") + b"\x00\x00"
    for _ in range(10):  # another app may hold the clipboard for a moment
        if user32.OpenClipboard(None):
            break
        time.sleep(0.05)
    else:
        raise OSError("the clipboard is busy")
    try:
        user32.EmptyClipboard()
        handle = kernel32.GlobalAlloc(GMEM_MOVEABLE, len(data))
        if not handle:
            raise OSError("out of memory for the clipboard")
        pointer = kernel32.GlobalLock(handle)
        ctypes.memmove(pointer, data, len(data))
        kernel32.GlobalUnlock(handle)
        if not user32.SetClipboardData(CF_UNICODETEXT, handle):
            kernel32.GlobalFree(handle)
            raise OSError(f"SetClipboardData failed ({ctypes.get_last_error()})")
    finally:
        user32.CloseClipboard()


def get_clipboard():
    """Read Unicode text from the Windows clipboard. Returns "" if it holds no text."""
    if os.environ.get("OMNI_FAKE_CLIP"):
        try:
            with open(os.environ["OMNI_FAKE_CLIP"], encoding="utf-8") as f:
                return f.read()
        except FileNotFoundError:
            return ""
    ps = ("[Console]::OutputEncoding = [System.Text.Encoding]::UTF8; "
          "$t = Get-Clipboard -Raw; if ($t) { [Console]::Out.Write($t) }")
    result = subprocess.run(
        ["powershell", "-NoProfile", "-NonInteractive", "-Command", ps],
        capture_output=True, check=True, timeout=5,
        creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
    )
    # An invisible byte-order mark left by older beams is not text.
    return result.stdout.decode("utf-8", errors="replace").lstrip("\ufeff")


# ---------------------------------------------------------------- Snap to Laptop (pictures)
MAX_IMAGE_BYTES = 30_000_000
MAX_ORIGINAL_BYTES = 64_000_000  # Fling's original photos (a 200 MP JPEG is ~30 MB)
SNAP_DIR = os.environ.get("OMNI_SNAP_DIR") or os.path.join(os.path.expanduser("~"), "Pictures", "Omni-Bar")
IMAGE_FORMATS = (2, 8, 15, 17)  # CF_BITMAP, CF_DIB, CF_HDROP (copied files), CF_DIBV5


class ImageTooLarge(Exception):
    pass


def image_type(data):
    """("image/png", ".png") or ("image/jpeg", ".jpg") from the picture's first bytes; None otherwise."""
    if data.startswith(b"\x89PNG\r\n\x1a\n"):
        return "image/png", ".png"
    if data.startswith(b"\xff\xd8\xff"):
        return "image/jpeg", ".jpg"
    return None


HEIF_BRANDS = (b"heic", b"heix", b"hevc", b"heim", b"heis", b"mif1", b"msf1", b"avif")


def original_type(data):
    """Fling's original photos: JPEG, PNG, and also WebP, HEIC / HEIF / AVIF and GIF (sent as
    taken, never converted). (mime, extension) or None."""
    kind = image_type(data)
    if kind:
        return kind
    if data[:4] == b"RIFF" and data[8:12] == b"WEBP":
        return "image/webp", ".webp"
    if data[4:8] == b"ftyp" and data[8:12] in HEIF_BRANDS:
        return ("image/avif", ".avif") if data[8:12] == b"avif" else ("image/heic", ".heic")
    if data[:6] in (b"GIF87a", b"GIF89a"):
        return "image/gif", ".gif"
    return None


NAME_SAFE = re.compile(r"[^A-Za-z0-9 ._()-]")
NAME_MAX = 80


def safe_name(name, ext):
    """The phone's file name (e.g. IMG_20240115_183221667) made safe for Windows, with [ext]."""
    stem = os.path.splitext(os.path.basename(name or ""))[0]
    stem = NAME_SAFE.sub("_", stem).strip(" .")[:NAME_MAX]
    return (stem + ext) if stem else None


def size_label(n):
    return f"{n / 1_000_000:.1f} MB" if n >= 100_000 else f"{max(1, n // 1000)} KB"


def save_snap(data, ext, name=None):
    """Keeps a picture from the phone in Pictures/Omni-Bar (under [name] when the phone gives
    the photo's own file name); returns its path."""
    os.makedirs(SNAP_DIR, exist_ok=True)
    stamp = os.path.splitext(name)[0] if name else time.strftime("Snap-%Y%m%d-%H%M%S")
    path = os.path.join(SNAP_DIR, stamp + ext)
    n = 2
    while os.path.exists(path):
        path = os.path.join(SNAP_DIR, f"{stamp}-{n}{ext}")
        n += 1
    with open(path, "xb") as f:
        f.write(data)
    return path


# Fixed scripts: the only input is the file path, passed in an environment variable.
PS_SET_IMAGE = """
Add-Type -AssemblyName System.Windows.Forms, System.Drawing
$path = $env:OMNI_IMAGE
$img = [System.Drawing.Image]::FromFile($path)
try {
    $data = New-Object System.Windows.Forms.DataObject
    $data.SetImage($img)
    $files = New-Object System.Collections.Specialized.StringCollection
    [void]$files.Add($path)
    $data.SetFileDropList($files)
    [System.Windows.Forms.Clipboard]::SetDataObject($data, $true, 5, 100)
} finally { $img.Dispose() }
"""

PS_GET_IMAGE = """
Add-Type -AssemblyName System.Windows.Forms, System.Drawing
$out = $env:OMNI_IMAGE
$png = [System.Windows.Forms.Clipboard]::GetData('PNG')
if ($png -is [System.IO.MemoryStream]) { [System.IO.File]::WriteAllBytes($out, $png.ToArray()); 'image'; exit }
if ([System.Windows.Forms.Clipboard]::ContainsImage()) {
    $img = [System.Windows.Forms.Clipboard]::GetImage()
    try { $img.Save($out, [System.Drawing.Imaging.ImageFormat]::Png) } finally { $img.Dispose() }
    'image'; exit
}
$files = [System.Windows.Forms.Clipboard]::GetFileDropList()
if ($files.Count -eq 1) {
    $f = $files[0]
    $ext = [System.IO.Path]::GetExtension($f).ToLowerInvariant()
    if (('.png', '.jpg', '.jpeg') -contains $ext -and (Test-Path -LiteralPath $f -PathType Leaf)) {
        if ((Get-Item -LiteralPath $f).Length -gt [long]$env:OMNI_MAX) { 'toolarge'; exit }
        Copy-Item -LiteralPath $f -Destination $out -Force
        'image'; exit
    }
}
'none'
"""


def run_powershell(script, image_path):
    return subprocess.run(
        ["powershell", "-NoProfile", "-NonInteractive", "-STA", "-Command", script],
        env={**os.environ, "OMNI_IMAGE": image_path, "OMNI_MAX": str(MAX_IMAGE_BYTES)},
        capture_output=True, timeout=20,
        creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
    )


def set_clipboard_image(path):
    """Puts the saved picture on the clipboard: as a picture (Word, Gmail, WhatsApp Web, Paint)
    and as the file (Explorer pastes the file)."""
    if os.environ.get("OMNI_FAKE_CLIP"):  # test mode: remember which picture it would be
        with open(os.environ["OMNI_FAKE_CLIP"] + ".image", "w", encoding="utf-8") as f:
            f.write(path)
        return
    result = run_powershell(PS_SET_IMAGE, path)
    if result.returncode != 0:
        raise RuntimeError(result.stderr.decode("utf-8", errors="replace").strip()[:200])


def clipboard_quietly(path):
    """Fling: the opened picture also goes on the clipboard, without holding up the phone."""
    try:
        set_clipboard_image(path)
    except Exception as e:  # e.g. HEIC, which Windows' picture classes can't read: it's still open
        print(f"[{time.strftime('%H:%M:%S')}] Picture not on the clipboard: {e!r}")


def clipboard_may_have_image():
    """Cheap check (no PowerShell): a picture, or copied files, on the clipboard."""
    import ctypes
    user32 = ctypes.WinDLL("user32")
    png = user32.RegisterClipboardFormatW("PNG")
    return any(user32.IsClipboardFormatAvailable(f) for f in IMAGE_FORMATS + (png,))


def get_clipboard_image():
    """(bytes, mime) of the picture on the clipboard (a snip, a copied picture, or one copied
    .png / .jpg file); None if there's none. Raises ImageTooLarge over 30 MB."""
    if os.environ.get("OMNI_FAKE_CLIP"):
        try:
            with open(os.environ["OMNI_FAKE_CLIP"] + ".image", encoding="utf-8") as f:
                with open(f.read().strip(), "rb") as image:
                    data = image.read()
        except FileNotFoundError:
            return None
    else:
        if not clipboard_may_have_image():
            return None
        import tempfile
        fd, tmp = tempfile.mkstemp(prefix="omni-pull-", suffix=".img")
        os.close(fd)
        try:
            result = run_powershell(PS_GET_IMAGE, tmp)
            answer = result.stdout.decode("utf-8", errors="replace").strip().splitlines()
            answer = answer[-1] if answer else ""
            if answer == "toolarge":
                raise ImageTooLarge()
            if answer != "image":
                if result.returncode != 0:
                    raise RuntimeError(result.stderr.decode("utf-8", errors="replace").strip()[:200])
                return None
            with open(tmp, "rb") as f:
                data = f.read()
        finally:
            try:
                os.remove(tmp)
            except OSError:
                pass
    if len(data) > MAX_IMAGE_BYTES:
        raise ImageTooLarge()
    kind = image_type(data)
    return (data, kind[0]) if kind else None


HOST_RE = re.compile(r"(?=.{1,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}|\d{1,3}(\.\d{1,3}){3}|localhost")

SITES = {
    "youtube": "https://www.youtube.com", "yt": "https://www.youtube.com",
    "gmail": "https://mail.google.com", "mail": "https://mail.google.com",
    "whatsapp": "https://web.whatsapp.com", "wa": "https://web.whatsapp.com",
    "instagram": "https://www.instagram.com", "insta": "https://www.instagram.com",
    "github": "https://github.com", "chatgpt": "https://chatgpt.com",
    "claude": "https://claude.ai", "drive": "https://drive.google.com",
    "maps": "https://maps.google.com", "netflix": "https://www.netflix.com",
    "spotify": "https://open.spotify.com", "amazon": "https://www.amazon.in",
    "flipkart": "https://www.flipkart.com", "linkedin": "https://www.linkedin.com",
}


def resolve_open_target(arg):
    """Turn 'youtube', 'amzn.in/d/x' or a full URL into a safe http(s) URL, or None."""
    a = arg.strip()
    if not a:
        return None
    if a.lower() in SITES:
        return SITES[a.lower()]
    lower = a.lower()
    if "://" in lower or ":" in lower.split("/")[0]:
        # Has a scheme (or "javascript:" style prefix): only http/https allowed.
        if not lower.startswith(("http://", "https://")):
            return None
    else:
        a = "https://" + (a if "." in a.split("/")[0] else a + ".com")
    parsed = urllib.parse.urlparse(a)
    host = parsed.hostname or ""
    if parsed.scheme not in ("http", "https") or not HOST_RE.fullmatch(host):
        return None
    return a


YOUTUBE_SEARCH = "https://www.youtube.com/results?search_query="
YOUTUBE_LOOKUP_SECONDS = 6
YOUTUBE_LOOKUP_BYTES = 4_000_000
VIDEO_RE = re.compile(r'"videoRenderer":\{"videoId":"([A-Za-z0-9_-]{11})"')
ANY_VIDEO_RE = re.compile(r'"videoId":"([A-Za-z0-9_-]{11})"')
VIDEO_TITLE_RE = re.compile(r'"title":\{"runs":\[\{"text":"((?:[^"\\]|\\.)*)"')
VIDEO_TITLE_WINDOW = 3000


def _plain(text):
    """Lower case letters and digits only, to compare titles."""
    return "".join(ch for ch in text.lower() if ch.isalnum())


def pick_video(html, title):
    """The video id on a YouTube search page whose title is [title] (else the first result); None."""
    want = _plain(title)
    first = None
    for match in VIDEO_RE.finditer(html):
        found = VIDEO_TITLE_RE.search(html, match.end(), match.end() + VIDEO_TITLE_WINDOW)
        name = ""
        if found:
            try:
                name = json.loads('"' + found.group(1) + '"')
            except ValueError:
                name = found.group(1)
        if want and _plain(name) == want:
            return match.group(1)
        first = first or match.group(1)
    if first:
        return first
    other = ANY_VIDEO_RE.search(html)
    return other.group(1) if other else None


YOUTUBE_API = "https://www.youtube.com/youtubei/v1/search?prettyPrint=false"
YOUTUBE_API_CLIENT = {"clientName": "WEB", "clientVersion": "2.20241126.01.00", "hl": "en"}
YOUTUBE_VIDEOS_ONLY = "EgIQAQ%3D%3D"
BROWSER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64)"
YOUTUBE_CACHE = {}          # (title, channel) -> (video id, when found)
YOUTUBE_CACHE_SECONDS = 3600
YOUTUBE_CACHE_MAX = 200


def _youtube_api_search(query):
    """YouTube's own search API (what its web page calls): ~300 KB of results, ~0.65 s."""
    body = json.dumps({"context": {"client": YOUTUBE_API_CLIENT}, "query": query,
                       "params": YOUTUBE_VIDEOS_ONLY}).encode("utf-8")
    request = urllib.request.Request(YOUTUBE_API, data=body, headers={
        "Content-Type": "application/json", "User-Agent": BROWSER_AGENT, "Accept-Language": "en"})
    with urllib.request.urlopen(request, timeout=YOUTUBE_LOOKUP_SECONDS) as response:
        return response.read(YOUTUBE_LOOKUP_BYTES).decode("utf-8", "replace")


def _youtube_page_search(query):
    """The search page itself (~1.4 MB, ~0.9 s): if the API ever changes."""
    request = urllib.request.Request(YOUTUBE_SEARCH + urllib.parse.quote_plus(query) + "&hl=en",
                                     headers={"User-Agent": BROWSER_AGENT, "Accept-Language": "en"})
    with urllib.request.urlopen(request, timeout=YOUTUBE_LOOKUP_SECONDS) as response:
        return response.read(YOUTUBE_LOOKUP_BYTES).decode("utf-8", "replace")


def find_video(title, channel):
    """The id of the video called [title] by [channel]: remembered ones at once, else YouTube's
    search API, else its search page. None if not found."""
    key = (title, channel)
    known = YOUTUBE_CACHE.get(key)
    if known and time.time() - known[1] < YOUTUBE_CACHE_SECONDS:
        return known[0]
    query = f"{title} {channel}".strip()
    video = None
    for search in (_youtube_api_search, _youtube_page_search):
        try:
            video = pick_video(search(query), title)
        except Exception as e:  # offline, blocked, changed: try the next way
            print(f"[{time.strftime('%H:%M:%S')}] YouTube lookup ({search.__name__}) failed: {e!r}")
        if video:
            break
    if video:
        if len(YOUTUBE_CACHE) >= YOUTUBE_CACHE_MAX:
            YOUTUBE_CACHE.pop(next(iter(YOUTUBE_CACHE)))
        YOUTUBE_CACHE[key] = (video, time.time())
    return video


def youtube_url(title, channel, seconds, music=False):
    """Fling from YouTube: the watch page of the video called [title] by [channel], at [seconds].
    The phone only knows the title, so this looks it up (find_video). Returns (url, exact);
    when the lookup fails, the search page (exact False)."""
    video = find_video(title, channel)
    if not video:
        return YOUTUBE_SEARCH + urllib.parse.quote_plus(f"{title} {channel}".strip()), False
    host = "music.youtube.com" if music else "www.youtube.com"
    start = f"&t={int(seconds)}s" if seconds and seconds > 0 else ""
    return f"https://{host}/watch?v={video}{start}", True


def clock(seconds):
    seconds = max(0, int(seconds))
    hours, rest = divmod(seconds, 3600)
    return f"{hours}:{rest // 60:02d}:{rest % 60:02d}" if hours else f"{rest // 60}:{rest % 60:02d}"


REPEAT_SECONDS = 60
ALREADY_OPEN = "Already open on laptop"
LAST_OPENED = {"key": None, "at": 0.0}


def same_page_key(url):
    """What makes two opens the same page: no scheme, "www.", trailing slash, #part or YouTube
    start time (a video tossed again a few seconds later is still the same video)."""
    parsed = urllib.parse.urlparse(url)
    query = urllib.parse.urlencode(sorted((k, v) for k, v in urllib.parse.parse_qsl(parsed.query) if k not in ("t", "start", "si")))
    host = (parsed.hostname or "").lower().removeprefix("www.").removeprefix("m.")
    return f"{host}{parsed.path.rstrip('/')}?{query}"


def opened_just_now(url):
    """True if the same page was opened in the last minute (then it isn't opened again: repeated
    tosses opened one tab each). Remembers this one otherwise."""
    key, now = same_page_key(url), time.monotonic()
    if LAST_OPENED["key"] == key and now - LAST_OPENED["at"] < REPEAT_SECONDS:
        return True
    LAST_OPENED.update(key=key, at=now)
    return False


def run_command(cmd, arg):
    """Only these actions are possible. No shell commands are ever run."""
    if os.environ.get("OMNI_FAKE_CLIP"):  # test mode: don't actually lock or open anything
        opener = lambda url: None
        locker = lambda: None
    else:
        opener = webbrowser.open
        locker = lambda: __import__("ctypes").windll.user32.LockWorkStation()
    if cmd == "lock":
        locker()
        return "Laptop locked"
    if cmd == "open":
        url = resolve_open_target(arg)
        if not url:
            raise ValueError("Nothing to open")
        if opened_just_now(url):
            return ALREADY_OPEN
        opener(url)
        return "Opened " + urllib.parse.urlparse(url).netloc
    if cmd == "youtube":  # Fling: {"title", "channel", "seconds", "music"}
        try:
            video = json.loads(arg)
        except ValueError:
            raise ValueError("Bad video")
        title = video.get("title") if isinstance(video, dict) else None
        if not isinstance(title, str) or not title.strip():
            raise ValueError("No video title")
        channel = video.get("channel") if isinstance(video.get("channel"), str) else ""
        seconds = video.get("seconds") if isinstance(video.get("seconds"), (int, float)) else 0
        if os.environ.get("OMNI_FAKE_CLIP"):
            url, exact = "https://www.youtube.com/watch?v=test", True
        else:
            url, exact = youtube_url(title.strip()[:200], channel.strip()[:100], seconds, video.get("music") is True)
        opener(url)
        print(f"[{time.strftime('%H:%M:%S')}] Fling: {url}")
        if not exact:
            return "Opened the YouTube search on laptop"
        return f"Playing on laptop from {clock(seconds)}" if seconds else "Playing on laptop"
    if cmd == "search":
        if not arg.strip():
            raise ValueError("Nothing to search")
        opener("https://www.google.com/search?q=" + urllib.parse.quote_plus(arg.strip()))
        return "Searching on laptop"
    raise ValueError("Unknown command")


# ---------------------------------------------------------------- pc unlock
UNLOCK_PIPE = r"\\.\pipe\OmniBarUnlock"
UNLOCK_NOT_LOCKED = "Laptop isn't locked"
UNLOCK_PLUGIN_OFF = "Laptop is locked, but its unlock plugin is off or not installed"
UNLOCK_NO_PIPE = "Laptop isn't locked, or the unlock plugin isn't installed"
UNLOCK_PIPE_WAIT_SECONDS = 20  # right after Win+L the plugin needs about a second; after a wake from
                              # sleep Windows rebuilds the lock screen first (seen: 16 s)
UNLOCK_ANSWER_SECONDS = 15  # the plugin waits up to 10 s for Windows to sign in


def forward_unlock(payload):
    """POST /cmd {"cmd":"unlock","ts","nonce","mac"}: hands the request to the Omni-Bar login
    plugin's pipe and returns its answer. This script checks nothing and stores nothing: the
    plugin verifies the signature itself. Returns (http_status, reply)."""
    ts, nonce, mac = payload.get("ts"), payload.get("nonce"), payload.get("mac")
    if (not isinstance(ts, int) or isinstance(ts, bool) or ts < 0
            or not isinstance(nonce, str) or not isinstance(mac, str)
            or not 0 < len(nonce) <= 64 or not 0 < len(mac) <= 64):
        return 400, {"ok": False, "error": "bad unlock request"}
    request = json.dumps({"ts": ts, "nonce": nonce, "mac": mac}, separators=(",", ":")).encode("ascii")

    if os.environ.get("OMNI_FAKE_CLIP"):  # test mode: there is no login screen to talk to
        return 200, {"ok": False, "error": UNLOCK_NO_PIPE}

    import ctypes
    from ctypes import wintypes
    kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel32.WaitNamedPipeW.argtypes = [wintypes.LPCWSTR, wintypes.DWORD]
    kernel32.WaitNamedPipeW.restype = wintypes.BOOL
    # The pipe exists only while the login screen shows, and right after Win+L the plugin is
    # still starting (or being rebuilt after a wake): while locked, wait up to 20 s for it.
    deadline = time.monotonic() + UNLOCK_PIPE_WAIT_SECONDS
    while not kernel32.WaitNamedPipeW(UNLOCK_PIPE, 500):
        missing = ctypes.get_last_error() == 2  # ERROR_FILE_NOT_FOUND
        locked = session_locked() if missing else True
        if locked is False:
            return 200, {"ok": False, "error": UNLOCK_NOT_LOCKED}
        if time.monotonic() >= deadline:
            if not missing:
                return 200, {"ok": False, "error": "The unlock plugin is busy, try again"}
            return 200, {"ok": False, "error": UNLOCK_PLUGIN_OFF if locked else UNLOCK_NO_PIPE}
        if missing:
            time.sleep(0.2)

    result = {}

    def talk():
        try:
            with open(UNLOCK_PIPE, "r+b", buffering=0) as pipe:
                pipe.write(request)
                result["reply"] = pipe.read(4096)
        except FileNotFoundError:
            result["missing"] = True
        except OSError as e:
            result["error"] = repr(e)

    worker = threading.Thread(target=talk, daemon=True)
    worker.start()
    worker.join(UNLOCK_ANSWER_SECONDS)
    if worker.is_alive():
        return 200, {"ok": False, "error": "Unlock failed: the laptop didn't answer"}
    if result.get("missing"):
        return 200, {"ok": False, "error": UNLOCK_NO_PIPE}
    try:
        reply = json.loads((result.get("reply") or b"").decode("utf-8"))
        if isinstance(reply, dict) and isinstance(reply.get("ok"), bool):
            if reply["ok"]:
                print(f"[{time.strftime('%H:%M:%S')}] Command: unlock -> unlocked")
                return 200, {"ok": True}
            error = str(reply.get("error") or "Unlock failed")
            print(f"[{time.strftime('%H:%M:%S')}] Command: unlock -> {safe_preview(error, 80)}")
            return 200, {"ok": False, "error": error}
    except (ValueError, UnicodeDecodeError):
        pass
    print(f"[{time.strftime('%H:%M:%S')}] Unlock pipe error: {result.get('error', 'no answer')}")
    return 200, {"ok": False, "error": "Unlock failed: the laptop didn't confirm it"}


WTS_CURRENT_SESSION = 0xFFFFFFFF
WTS_SESSION_INFO_EX = 25          # WTSSessionInfoEx
WTS_SESSIONSTATE_LOCK = 0
WTS_SESSIONSTATE_UNLOCK = 1


def session_locked():
    """True / False: Windows' own lock flag for this session; None if Windows won't say."""
    import ctypes
    from ctypes import wintypes

    class Level1(ctypes.Structure):  # WTSINFOEX_LEVEL1_W
        _fields_ = [
            ("SessionId", wintypes.ULONG),
            ("SessionState", ctypes.c_int),
            ("SessionFlags", wintypes.LONG),
            ("WinStationName", ctypes.c_wchar * 33),
            ("UserName", ctypes.c_wchar * 21),
            ("DomainName", ctypes.c_wchar * 18),
            ("LogonTime", ctypes.c_longlong),
            ("ConnectTime", ctypes.c_longlong),
            ("DisconnectTime", ctypes.c_longlong),
            ("LastInputTime", ctypes.c_longlong),
            ("CurrentTime", ctypes.c_longlong),
            ("IncomingBytes", wintypes.DWORD),
            ("OutgoingBytes", wintypes.DWORD),
            ("IncomingFrames", wintypes.DWORD),
            ("OutgoingFrames", wintypes.DWORD),
            ("IncomingCompressedBytes", wintypes.DWORD),
            ("OutgoingCompressedBytes", wintypes.DWORD),
        ]

    class InfoEx(ctypes.Structure):  # WTSINFOEXW
        _fields_ = [("Level", wintypes.DWORD), ("Data", Level1)]

    wtsapi32 = ctypes.WinDLL("wtsapi32", use_last_error=True)
    query = wtsapi32.WTSQuerySessionInformationW
    query.argtypes = [wintypes.HANDLE, wintypes.DWORD, ctypes.c_int,
                      ctypes.POINTER(ctypes.c_void_p), ctypes.POINTER(wintypes.DWORD)]
    query.restype = wintypes.BOOL
    wtsapi32.WTSFreeMemory.argtypes = [ctypes.c_void_p]
    buffer, size = ctypes.c_void_p(), wintypes.DWORD()
    if not query(None, WTS_CURRENT_SESSION, WTS_SESSION_INFO_EX, ctypes.byref(buffer), ctypes.byref(size)):
        return None
    try:
        if not buffer.value or size.value < ctypes.sizeof(InfoEx):
            return None
        info = InfoEx.from_address(buffer.value)
        if info.Level != 1:
            return None
        return {WTS_SESSIONSTATE_LOCK: True, WTS_SESSIONSTATE_UNLOCK: False}.get(info.Data.SessionFlags)
    finally:
        wtsapi32.WTSFreeMemory(buffer)


def lock_state():
    """GET /lockstate: is the laptop locked, and is the Omni-Bar login plugin listening (it only
    does while the lock screen shows)? Only reads; never connects to the plugin."""
    if os.environ.get("OMNI_FAKE_CLIP"):  # test mode
        return {"ok": True, "locked": False, "unlock_ready": False}
    import ctypes
    from ctypes import wintypes
    kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel32.WaitNamedPipeW.argtypes = [wintypes.LPCWSTR, wintypes.DWORD]
    kernel32.WaitNamedPipeW.restype = wintypes.BOOL
    # 1 ms: only asks whether the pipe exists. 2 = ERROR_FILE_NOT_FOUND (no lock screen / plugin off).
    ready = bool(kernel32.WaitNamedPipeW(UNLOCK_PIPE, 1)) or ctypes.get_last_error() != 2
    return {"ok": True, "locked": ready or session_locked() is True, "unlock_ready": ready}


# ---------------------------------------------------------------- Ghost Keyboard
GHOST_POLL_SECONDS = 20
SEND_ANSWER_SECONDS = 8   # how long Enter waits for the phone to say whether it sent


class GhostState:
    """Shared state between the HTTP threads and the Ghost Keyboard window."""

    def __init__(self):
        self.cond = threading.Condition()
        self.session = 0
        self.active = False
        self.seq = 0
        self.text = ""
        self.app = ""
        self.send_id = 0        # how many times Enter asked the phone to send
        self.send_text = ""     # the text at the latest Enter
        self.send_results = {}  # send id -> the phone's answer

    def start(self, app):
        with self.cond:
            self.session += 1
            self.active = True
            self.seq = 0
            self.text = ""
            self.app = app
            self.send_id = 0
            self.send_text = ""
            self.send_results = {}
            self.cond.notify_all()
            return self.session

    def request_send(self, session, text):
        """Enter in the window: the phone writes [text] and taps Send. Returns the send id (0 = none)."""
        with self.cond:
            if session != self.session or not self.active:
                return 0
            self.text = text
            self.send_id += 1
            self.send_text = text
            self.seq += 1
            self.cond.notify_all()
            return self.send_id

    def report_sent(self, session, send_id, result):
        with self.cond:
            if session == self.session:
                self.send_results[send_id] = result

    def send_result(self, session, send_id):
        """The phone's answer for [send_id], once (None while waiting)."""
        with self.cond:
            if session != self.session:
                return None
            return self.send_results.pop(send_id, None)

    def update(self, session, text):
        with self.cond:
            if session != self.session or not self.active or text == self.text:
                return
            self.text = text
            self.seq += 1
            self.cond.notify_all()

    def stop(self, session=None):
        with self.cond:
            if session is not None and session != self.session:
                return
            if self.active:
                self.active = False
                self.seq += 1
                self.cond.notify_all()

    def is_live(self, session):
        with self.cond:
            return self.active and session == self.session

    def poll(self, session, since, timeout=GHOST_POLL_SECONDS):
        with self.cond:
            deadline = time.monotonic() + timeout
            while session == self.session and self.active and self.seq <= since:
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    break
                self.cond.wait(remaining)
            if session != self.session:
                return {"ok": True, "seq": since, "text": "", "done": True, "send": 0, "send_text": ""}
            return {"ok": True, "seq": self.seq, "text": self.text, "done": not self.active,
                    "send": self.send_id, "send_text": self.send_text}


GHOST = GhostState()
UI_QUEUE = queue.Queue()   # ("open", session, app) messages for the window thread
UI_AVAILABLE = False       # set in main() when tkinter loads


def run_ui_loop():
    """Runs on the MAIN thread (tkinter requirement). Opens one small window per session."""
    import tkinter as tk

    root = tk.Tk()
    root.withdraw()
    # "sending": the send id waiting for the phone's answer (0 = none), "sent_text": its text.
    state = {"win": None, "session": 0, "box": None, "label": None, "hint": "",
             "sending": 0, "sent_text": "", "sending_since": 0.0, "status_job": None}

    def show_status(message, color="#8E8E93", ms=3000):
        """A short message in the window's top line, then back to the hint."""
        label = state["label"]
        if label is None:
            return
        if state["status_job"] is not None:
            root.after_cancel(state["status_job"])
            state["status_job"] = None
        label.config(text=message, fg=color)
        if ms:
            def restore():
                state["status_job"] = None
                if state["label"] is label:
                    label.config(text=state["hint"], fg="#8E8E93")
            state["status_job"] = root.after(ms, restore)

    def close_window(stop_session=True):
        win = state["win"]
        if stop_session and state["session"]:
            GHOST.stop(state["session"])
        state["win"] = None
        state["box"] = None
        state["label"] = None
        state["sending"] = 0
        if state["status_job"] is not None:
            root.after_cancel(state["status_job"])
            state["status_job"] = None
        if win is not None:
            try:
                win.destroy()
            except tk.TclError:
                pass

    def open_window(session, app):
        close_window(stop_session=False)
        state["session"] = session
        win = tk.Toplevel(root)
        state["win"] = win
        win.title("Omni-Bar Ghost Keyboard")
        win.configure(bg="#121214")
        win.geometry("560x240")
        win.attributes("-topmost", True)
        target = app or "your phone"
        state["hint"] = f"Typing into {target}  ·  Enter to send  ·  Shift+Enter new line  ·  Esc to finish"
        label = tk.Label(win, text=state["hint"], bg="#121214", fg="#8E8E93", font=("Segoe UI", 10), anchor="w")
        label.pack(fill="x", padx=14, pady=(12, 4))
        state["label"] = label
        box = tk.Text(win, wrap="word", bg="#1C1C1E", fg="#FFFFFF", insertbackground="#0A84FF",
                      relief="flat", font=("Segoe UI", 13), padx=10, pady=8, undo=True)
        box.pack(fill="both", expand=True, padx=14, pady=(0, 14))
        state["box"] = box
        state["sending"] = 0

        def push(_event=None):
            GHOST.update(session, box.get("1.0", "end-1c"))

        def send_now(_event=None):
            """Enter: the phone taps the app's Send button. Nothing is sent from here on its own."""
            if state["sending"]:
                return "break"  # still waiting for the phone's answer to the last Enter
            text = box.get("1.0", "end-1c")
            if not text.strip():
                return "break"
            send_id = GHOST.request_send(session, text)
            if send_id:
                state["sending"] = send_id
                state["sent_text"] = text
                state["sending_since"] = time.monotonic()
                show_status("Sending…", ms=0)
            return "break"  # no new line

        box.bind("<Return>", send_now)
        box.bind("<KP_Enter>", send_now)
        # Shift+Enter falls through to the normal new line.
        box.bind("<Shift-Return>", lambda e: None)
        box.bind("<KeyRelease>", push)
        box.bind("<<Paste>>", lambda e: root.after(10, push))
        box.bind("<<Cut>>", lambda e: root.after(10, push))
        win.bind("<Escape>", lambda e: close_window())
        win.protocol("WM_DELETE_WINDOW", close_window)
        win.lift()
        win.focus_force()
        box.focus_set()
        print(f"[{time.strftime('%H:%M:%S')}] Ghost Keyboard opened")

    def tick():
        try:
            while True:
                msg = UI_QUEUE.get_nowait()
                if msg[0] == "open":
                    open_window(msg[1], msg[2])
        except queue.Empty:
            pass
        # Phone stopped the session (or a newer one replaced it): close our window.
        if state["win"] is not None and not GHOST.is_live(state["session"]):
            close_window(stop_session=False)
            print(f"[{time.strftime('%H:%M:%S')}] Ghost Keyboard closed")
        # The phone's answer to Enter.
        if state["win"] is not None and state["sending"]:
            result = GHOST.send_result(state["session"], state["sending"])
            if result is not None:
                state["sending"] = 0
                box = state["box"]
                if result.get("cleared") and box is not None:
                    # Sent: take the sent text out of the window (keep anything typed since).
                    sent = state["sent_text"]
                    current = box.get("1.0", "end-1c")
                    rest = current[len(sent):] if current.startswith(sent) else current
                    box.delete("1.0", "end")
                    box.insert("1.0", rest)
                    box.mark_set("insert", "end-1c")
                    GHOST.update(state["session"], box.get("1.0", "end-1c"))
                if result.get("ok"):
                    show_status(result.get("message") or "Sent", color="#30D158")
                else:
                    show_status(result.get("message") or "Couldn't send", color="#FF9F0A", ms=6000)
                print(f"[{time.strftime('%H:%M:%S')}] Ghost Keyboard: {safe_preview(result.get('message') or '')}")
            elif time.monotonic() - state["sending_since"] > SEND_ANSWER_SECONDS:
                state["sending"] = 0
                show_status("The phone didn't answer. Update the Omni-Bar app?", color="#FF9F0A", ms=6000)
        root.after(100, tick)  # also lets Ctrl+C reach Python

    root.after(100, tick)
    root.mainloop()


def safe_preview(text, limit=40):
    """ASCII-only preview so the Windows console never crashes on ₹ or emoji."""
    one_line = " ".join(text.split())
    short = one_line[:limit] + ("..." if len(one_line) > limit else "")
    return short.encode("ascii", "replace").decode("ascii")


# ---------------------------------------------------------------- Fling's catch (laptop -> phone)
# A flick on the phone's home screen asks GET /catch: what's in the laptop's front window comes
# to the phone. A browser: its page (a YouTube video with its second, and the laptop pauses it);
# a photo viewer: the photo's own file; anything else: a picture of that window. Windows' UI
# Automation and the window capture run in one hidden PowerShell helper that stays open (no
# start-up cost per catch). It only reads, except pressing YouTube's own Pause button.

CATCH_HELPER_PS = r"""
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName UIAutomationClient, UIAutomationTypes, System.Drawing
Add-Type @'
using System;
using System.Runtime.InteropServices;
public static class OmniWin {
    [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
    [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left, Top, Right, Bottom; }
    [DllImport("dwmapi.dll")] public static extern int DwmGetWindowAttribute(IntPtr h, int a, out RECT r, int size);
    [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
}
'@
[OmniWin]::SetProcessDPIAware() | Out-Null
$AE = [Windows.Automation.AutomationElement]
$CT = [Windows.Automation.ControlType]

function Find-All($root, $type) {
    $c = New-Object Windows.Automation.PropertyCondition($AE::ControlTypeProperty, $type)
    $root.FindAll([Windows.Automation.TreeScope]::Descendants, $c)
}

function Read-Browser($hwnd, $pause) {
    $out = @{}
    $root = $AE::FromHandle($hwnd)
    $edits = Find-All $root $CT::Edit
    foreach ($pass in @('address', 'search|url')) {
        foreach ($e in $edits) {
            if ($e.Current.Name -match $pass) {
                try { $v = $e.GetCurrentPattern([Windows.Automation.ValuePattern]::Pattern).Current.Value } catch { $v = '' }
                if ($v) { $out.url = $v; break }
            }
        }
        if ($out.url) { break }
    }
    foreach ($sl in (Find-All $root $CT::Slider)) {
        if ($sl.Current.Name -eq 'Seek slider') {
            try {
                $r = $sl.GetCurrentPattern([Windows.Automation.RangeValuePattern]::Pattern).Current
                $out.seconds = [int][Math]::Floor($r.Value)
                $out.duration = [int]$r.Maximum
            } catch {}
            break
        }
    }
    if ($pause -and $out.ContainsKey('seconds')) {
        foreach ($b in (Find-All $root $CT::Button)) {
            if ($b.Current.Name -like 'Pause*') {
                try { $b.GetCurrentPattern([Windows.Automation.InvokePattern]::Pattern).Invoke(); $out.paused = $true } catch {}
                break
            }
        }
    }
    $out
}

function Capture($hwnd, $maxEdge, $path) {
    $r = New-Object OmniWin+RECT
    if ([OmniWin]::DwmGetWindowAttribute($hwnd, 9, [ref]$r, 16) -ne 0) { [OmniWin]::GetWindowRect($hwnd, [ref]$r) | Out-Null }
    $w = $r.Right - $r.Left; $h = $r.Bottom - $r.Top
    if ($w -le 0 -or $h -le 0) { return $null }
    $bmp = New-Object Drawing.Bitmap $w, $h
    $g = [Drawing.Graphics]::FromImage($bmp)
    $g.CopyFromScreen($r.Left, $r.Top, 0, 0, $bmp.Size)
    $g.Dispose()
    if ($path) { $bmp.Save($path, [Drawing.Imaging.ImageFormat]::Png); $bmp.Dispose(); return $path }
    $scale = [Math]::Min(1.0, $maxEdge / [Math]::Max($w, $h))
    $tw = [Math]::Max(1, [int]($w * $scale)); $th = [Math]::Max(1, [int]($h * $scale))
    $small = New-Object Drawing.Bitmap $tw, $th
    $g = [Drawing.Graphics]::FromImage($small)
    $g.InterpolationMode = [Drawing.Drawing2D.InterpolationMode]::HighQualityBilinear
    $g.DrawImage($bmp, 0, 0, $tw, $th)
    $g.Dispose(); $bmp.Dispose()
    $codec = [Drawing.Imaging.ImageCodecInfo]::GetImageEncoders() | Where-Object { $_.MimeType -eq 'image/jpeg' }
    $params = New-Object Drawing.Imaging.EncoderParameters 1
    $params.Param[0] = New-Object Drawing.Imaging.EncoderParameter([Drawing.Imaging.Encoder]::Quality, [long]78)
    $ms = New-Object IO.MemoryStream
    $small.Save($ms, $codec, $params)
    $small.Dispose()
    [Convert]::ToBase64String($ms.ToArray())
}

while ($null -ne ($line = [Console]::In.ReadLine())) {
    $reply = @{ ok = $true }
    try {
        $req = $line | ConvertFrom-Json
        if ($req.hwnd) {
            $h = [IntPtr][long]$req.hwnd
            if ($req.browser) { $b = Read-Browser $h $req.pause; foreach ($k in $b.Keys) { $reply[$k] = $b[$k] } }
            if ($req.thumb) { $reply.thumb = Capture $h 1280 $null }
            if ($req.full) { $reply.full = Capture $h 0 $req.full }
        }
    } catch { $reply.ok = $false; $reply.error = $_.Exception.Message }
    [Console]::Out.WriteLine(($reply | ConvertTo-Json -Compress))
    [Console]::Out.Flush()
}
"""

CATCH_HELPER_SECONDS = 10
APP_NAMES = {
    "chrome.exe": "Chrome", "msedge.exe": "Edge", "brave.exe": "Brave", "firefox.exe": "Firefox",
    "opera.exe": "Opera", "vivaldi.exe": "Vivaldi", "arc.exe": "Arc", "windowsterminal.exe": "Terminal",
    "studio64.exe": "Android Studio", "code.exe": "VS Code", "explorer.exe": "File Explorer",
    "photos.exe": "Photos", "microsoft.photos.exe": "Photos", "notepad.exe": "Notepad",
    "winword.exe": "Word", "excel.exe": "Excel", "powerpnt.exe": "PowerPoint", "acrord32.exe": "Acrobat",
    "acrobat.exe": "Acrobat", "vlc.exe": "VLC", "spotify.exe": "Spotify", "whatsapp.exe": "WhatsApp",
}
BROWSERS = {"chrome.exe", "msedge.exe", "brave.exe", "firefox.exe", "opera.exe", "vivaldi.exe", "arc.exe"}
IMAGE_TITLE = re.compile(r"^\s*(.+?\.(?:jpe?g|png|heic|heif|webp|gif|bmp|avif|tiff?))(?=\s|$|\u200e)", re.IGNORECASE)
PHOTO_SEARCH_LIMIT = 30000
YOUTUBE_WATCH = re.compile(r"^https?://(?:www\.|m\.|music\.)?youtube\.com/watch\?", re.IGNORECASE)


class CatchError(Exception):
    def __init__(self, status, message):
        super().__init__(message)
        self.status = status


class CatchHelper:
    """The hidden PowerShell helper: one JSON line in, one JSON line out. Restarted if it hangs."""

    def __init__(self):
        self.lock = threading.Lock()
        self.proc = None
        self.lines = queue.Queue()

    def _start(self):
        os.makedirs(APP_DIR, exist_ok=True)
        script = os.path.join(APP_DIR, "catch_helper.ps1")
        with open(script, "w", encoding="utf-8-sig") as f:
            f.write(CATCH_HELPER_PS)
        self.proc = subprocess.Popen(
            ["powershell", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-File", script],
            stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
            creationflags=0x08000000, text=True, encoding="utf-8", bufsize=1)
        self.lines = queue.Queue()
        proc, lines = self.proc, self.lines

        def read():
            for out in proc.stdout:
                lines.put(out)
        threading.Thread(target=read, daemon=True).start()

    def ask(self, request, timeout=CATCH_HELPER_SECONDS):
        with self.lock:
            if self.proc is None or self.proc.poll() is not None:
                self._start()
            try:
                self.proc.stdin.write(json.dumps(request) + "\n")
                self.proc.stdin.flush()
                return json.loads(self.lines.get(timeout=timeout))
            except (queue.Empty, OSError, ValueError) as e:
                try:
                    self.proc.kill()
                except OSError:
                    pass
                self.proc = None
                raise CatchError(500, f"The laptop's window reader didn't answer ({e.__class__.__name__})")


CATCH_HELPER = CatchHelper()
CATCH_FILE = {"path": None, "mime": None, "name": None}


def foreground_window():
    """(hwnd, title, exe name) of the window in front on the laptop."""
    import ctypes
    from ctypes import wintypes
    user32 = ctypes.WinDLL("user32")
    kernel32 = ctypes.WinDLL("kernel32")
    user32.GetForegroundWindow.restype = wintypes.HWND
    user32.GetWindowTextLengthW.argtypes = [wintypes.HWND]
    user32.GetWindowTextW.argtypes = [wintypes.HWND, wintypes.LPWSTR, ctypes.c_int]
    user32.GetWindowThreadProcessId.argtypes = [wintypes.HWND, ctypes.POINTER(wintypes.DWORD)]
    kernel32.OpenProcess.restype = wintypes.HANDLE
    kernel32.QueryFullProcessImageNameW.argtypes = [wintypes.HANDLE, wintypes.DWORD, wintypes.LPWSTR, ctypes.POINTER(wintypes.DWORD)]
    kernel32.CloseHandle.argtypes = [wintypes.HANDLE]
    hwnd = user32.GetForegroundWindow()
    if not hwnd:
        return None, "", ""
    length = user32.GetWindowTextLengthW(hwnd)
    buffer = ctypes.create_unicode_buffer(length + 1)
    user32.GetWindowTextW(hwnd, buffer, length + 1)
    pid = wintypes.DWORD()
    user32.GetWindowThreadProcessId(hwnd, ctypes.byref(pid))
    exe = ""
    handle = kernel32.OpenProcess(0x1000, False, pid.value)  # PROCESS_QUERY_LIMITED_INFORMATION
    if handle:
        size = wintypes.DWORD(1024)
        path = ctypes.create_unicode_buffer(size.value)
        if kernel32.QueryFullProcessImageNameW(handle, 0, path, ctypes.byref(size)):
            exe = os.path.basename(path.value).lower()
        kernel32.CloseHandle(handle)
    return int(hwnd), buffer.value, exe


def page_url(text):
    """A browser's address bar text → a full http(s) URL, or None."""
    text = (text or "").strip()
    if not text or " " in text:
        return None
    if not re.match(r"^https?://", text, re.IGNORECASE):
        text = "https://" + text
    parsed = urllib.parse.urlparse(text)
    if parsed.scheme not in ("http", "https") or not HOST_RE.fullmatch(parsed.hostname or ""):
        return None
    return text


def video_at(url, seconds):
    """A YouTube watch URL that starts at [seconds] (an old t= dropped)."""
    parsed = urllib.parse.urlparse(url)
    query = [(k, v) for k, v in urllib.parse.parse_qsl(parsed.query) if k not in ("t", "start")]
    query.append(("t", f"{int(seconds)}s"))
    return urllib.parse.urlunparse(parsed._replace(query=urllib.parse.urlencode(query)))


def find_photo_file(title):
    """A photo viewer's title "IMG_1234.jpg - Photos" → that file's path (newest of that name in
    Pictures, Downloads, Desktop, Documents, OneDrive Pictures or Omni-Bar's folder), or None."""
    match = IMAGE_TITLE.match(title or "")
    if not match:
        return None
    name = os.path.basename(match.group(1).strip()).lower()
    home = os.path.expanduser("~")
    roots = [SNAP_DIR] + [os.path.join(home, d) for d in ("Pictures", "Downloads", "Desktop", "Documents",
                                                           os.path.join("OneDrive", "Pictures"))]
    best, best_time, seen = None, -1.0, 0
    for root in roots:
        for folder, dirs, files in os.walk(root):
            seen += len(files)
            if seen > PHOTO_SEARCH_LIMIT:
                break
            dirs[:] = [d for d in dirs if not d.startswith(".")]
            for f in files:
                if f.lower() == name:
                    path = os.path.join(folder, f)
                    try:
                        modified = os.path.getmtime(path)
                    except OSError:
                        continue
                    if modified > best_time:
                        best, best_time = path, modified
    return best


def catch_now(pause):
    """What's in the laptop's front window, for the phone (see the section comment)."""
    if os.environ.get("OMNI_FAKE_CLIP"):  # test mode
        return {"ok": True, "kind": "page", "url": "https://example.com/", "app": "test", "title": "Example"}
    if session_locked():
        raise CatchError(409, "The laptop is locked")
    hwnd, title, exe = foreground_window()
    if not hwnd:
        raise CatchError(404, "Nothing in front on the laptop")
    app = APP_NAMES.get(exe) or os.path.splitext(exe)[0].capitalize() or "Laptop"
    browser = exe in BROWSERS
    reply = CATCH_HELPER.ask({"hwnd": hwnd, "browser": browser, "pause": bool(pause and browser), "thumb": True})
    if not reply.get("ok"):
        print(f"[{time.strftime('%H:%M:%S')}] Catch helper: {reply.get('error')}")
    result = {"ok": True, "app": app, "title": title[:200], "thumb": reply.get("thumb")}
    url = page_url(reply.get("url")) if browser else None
    if url:
        if YOUTUBE_WATCH.match(url) and isinstance(reply.get("seconds"), int):
            result.update(kind="video", url=video_at(url, reply["seconds"]), seconds=reply["seconds"],
                          paused=bool(reply.get("paused")))
        else:
            result.update(kind="page", url=url)
        return result
    photo = find_photo_file(title)
    if photo:
        with open(photo, "rb") as f:
            kind = original_type(f.read(64))
        if kind:
            CATCH_FILE.update(path=photo, mime=kind[0], name=os.path.basename(photo))
            result.update(kind="picture", name=CATCH_FILE["name"], size=os.path.getsize(photo), original=True)
            return result
    # Anything else: the window, full size, lossless.
    shot = os.path.join(APP_DIR, "catch_window.png")
    full = CATCH_HELPER.ask({"hwnd": hwnd, "full": shot})
    if not full.get("full") or not os.path.exists(shot):
        raise CatchError(500, "Couldn't capture the laptop's window")
    name = f"{NAME_SAFE.sub('_', app)}-{time.strftime('%Y%m%d-%H%M%S')}.png"
    CATCH_FILE.update(path=shot, mime="image/png", name=name)
    result.update(kind="picture", name=name, size=os.path.getsize(shot), original=False)
    return result


def warm_catch_helper():
    """Starts the helper in the background so the first catch is quick too."""
    if os.name != "nt" or os.environ.get("OMNI_FAKE_CLIP"):
        return
    try:
        CATCH_HELPER.ask({}, timeout=30)
    except CatchError:
        pass


class Handler(BaseHTTPRequestHandler):
    server_version = "OmniReceiver/6.5"

    def _send(self, code, obj):
        body = json.dumps(obj).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _send_image(self, data, mime):
        self.send_response(200)
        self.send_header("Content-Type", mime)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def _read_image(self, limit=MAX_IMAGE_BYTES):
        """Returns (bytes, None) or (None, (code, error)). The body is the raw picture."""
        try:
            length = int(self.headers.get("Content-Length") or 0)
        except ValueError:
            length = 0
        if length <= 0:
            return None, (411, "send the picture with a Content-Length")
        if length > limit:
            return None, (413, f"That picture is over {limit // 1_000_000} MB")
        data = self.rfile.read(length)
        if len(data) != length:
            return None, (400, "the picture didn't arrive completely")
        return data, None

    def _pin_ok(self):
        given = self.headers.get("X-Omni-Pin", "")
        return hmac.compare_digest(given.encode("utf-8"), PIN.encode("utf-8"))

    def _read_json(self):
        """Returns (payload, None) or (None, (code, error))."""
        try:
            length = int(self.headers.get("Content-Length") or 0)
        except ValueError:
            length = 0
        if length <= 0:
            return None, (400, "empty body")
        if length > MAX_BYTES:
            return None, (413, "text too large")
        try:
            payload = json.loads(self.rfile.read(length).decode("utf-8"))
            if not isinstance(payload, dict):
                raise ValueError
            return payload, None
        except (ValueError, UnicodeDecodeError):
            return None, (400, "bad JSON")

    def do_GET(self):
        parsed = urllib.parse.urlparse(self.path)
        if parsed.path == "/ghost/poll":
            if not self._pin_ok():
                return self._send(401, {"ok": False, "error": "wrong PIN"})
            qs = urllib.parse.parse_qs(parsed.query)
            try:
                session = int(qs.get("session", ["0"])[0])
                since = int(qs.get("since", ["0"])[0])
            except ValueError:
                return self._send(400, {"ok": False, "error": "bad poll"})
            return self._send(200, GHOST.poll(session, since))
        if parsed.path in ("/catch", "/catch/file"):
            if not self._pin_ok():
                return self._send(401, {"ok": False, "error": "wrong PIN"})
            if parsed.path == "/catch/file":
                path = CATCH_FILE["path"]
                if not path or not os.path.exists(path):
                    return self._send(404, {"ok": False, "error": "nothing caught"})
                with open(path, "rb") as f:
                    data = f.read()
                self.send_response(200)
                self.send_header("Content-Type", CATCH_FILE["mime"])
                self.send_header("Content-Length", str(len(data)))
                self.send_header("X-Omni-Name", urllib.parse.quote(CATCH_FILE["name"] or "picture"))
                self.end_headers()
                self.wfile.write(data)
                print(f"[{time.strftime('%H:%M:%S')}] Catch: sent {CATCH_FILE['name']} ({size_label(len(data))})")
                return None
            pause = urllib.parse.parse_qs(parsed.query).get("pause", ["0"])[0] == "1"
            try:
                caught = catch_now(pause)
            except CatchError as e:
                return self._send(e.status, {"ok": False, "error": str(e)})
            except Exception as e:
                print(f"[{time.strftime('%H:%M:%S')}] Catch error: {e!r}")
                return self._send(500, {"ok": False, "error": "couldn't read the laptop's window"})
            print(f"[{time.strftime('%H:%M:%S')}] Catch: {caught.get('kind')} from {caught.get('app')} {safe_preview(caught.get('url') or caught.get('name') or '')}")
            return self._send(200, caught)
        if self.path not in ("/ping", "/pull", "/lockstate"):
            return self._send(404, {"ok": False, "error": "not found"})
        if not self._pin_ok():
            return self._send(401, {"ok": False, "error": "wrong PIN"})
        if self.path == "/ping":
            return self._send(200, {"ok": True, "host": socket.gethostname()})
        if self.path == "/lockstate":
            try:
                return self._send(200, lock_state())
            except Exception as e:
                print(f"[{time.strftime('%H:%M:%S')}] Lock state error: {e!r}")
                return self._send(500, {"ok": False, "error": "could not read the lock state"})
        try:
            text = get_clipboard()
        except Exception as e:
            print(f"[{time.strftime('%H:%M:%S')}] Clipboard read error: {e!r}")
            return self._send(500, {"ok": False, "error": "could not read clipboard"})
        # Snap to Laptop: no text, but a picture (and the phone takes pictures): send it as is.
        if not text and self.headers.get("X-Omni-Accept-Image") == "1":
            try:
                image = get_clipboard_image()
            except ImageTooLarge:
                return self._send(413, {"ok": False, "error": "That picture is over 30 MB"})
            except Exception as e:
                print(f"[{time.strftime('%H:%M:%S')}] Clipboard picture error: {e!r}")
                return self._send(500, {"ok": False, "error": "could not read the clipboard picture"})
            if image:
                data, mime = image
                print(f"[{time.strftime('%H:%M:%S')}] Sent a picture ({size_label(len(data))}) to phone")
                return self._send_image(data, mime)
        if not text:
            return self._send(200, {"ok": True, "text": "", "empty": True})
        print(f"[{time.strftime('%H:%M:%S')}] Sent {len(text)} chars to phone: {safe_preview(text)}")
        self._send(200, {"ok": True, "text": text})

    def do_POST(self):
        if self.path in ("/ghost/start", "/ghost/stop", "/ghost/sent"):
            if not self._pin_ok():
                return self._send(401, {"ok": False, "error": "wrong PIN"})
            payload, err = self._read_json()
            if err:
                payload = {}
            if self.path == "/ghost/sent":
                session, send_id = payload.get("session"), payload.get("send")
                if not isinstance(session, int) or not isinstance(send_id, int):
                    return self._send(400, {"ok": False, "error": "bad send report"})
                message = payload.get("message") if isinstance(payload.get("message"), str) else ""
                GHOST.report_sent(session, send_id, {
                    "ok": payload.get("ok") is True,
                    "cleared": payload.get("cleared") is True,
                    "message": message[:120],
                })
                return self._send(200, {"ok": True})
            if self.path == "/ghost/start":
                if not UI_AVAILABLE:
                    return self._send(501, {"ok": False, "error": "Ghost Keyboard needs Tkinter on the laptop"})
                app = payload.get("app") if isinstance(payload.get("app"), str) else ""
                session = GHOST.start(app[:40])
                UI_QUEUE.put(("open", session, app[:40]))
                return self._send(200, {"ok": True, "session": session})
            session = payload.get("session")
            GHOST.stop(session if isinstance(session, int) else None)
            return self._send(200, {"ok": True})
        if self.path == "/clip/image":
            if not self._pin_ok():
                print(f"[{time.strftime('%H:%M:%S')}] Rejected picture with wrong PIN from {self.client_address[0]}")
                return self._send(401, {"ok": False, "error": "wrong PIN"})
            fling = self.headers.get("X-Omni-Open") == "1"
            data, err = self._read_image(MAX_ORIGINAL_BYTES if fling else MAX_IMAGE_BYTES)
            if err:
                return self._send(err[0], {"ok": False, "error": err[1]})
            kind = original_type(data) if fling else image_type(data)
            if not kind:
                return self._send(400, {"ok": False, "error": "That isn't a JPEG or PNG picture"})
            if fling:
                # Fling: the picture as sent (an original photo keeps its name), shown at once;
                # the clipboard follows in the background (a 50 MP photo takes PowerShell seconds).
                given = urllib.parse.unquote_plus(self.headers.get("X-Omni-Name") or "")
                try:
                    path = save_snap(data, kind[1], safe_name(given, kind[1]))
                    if not os.environ.get("OMNI_FAKE_CLIP"):
                        os.startfile(path)
                except OSError as e:
                    print(f"[{time.strftime('%H:%M:%S')}] Fling picture error: {e!r}")
                    return self._send(500, {"ok": False, "error": "could not open the picture"})
                threading.Thread(target=clipboard_quietly, args=(path,), daemon=True).start()
                name = os.path.basename(path)
                print(f"[{time.strftime('%H:%M:%S')}] Fling: picture ({size_label(len(data))}) opened, saved as {name}")
                return self._send(200, {"ok": True, "message": "Picture opened on laptop", "saved": name})
            try:
                path = save_snap(data, kind[1])
                set_clipboard_image(path)
            except Exception as e:
                print(f"[{time.strftime('%H:%M:%S')}] Snap error: {e!r}")
                return self._send(500, {"ok": False, "error": "could not put the picture on the clipboard"})
            name = os.path.basename(path)
            print(f"[{time.strftime('%H:%M:%S')}] Snap: picture ({size_label(len(data))}) on the clipboard, saved as {name}")
            return self._send(200, {"ok": True, "message": "Picture on laptop clipboard", "saved": name})
        if self.path not in ("/clip", "/cmd"):
            return self._send(404, {"ok": False, "error": "not found"})
        if not self._pin_ok():
            print(f"[{time.strftime('%H:%M:%S')}] Rejected request with wrong PIN from {self.client_address[0]}")
            return self._send(401, {"ok": False, "error": "wrong PIN"})
        payload, err = self._read_json()
        if err:
            return self._send(err[0], {"ok": False, "error": err[1]})
        if self.path == "/cmd":
            if payload.get("cmd") == "unlock":
                status, reply = forward_unlock(payload)
                return self._send(status, reply)
            cmd = payload.get("cmd")
            arg = payload.get("arg") or ""
            if not isinstance(cmd, str) or not isinstance(arg, str):
                return self._send(400, {"ok": False, "error": "bad command"})
            try:
                message = run_command(cmd.strip().lower(), arg)
            except ValueError as e:
                return self._send(400, {"ok": False, "error": str(e)})
            except Exception as e:
                print(f"[{time.strftime('%H:%M:%S')}] Command error: {e!r}")
                return self._send(500, {"ok": False, "error": "command failed"})
            print(f"[{time.strftime('%H:%M:%S')}] Command: {cmd} {safe_preview(arg)}")
            return self._send(200, {"ok": True, "message": message})
        text = payload.get("text")
        if not isinstance(text, str) or text == "":
            return self._send(400, {"ok": False, "error": "bad JSON, expected {\"text\": \"...\"}"})
        try:
            set_clipboard(text)
        except Exception as e:  # clip.exe missing or failed
            print(f"[{time.strftime('%H:%M:%S')}] Clipboard error: {e!r}")
            return self._send(500, {"ok": False, "error": "could not set clipboard"})
        print(f"[{time.strftime('%H:%M:%S')}] Copied {len(text)} chars: {safe_preview(text)}")
        self._send(200, {"ok": True, "chars": len(text)})

    def log_message(self, fmt, *args):
        pass  # keep the console clean


# ---------------------------------------------------------------- IPv4 + IPv6, Find my laptop
class DualStackServer(ThreadingHTTPServer):
    """Listens on IPv6 and IPv4 at once: some hotspots (an iPhone's) give phones IPv6 only."""
    address_family = socket.AF_INET6

    def server_bind(self):
        try:
            self.socket.setsockopt(socket.IPPROTO_IPV6, socket.IPV6_V6ONLY, 0)
        except (AttributeError, OSError):
            pass
        super().server_bind()


def make_server():
    """IPv4 + IPv6 where the laptop has IPv6, else IPv4 only (as before)."""
    try:
        return DualStackServer(("::", PORT), Handler)
    except OSError:
        return ThreadingHTTPServer(("0.0.0.0", PORT), Handler)


DISCOVERY_ASK = b"OMNI?"  # Find my laptop (receiver 5.1+)


def laptop_addresses():
    """This laptop's IPv4 and global IPv6 addresses (what a phone can connect to)."""
    v4, v6 = [], []
    try:
        for family, _, _, _, addr in socket.getaddrinfo(socket.gethostname(), None):
            ip = addr[0].split("%")[0]
            if family == socket.AF_INET and not ip.startswith("127.") and ip not in v4:
                v4.append(ip)
            elif family == socket.AF_INET6 and not ip.lower().startswith(("fe80", "::1")) and ip not in v6:
                v6.append(ip)
    except OSError:
        pass
    lan = local_ip()
    if lan and not lan.startswith("127.") and lan not in v4:
        v4.insert(0, lan)
    return v4, v6


def discovery_reply():
    """The answer to "OMNI?": where to reach this receiver. Nothing secret (no PIN)."""
    v4, v6 = laptop_addresses()
    return json.dumps({"omni": 5, "host": socket.gethostname(), "port": PORT, "ipv4": v4, "ipv6": v6}).encode("utf-8")


def run_discovery(stop=None, on_socket=None):
    """Find my laptop: answers "OMNI?" sent to this port over UDP (IPv6 all-nodes multicast or
    IPv4 broadcast) with discovery_reply(). It only tells where the receiver is.
    Ends when the threading.Event stop is set (on_socket gets the socket, to close it then)."""
    try:
        sock = socket.socket(socket.AF_INET6, socket.SOCK_DGRAM)
        try:
            sock.setsockopt(socket.IPPROTO_IPV6, socket.IPV6_V6ONLY, 0)
        except (AttributeError, OSError):
            pass
        sock.bind(("::", PORT))
    except OSError:
        try:
            sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            sock.bind(("0.0.0.0", PORT))
        except OSError as e:
            print(f"Find my laptop is off (UDP port {PORT}: {e})")
            return
    if on_socket is not None:
        on_socket(sock)
    joined = set()
    next_join = 0.0
    sock.settimeout(5)
    while stop is None or not stop.is_set():
        # Windows only hands a program the multicast groups it joined: join the IPv6 all-nodes
        # group (where the phone asks) on every adapter, again every 30 s for new networks.
        if sock.family == socket.AF_INET6 and time.monotonic() >= next_join:
            join_all_nodes(sock, joined)
            next_join = time.monotonic() + 30
        try:
            data, sender = sock.recvfrom(64)
            if data.strip() == DISCOVERY_ASK:
                sock.sendto(discovery_reply(), sender)
        except socket.timeout:
            pass
        except OSError:
            if stop is not None and stop.is_set():
                break
            time.sleep(0.5)
    try:
        sock.close()
    except OSError:
        pass


ALL_NODES = "ff02::1"
MAX_INTERFACE_INDEX = 64


def join_all_nodes(sock, joined):
    """Joins ff02::1 on each network adapter (by index) not joined yet; adapters without IPv6 refuse."""
    import struct
    group = socket.inet_pton(socket.AF_INET6, ALL_NODES)
    for index in range(1, MAX_INTERFACE_INDEX + 1):
        if index in joined:
            continue
        try:
            sock.setsockopt(socket.IPPROTO_IPV6, socket.IPV6_JOIN_GROUP, group + struct.pack("@I", index))
            joined.add(index)
        except OSError:
            pass


# ---------------------------------------------------------------- Hands-free: one copy, log, tray icon
ERROR_ALREADY_EXISTS = 183
INSTANCE_MUTEX = "Local\\OmniBarReceiver"
LOG_MAX_BYTES = 512_000
_instance_lock = None  # held for the life of the process


def claim_single_instance(wait_seconds=0.0):
    """True if no other receiver runs (a named Windows mutex, freed when the process ends).
    With wait_seconds, waits that long for the other one to quit (a restart). Not Windows: True."""
    global _instance_lock
    if os.name != "nt":
        return True
    import ctypes
    kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel32.CreateMutexW.argtypes = [ctypes.c_void_p, ctypes.c_bool, ctypes.c_wchar_p]
    kernel32.CreateMutexW.restype = ctypes.c_void_p
    kernel32.CloseHandle.argtypes = [ctypes.c_void_p]
    deadline = time.monotonic() + wait_seconds
    while True:
        ctypes.set_last_error(0)
        handle = kernel32.CreateMutexW(None, False, INSTANCE_MUTEX)
        if handle and ctypes.get_last_error() != ERROR_ALREADY_EXISTS:
            _instance_lock = handle
            return True
        if handle:
            kernel32.CloseHandle(handle)
        if time.monotonic() >= deadline:
            return False
        time.sleep(0.25)


def log_to_file():
    """Started hidden (pythonw) there is no console: print() and errors go to receiver.log."""
    if sys.stdout is not None:
        return
    try:
        os.makedirs(APP_DIR, exist_ok=True)
        if os.path.exists(LOG_FILE) and os.path.getsize(LOG_FILE) > LOG_MAX_BYTES:
            with open(LOG_FILE, "rb") as f:
                f.seek(-LOG_MAX_BYTES // 2, os.SEEK_END)
                tail = f.read()
            with open(LOG_FILE, "wb") as f:
                f.write(tail)
        sys.stdout = sys.stderr = open(LOG_FILE, "a", encoding="utf-8", buffering=1)
    except OSError:
        pass


def tell_already_running(has_console):
    """A second start (the Start menu shortcut, a double-click, the command) just says so."""
    lines = ["Omni-Bar receiver is already running.",
             "Look for its icon next to the clock (under ^ if it isn't shown)."]
    running_pin = str(SAVED.get("pin") or "")
    if ARGS and (running_pin != PIN or SAVED.get("port") != PORT):
        save_settings()  # the restart reads them
        lines.append(f"It uses PIN {running_pin or '?'}. To switch to PIN {PIN}, port {PORT}: "
                     "click its icon, then Restart.")
    if has_console or os.name != "nt":
        print("\n".join(lines))
        return
    import ctypes
    MB_ICONINFORMATION, MB_SETFOREGROUND = 0x40, 0x10000
    ctypes.WinDLL("user32").MessageBoxW(None, "\n\n".join(lines), "Omni-Bar receiver",
                                        MB_ICONINFORMATION | MB_SETFOREGROUND)


def pythonw_path():
    """pythonw.exe next to this Python (runs without a window), else this Python."""
    exe = sys.executable
    hidden = os.path.join(os.path.dirname(exe), "pythonw.exe")
    return hidden if os.path.exists(hidden) else exe


def restart_receiver():
    """Starts a fresh hidden copy (it waits for this one to quit, then uses the remembered PIN
    and port), then quits."""
    print(f"[{time.strftime('%H:%M:%S')}] Restarting (from the icon)")
    script = os.path.abspath(__file__)
    DETACHED_PROCESS, CREATE_NEW_PROCESS_GROUP = 0x8, 0x200
    subprocess.Popen([pythonw_path(), script, "--wait"], cwd=os.path.dirname(script),
                     creationflags=DETACHED_PROCESS | CREATE_NEW_PROCESS_GROUP, close_fds=True)
    os._exit(0)


class Receiver:
    """What the phone talks to: the HTTP server and the Find my laptop answers. The tray icon
    stops and starts it any time; the process (and the icon) stay."""

    def __init__(self):
        self._lock = threading.Lock()
        self._server = None
        self._stop = None
        self._udp = []

    @property
    def running(self):
        return self._server is not None

    def start(self):
        """Starts listening. None when it runs, else why it couldn't."""
        with self._lock:
            if self._server is not None:
                return None
            try:
                server = make_server()
            except OSError as e:
                return f"port {PORT} is in use ({e.strerror or e})"
            server.daemon_threads = True
            threading.Thread(target=server.serve_forever, daemon=True).start()
            stop = threading.Event()
            udp = []
            threading.Thread(target=run_discovery, args=(stop, udp.append), daemon=True).start()
            self._server, self._stop, self._udp = server, stop, udp
        print(f"[{time.strftime('%H:%M:%S')}] Receiver on (port {PORT})")
        return None

    def stop(self):
        """Stops listening: the phone can't reach the laptop until start()."""
        with self._lock:
            server, stop, udp = self._server, self._stop, self._udp
            if server is None:
                return
            self._server, self._stop, self._udp = None, None, []
        stop.set()
        for sock in udp:
            try:
                sock.close()
            except OSError:
                pass
        server.shutdown()
        server.server_close()
        print(f"[{time.strftime('%H:%M:%S')}] Receiver off")


RECEIVER = Receiver()

TRAY_COLOR = (0x47, 0x57, 0xA6)       # Omni indigo: running
TRAY_COLOR_OFF = (0x8E, 0x8E, 0x93)   # grey: stopped
TRAY_ICON_SIZES = (16, 20, 24, 32, 40, 48)
TRAY_SUPERSAMPLE = 4


def make_tray_icon(color=TRAY_COLOR, name="receiver.ico"):
    """Omni-Bar's icon (a white bar in a circle of color) as a .ico file in APP_DIR; its path."""
    import struct
    images = []
    for n in TRAY_ICON_SIZES:
        pixels = bytearray()
        s = TRAY_SUPERSAMPLE
        for row in range(n - 1, -1, -1):  # .ico rows go bottom-up
            for col in range(n):
                circle = bar = 0
                for sy in range(s):
                    for sx in range(s):
                        u = (col + (sx + 0.5) / s) / n * 2 - 1
                        v = (row + (sy + 0.5) / s) / n * 2 - 1
                        if u * u + v * v <= 0.94 * 0.94:
                            circle += 1
                            # The bar: a pill from u = -0.56 to 0.56, 0.36 tall.
                            du = max(abs(u) - 0.38, 0.0)
                            if du * du + v * v <= 0.18 * 0.18:
                                bar += 1
                if circle == 0:
                    pixels += b"\0\0\0\0"
                    continue
                t = bar / circle
                r, g, b = (round(c + (255 - c) * t) for c in color)
                pixels += bytes((b, g, r, round(255 * circle / (s * s))))
        mask = bytes(((n + 31) // 32) * 4 * n)
        header = struct.pack("<IiiHHIIiiII", 40, n, 2 * n, 1, 32, 0, len(pixels) + len(mask), 0, 0, 0, 0)
        images.append((n, header + bytes(pixels) + mask))
    offset = 6 + 16 * len(images)
    data = struct.pack("<HHH", 0, 1, len(images))
    for n, image in images:
        data += struct.pack("<BBBBHHII", n, n, 0, 0, 1, 32, len(image), offset)
        offset += len(image)
    path = os.path.join(APP_DIR, name)
    os.makedirs(APP_DIR, exist_ok=True)
    with open(path, "wb") as f:
        f.write(data + b"".join(image for _, image in images))
    return path


def run_tray():
    """The icon next to the clock (Windows): shows that the receiver runs, its PIN and address;
    click it to Stop / Start (any time) or Restart. Runs on its own thread with its own window."""
    import ctypes
    from ctypes import wintypes
    user32 = ctypes.WinDLL("user32", use_last_error=True)
    shell32 = ctypes.WinDLL("shell32", use_last_error=True)
    kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
    LRESULT = ctypes.c_ssize_t
    WNDPROC = ctypes.WINFUNCTYPE(LRESULT, wintypes.HWND, wintypes.UINT, wintypes.WPARAM, wintypes.LPARAM)

    class WNDCLASSW(ctypes.Structure):
        _fields_ = [("style", wintypes.UINT), ("lpfnWndProc", WNDPROC), ("cbClsExtra", ctypes.c_int),
                    ("cbWndExtra", ctypes.c_int), ("hInstance", wintypes.HINSTANCE), ("hIcon", wintypes.HICON),
                    ("hCursor", wintypes.HANDLE), ("hbrBackground", wintypes.HBRUSH),
                    ("lpszMenuName", wintypes.LPCWSTR), ("lpszClassName", wintypes.LPCWSTR)]

    class NOTIFYICONDATAW(ctypes.Structure):
        _fields_ = [("cbSize", wintypes.DWORD), ("hWnd", wintypes.HWND), ("uID", wintypes.UINT),
                    ("uFlags", wintypes.UINT), ("uCallbackMessage", wintypes.UINT), ("hIcon", wintypes.HICON),
                    ("szTip", wintypes.WCHAR * 128), ("dwState", wintypes.DWORD), ("dwStateMask", wintypes.DWORD),
                    ("szInfo", wintypes.WCHAR * 256), ("uVersion", wintypes.UINT),
                    ("szInfoTitle", wintypes.WCHAR * 64), ("dwInfoFlags", wintypes.DWORD),
                    ("guidItem", ctypes.c_byte * 16), ("hBalloonIcon", wintypes.HICON)]

    user32.DefWindowProcW.argtypes = [wintypes.HWND, wintypes.UINT, wintypes.WPARAM, wintypes.LPARAM]
    user32.DefWindowProcW.restype = LRESULT
    user32.RegisterClassW.argtypes = [ctypes.POINTER(WNDCLASSW)]
    user32.RegisterClassW.restype = wintypes.ATOM
    user32.CreateWindowExW.argtypes = [wintypes.DWORD, wintypes.LPCWSTR, wintypes.LPCWSTR, wintypes.DWORD,
                                       ctypes.c_int, ctypes.c_int, ctypes.c_int, ctypes.c_int, wintypes.HWND,
                                       wintypes.HMENU, wintypes.HINSTANCE, wintypes.LPVOID]
    user32.CreateWindowExW.restype = wintypes.HWND
    user32.RegisterWindowMessageW.argtypes = [wintypes.LPCWSTR]
    user32.RegisterWindowMessageW.restype = wintypes.UINT
    user32.LoadImageW.argtypes = [wintypes.HINSTANCE, wintypes.LPCWSTR, wintypes.UINT, ctypes.c_int, ctypes.c_int,
                                  wintypes.UINT]
    user32.LoadImageW.restype = wintypes.HANDLE
    user32.LoadIconW.argtypes = [wintypes.HINSTANCE, wintypes.LPVOID]
    user32.LoadIconW.restype = wintypes.HICON
    user32.GetSystemMetrics.argtypes = [ctypes.c_int]
    user32.CreatePopupMenu.restype = wintypes.HMENU
    user32.AppendMenuW.argtypes = [wintypes.HMENU, wintypes.UINT, ctypes.c_size_t, wintypes.LPCWSTR]
    user32.TrackPopupMenu.argtypes = [wintypes.HMENU, wintypes.UINT, ctypes.c_int, ctypes.c_int, ctypes.c_int,
                                      wintypes.HWND, wintypes.LPVOID]
    user32.DestroyMenu.argtypes = [wintypes.HMENU]
    user32.SetForegroundWindow.argtypes = [wintypes.HWND]
    user32.GetCursorPos.argtypes = [ctypes.POINTER(wintypes.POINT)]
    user32.PostMessageW.argtypes = [wintypes.HWND, wintypes.UINT, wintypes.WPARAM, wintypes.LPARAM]
    user32.GetMessageW.argtypes = [ctypes.POINTER(wintypes.MSG), wintypes.HWND, wintypes.UINT, wintypes.UINT]
    user32.TranslateMessage.argtypes = [ctypes.POINTER(wintypes.MSG)]
    user32.DispatchMessageW.argtypes = [ctypes.POINTER(wintypes.MSG)]
    user32.DispatchMessageW.restype = LRESULT
    shell32.Shell_NotifyIconW.argtypes = [wintypes.DWORD, ctypes.POINTER(NOTIFYICONDATAW)]
    kernel32.GetModuleHandleW.argtypes = [wintypes.LPCWSTR]
    kernel32.GetModuleHandleW.restype = wintypes.HMODULE

    NIM_ADD, NIM_MODIFY, NIM_DELETE = 0, 1, 2
    NIF_MESSAGE, NIF_ICON, NIF_TIP, NIF_INFO = 1, 2, 4, 0x10
    NIIF_INFO, NIIF_WARNING = 1, 2
    TRAY_MESSAGE = 0x8000 + 1  # WM_APP + 1
    WM_NULL, WM_LBUTTONUP, WM_RBUTTONUP = 0, 0x202, 0x205
    MF_GRAYED, MF_SEPARATOR = 0x1, 0x800
    TPM_RIGHTBUTTON, TPM_NONOTIFY, TPM_RETURNCMD = 0x2, 0x80, 0x100
    IMAGE_ICON, LR_LOADFROMFILE, SM_CXSMICON, IDI_APPLICATION = 1, 0x10, 49, 32512
    START, STOP, RESTART = 1, 2, 3

    instance = kernel32.GetModuleHandleW(None)
    taskbar_created = user32.RegisterWindowMessageW("TaskbarCreated")
    size = user32.GetSystemMetrics(SM_CXSMICON) or 16
    fallback = user32.LoadIconW(None, ctypes.c_void_p(IDI_APPLICATION))

    def load_icon(color, name):
        try:
            return user32.LoadImageW(None, make_tray_icon(color, name), IMAGE_ICON, size, size,
                                     LR_LOADFROMFILE) or fallback
        except OSError:
            return fallback

    icon_on = load_icon(TRAY_COLOR, "receiver.ico")
    icon_off = load_icon(TRAY_COLOR_OFF, "receiver-off.ico")

    data = NOTIFYICONDATAW()
    data.cbSize = ctypes.sizeof(NOTIFYICONDATAW)
    data.uID = 1
    data.uCallbackMessage = TRAY_MESSAGE

    def show_state():
        """The icon and its hover text follow RECEIVER: indigo = on, grey = off."""
        data.uFlags = NIF_MESSAGE | NIF_ICON | NIF_TIP
        if RECEIVER.running:
            data.hIcon = icon_on
            data.szTip = f"Omni-Bar receiver: on · PIN {PIN}"[:127]
        else:
            data.hIcon = icon_off
            data.szTip = "Omni-Bar receiver: off (click to start)"
        return data

    def notify(title, text, warning=False):
        """A short Windows notification from the icon."""
        show_state()
        data.uFlags |= NIF_INFO
        data.szInfoTitle = title[:63]
        data.szInfo = text[:255]
        data.dwInfoFlags = NIIF_WARNING if warning else NIIF_INFO
        shell32.Shell_NotifyIconW(NIM_MODIFY, ctypes.byref(data))
        data.uFlags &= ~NIF_INFO

    def show_menu(hwnd):
        menu = user32.CreatePopupMenu()
        if RECEIVER.running:
            user32.AppendMenuW(menu, MF_GRAYED, 0, f"Omni-Bar receiver is on · PIN {PIN}")
            user32.AppendMenuW(menu, MF_GRAYED, 0, f"{socket.gethostname()} · {local_ip()} · port {PORT}")
            user32.AppendMenuW(menu, MF_SEPARATOR, 0, None)
            user32.AppendMenuW(menu, 0, STOP, "Stop")
            user32.AppendMenuW(menu, 0, RESTART, "Restart")
        else:
            user32.AppendMenuW(menu, MF_GRAYED, 0, "Omni-Bar receiver is off")
            user32.AppendMenuW(menu, MF_SEPARATOR, 0, None)
            user32.AppendMenuW(menu, 0, START, "Start")
        point = wintypes.POINT()
        user32.GetCursorPos(ctypes.byref(point))
        user32.SetForegroundWindow(hwnd)  # so the menu closes when clicking elsewhere
        choice = user32.TrackPopupMenu(menu, TPM_RIGHTBUTTON | TPM_NONOTIFY | TPM_RETURNCMD,
                                       point.x, point.y, 0, hwnd, None)
        user32.PostMessageW(hwnd, WM_NULL, 0, 0)
        user32.DestroyMenu(menu)
        if choice == START:
            error = RECEIVER.start()
            if error:
                print(f"[{time.strftime('%H:%M:%S')}] Could not start: {error}")
                notify("Omni-Bar receiver couldn't start", f"{error[:1].upper()}{error[1:]}.", warning=True)
            else:
                notify("Omni-Bar receiver is on", f"PIN {PIN} · {local_ip()}")
        elif choice == STOP:
            RECEIVER.stop()
            notify("Omni-Bar receiver is off", "The phone can't reach this laptop. Click the icon to start it again.")
        elif choice == RESTART:
            shell32.Shell_NotifyIconW(NIM_DELETE, ctypes.byref(data))
            restart_receiver()

    def window_proc(hwnd, msg, wparam, lparam):
        if msg == TRAY_MESSAGE and (lparam & 0xFFFF) in (WM_LBUTTONUP, WM_RBUTTONUP):
            show_menu(hwnd)
            return 0
        if msg == taskbar_created and taskbar_created:  # Explorer restarted: show the icon again
            shell32.Shell_NotifyIconW(NIM_ADD, ctypes.byref(show_state()))
            return 0
        return user32.DefWindowProcW(hwnd, msg, wparam, lparam)

    proc = WNDPROC(window_proc)  # kept alive for the window's life
    window_class = WNDCLASSW()
    window_class.lpfnWndProc = proc
    window_class.hInstance = instance
    window_class.lpszClassName = "OmniBarReceiverTray"
    if not user32.RegisterClassW(ctypes.byref(window_class)):
        print("No tray icon (could not register its window)")
        return
    # A hidden top-level window (never shown): it gets the icon's clicks and "TaskbarCreated".
    hwnd = user32.CreateWindowExW(0, "OmniBarReceiverTray", "Omni-Bar receiver", 0, 0, 0, 0, 0,
                                  None, None, instance, None)
    if not hwnd:
        print("No tray icon (could not create its window)")
        return
    data.hWnd = hwnd
    for _ in range(30):  # at sign-in the taskbar may not be there yet
        if shell32.Shell_NotifyIconW(NIM_ADD, ctypes.byref(show_state())):
            break
        time.sleep(2)
    msg = wintypes.MSG()
    while user32.GetMessageW(ctypes.byref(msg), None, 0, 0) > 0:
        user32.TranslateMessage(ctypes.byref(msg))
        user32.DispatchMessageW(ctypes.byref(msg))
    del proc


# ---------------------------------------------------------------- One-time setup (--install)
# `python omni_windows_receiver.py --install [PIN] [PORT]` sets a laptop up once: the receiver
# starts hidden at sign-in (Startup folder + Start menu shortcuts), a Task Scheduler task starts
# it again within 5 minutes or on unlock if it ever ended, the PIN and port are remembered, and
# it starts now. `--uninstall` takes all of that away again (the remembered PIN stays).

SHORTCUT_NAME = "Omni-Bar receiver.lnk"
KEEPALIVE_TASK = "Omni-Bar receiver keep-alive"

PS_INSTALL = r"""
$py = $env:OMNI_PYTHONW; $script = $env:OMNI_SCRIPT; $dir = Split-Path $script; $ico = $env:OMNI_ICON
$shell = New-Object -ComObject WScript.Shell
foreach ($folder in @([Environment]::GetFolderPath('Startup'), [Environment]::GetFolderPath('Programs'))) {
    $link = $shell.CreateShortcut((Join-Path $folder $env:OMNI_SHORTCUT))
    $link.TargetPath = $py
    $link.Arguments = '"' + $script + '"'
    $link.WorkingDirectory = $dir
    if ($ico) { $link.IconLocation = "$ico,0" }
    $link.Description = 'Omni-Bar receiver: phone to laptop clipboard, pictures, Fling and commands'
    $link.Save()
}
$user = "$env:USERDOMAIN\$env:USERNAME"
$action = New-ScheduledTaskAction -Execute $py -Argument ('"' + $script + '" --keepalive') -WorkingDirectory $dir
$every = New-ScheduledTaskTrigger -Once -At (Get-Date).AddMinutes(1) -RepetitionInterval (New-TimeSpan -Minutes 5)
$class = Get-CimClass -Namespace Root/Microsoft/Windows/TaskScheduler -ClassName MSFT_TaskSessionStateChangeTrigger
$unlock = New-CimInstance -CimClass $class -ClientOnly
$unlock.StateChange = 8
$unlock.UserId = $user
$settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -ExecutionTimeLimit (New-TimeSpan -Seconds 0) -MultipleInstances IgnoreNew -StartWhenAvailable
$principal = New-ScheduledTaskPrincipal -UserId $user -LogonType Interactive -RunLevel Limited
Register-ScheduledTask -TaskName $env:OMNI_TASK -Description 'Starts the Omni-Bar receiver if it is not running.' -Action $action -Trigger @($every, $unlock) -Settings $settings -Principal $principal -Force | Out-Null
'installed'
"""

PS_UNINSTALL = r"""
foreach ($folder in @([Environment]::GetFolderPath('Startup'), [Environment]::GetFolderPath('Programs'))) {
    $path = Join-Path $folder $env:OMNI_SHORTCUT
    if (Test-Path $path) { Remove-Item $path -Force }
}
Unregister-ScheduledTask -TaskName $env:OMNI_TASK -Confirm:$false -ErrorAction SilentlyContinue
Get-CimInstance Win32_Process -Filter "Name like 'python%'" | Where-Object {
    $_.ProcessId -ne [int]$env:OMNI_SELF -and $_.CommandLine -like '*omni_windows_receiver.py*'
} | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
'uninstalled'
"""


def run_setup_script(script):
    """Runs a setup PowerShell script with the receiver's paths; (ok, output)."""
    env = {**os.environ, "OMNI_PYTHONW": pythonw_path(), "OMNI_SCRIPT": os.path.abspath(__file__),
           "OMNI_SHORTCUT": SHORTCUT_NAME, "OMNI_TASK": KEEPALIVE_TASK, "OMNI_SELF": str(os.getpid())}
    try:
        env["OMNI_ICON"] = make_tray_icon()
    except OSError:
        env["OMNI_ICON"] = ""
    result = subprocess.run(["powershell", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                             "-Command", script], env=env, capture_output=True, text=True, timeout=60,
                            creationflags=0x08000000)
    output = (result.stdout + result.stderr).strip()
    return result.returncode == 0 and "Exception" not in result.stderr, output


def receiver_running():
    """True if a receiver already runs on this laptop (its single-copy lock is taken)."""
    if os.name != "nt":
        return False
    import ctypes
    kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel32.CreateMutexW.argtypes = [ctypes.c_void_p, ctypes.c_bool, ctypes.c_wchar_p]
    kernel32.CreateMutexW.restype = ctypes.c_void_p
    kernel32.CloseHandle.argtypes = [ctypes.c_void_p]
    ctypes.set_last_error(0)
    handle = kernel32.CreateMutexW(None, False, INSTANCE_MUTEX)
    running = ctypes.get_last_error() == ERROR_ALREADY_EXISTS
    if handle:
        kernel32.CloseHandle(handle)
    return running


def install():
    """--install: set up once (see the section comment). Exit code 0 when done."""
    if os.name != "nt":
        print("--install is for Windows.")
        return 1
    save_settings()
    print("Setting up the Omni-Bar receiver on this laptop...")
    ok, output = run_setup_script(PS_INSTALL)
    if not ok:
        print("Setup didn't finish:\n" + output[-800:])
        return 1
    running = receiver_running()
    if not running:
        script = os.path.abspath(__file__)
        subprocess.Popen([pythonw_path(), script, "--keepalive"], cwd=os.path.dirname(script),
                         creationflags=0x8 | 0x200, close_fds=True)  # detached, its own group
    print("=" * 60)
    print("  Done. The Omni-Bar receiver now runs by itself:")
    print("   - it starts hidden every time you sign in to Windows,")
    print("   - it starts again within 5 minutes (or when you unlock) if it ever ends,")
    print("   - its icon next to the clock shows it's on; click it to Stop, Start or Restart.")
    print(f"  PIN {PIN}, port {PORT} (remembered). Laptop IP now: {local_ip()}")
    if running:
        print("  It was already running: to use this PIN and port, click its icon, then Restart.")
    print("  First time only: if Windows Firewall asks, allow Python on private networks.")
    print("  To undo all of this: python omni_windows_receiver.py --uninstall")
    print("=" * 60)
    return 0


def uninstall():
    """--uninstall: no more starting by itself; stops the running receiver."""
    if os.name != "nt":
        print("--uninstall is for Windows.")
        return 1
    ok, output = run_setup_script(PS_UNINSTALL)
    print("The Omni-Bar receiver won't start by itself any more and has stopped." if ok
          else "Couldn't undo everything:\n" + output[-800:])
    return 0 if ok else 1


def promote_tray_icon():
    """Windows 11 hides a new tray icon under ^: show ours on the taskbar the first time it
    appears (if the user has hidden it since, that choice stays)."""
    if os.name != "nt":
        return
    import winreg
    exe = pythonw_path().lower()
    try:
        root = winreg.OpenKey(winreg.HKEY_CURRENT_USER, r"Control Panel\NotifyIconSettings")
    except OSError:
        return
    with root:
        index = 0
        while True:
            try:
                name = winreg.EnumKey(root, index)
            except OSError:
                break
            index += 1
            try:
                with winreg.OpenKey(root, name, 0, winreg.KEY_READ | winreg.KEY_SET_VALUE) as key:
                    path = str(winreg.QueryValueEx(key, "ExecutablePath")[0]).lower()
                    tip = str(winreg.QueryValueEx(key, "InitialTooltip")[0]) if path == exe else ""
                    if path != exe or not tip.startswith("Omni-Bar receiver"):
                        continue
                    try:
                        winreg.QueryValueEx(key, "IsPromoted")
                    except OSError:
                        winreg.SetValueEx(key, "IsPromoted", 0, winreg.REG_DWORD, 1)
            except OSError:
                continue


def run_tray_safely():
    try:
        run_tray()
    except Exception as e:  # the receiver works without its icon
        print(f"No tray icon: {e!r}")


def main():
    if "--install" in FLAGS:
        sys.exit(install())
    if "--uninstall" in FLAGS:
        sys.exit(uninstall())
    has_console = sys.stdout is not None
    log_to_file()
    keepalive = "--keepalive" in FLAGS
    if not claim_single_instance(10 if "--wait" in FLAGS else 0):
        if not keepalive:
            tell_already_running(has_console)
        return
    save_settings()
    if not has_console:
        how = "keep-alive" if keepalive else "restart" if "--wait" in FLAGS else "start"
        print(f"--- {time.strftime('%Y-%m-%d %H:%M:%S')} Omni-Bar receiver 6.5 ({how}, pid {os.getpid()})")
    error = RECEIVER.start()
    if error:
        print(f"Could not start: {error}")
        print("Another program may be using it. Try: python omni_windows_receiver.py <PIN> 8766")
        sys.exit(1)
    if os.name == "nt":
        threading.Thread(target=run_tray_safely, daemon=True).start()
        threading.Thread(target=warm_catch_helper, daemon=True).start()
        # Explorer records the icon a moment after it first shows.
        threading.Timer(8.0, promote_tray_icon).start()
    print("=" * 52)
    print("  Omni-Bar receiver is running")
    print(f"  Laptop IP : {local_ip()}")
    print(f"  Port      : {PORT}")
    print(f"  PIN       : {PIN}")
    print("=" * 52)
    print("Type the IP, port and PIN into the Omni-Bar app.")
    print("Keep this window open. Press Ctrl+C to stop.")
    print("(Or start it hidden with pythonw: it then shows an icon next to the clock.)")
    print()
    print("Phone can't connect? Check these:")
    print("  1. Phone and laptop are on the same Wi-Fi.")
    print("  2. Windows Settings > Network & internet > Wi-Fi > your network")
    print("     > Network profile type = Private.")
    print("  3. When Windows Firewall asks, allow Python on Private networks.")
    print()
    global UI_AVAILABLE
    try:
        import tkinter  # noqa: F401  (ships with the python.org installer)
        UI_AVAILABLE = True
    except ImportError:
        print("Note: Tkinter not found, so Ghost Keyboard is off. Everything else works.")
    try:
        if UI_AVAILABLE:
            run_ui_loop()
        else:
            while True:  # the receiver runs on its own threads; the icon can stop and start it
                time.sleep(3600)
    except KeyboardInterrupt:
        print("\nStopped.")
    finally:
        RECEIVER.stop()


if __name__ == "__main__":
    main()
