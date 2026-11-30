"""Deterministic development-only RSS/Atom/audio server; never packaged in the app.

Run: python verification/tools/fixture_server.py
Then: adb -s emulator-5554 reverse tcp:8765 tcp:8765
Subscribe to http://127.0.0.1:8765/feed/field.xml (also signal, pages, night).
GET /advance adds a genuinely new Field Notes episode; /reset restores feed state.
"""

from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from datetime import datetime, timezone, timedelta
from email.utils import format_datetime
import io
import math
import re
import struct
import wave
import zlib

HOST = "http://127.0.0.1:8765"
SHOWS = {
    "field": ("Field Notes", (192, 109, 67), "Outside, one story at a time.", 5),
    "signal": ("The Long Signal", (67, 124, 153), "Conversations about a changing world.", 105),
    "pages": ("Between the Pages", (158, 143, 100), "Books and the people behind them.", 2),
    "night": ("After Hours", (100, 85, 139), "Small discoveries after dark.", 1),
}
TITLES = ["A path through the pines", "The art of paying attention", "Where the river bends",
          "A conversation that takes the long way home", "What we carry forward"]
advanced = 0


def png(key):
    color = SHOWS[key][1]
    size = 320
    rows = []
    for y in range(size):
        row = bytearray([0])
        for x in range(size):
            # Simple geometric, distinct test covers; no external dependency.
            disc = (x - 160) ** 2 + (y - 142) ** 2 < 83 ** 2
            line = abs(y - (235 - x * .24)) < 4 or abs(y - (265 - x * .24)) < 4
            stripe = 40 < x < 280 and 277 < y < 286
            c = tuple(min(255, int(v * (1.18 if disc else .60 if line else 1))) for v in color)
            if stripe:
                c = (228, 223, 211)
            row.extend(c)
        rows.append(bytes(row))
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(b"".join(rows))) + chunk(b"IEND", b""))


def audio(seconds):
    target = io.BytesIO()
    with wave.open(target, "wb") as wav:
        wav.setparams((1, 2, 8000, 0, "NONE", "not compressed"))
        # Quiet deterministic tone; emulator output is muted before verification.
        block = b"".join(struct.pack("<h", int(180 * math.sin(i * math.tau * 220 / 8000))) for i in range(8000))
        for _ in range(seconds):
            wav.writeframesraw(block)
    return target.getvalue()


ART = {key: png(key) for key in SHOWS}
AUDIO = {"long": audio(240), "short": audio(8)}


def feed(key):
    name, _, desc, count = SHOWS[key]
    if key == "field":
        count += advanced
    entries = []
    for i in range(count):
        title = ("A brand new morning" + (f" {i - 4}" if i > 5 else "")) if i >= 5 and key == "field" else TITLES[i % len(TITLES)]
        if key != "field":
            title = f"{name}: {title} {i + 1}"
        date = datetime(2026, 10, 1, 9, 0, tzinfo=timezone.utc) + timedelta(days=i)
        short = key == "field" and i == 4
        src = f"{HOST}/audio/{'short' if short else 'long'}.wav"
        duration = 8 if short else 240
        entries.append(f"""<item><guid isPermaLink="false">{key}-{i}</guid>
<title>{title}</title><pubDate>{format_datetime(date)}</pubDate>
<description><![CDATA[<p>A quiet walk and a good conversation. This episode explores curiosity, everyday observations, and the stories we almost miss.</p><p>More detail stays here when you open the episode. A second paragraph gives enough content to check expansion and retained browsing position.</p>]]></description>
<itunes:duration>{duration}</itunes:duration><enclosure url="{src}" type="audio/wav" length="{len(AUDIO['short' if short else 'long'])}" />
{'<itunes:image href="' + HOST + '/art/pages.png" />' if i == 2 else ''}</item>""")
    return f"""<?xml version="1.0"?><rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"><channel>
<title>{name}</title><link>{HOST}</link><description>{desc}</description><itunes:image href="{HOST}/art/{key}.png"/>
{''.join(reversed(entries))}</channel></rss>""".encode()


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        global advanced
        path = self.path.split("?")[0]
        if path == "/advance":
            advanced += 1
            data, kind = b"advanced", "text/plain"
        elif path == "/reset":
            advanced = 0
            data, kind = b"reset", "text/plain"
        elif path.startswith("/feed/") and path.endswith(".xml"):
            key = path.rsplit("/", 1)[1][:-4]
            if key not in SHOWS:
                return self.send_error(404)
            data, kind = feed(key), "application/rss+xml"
        elif path.startswith("/art/"):
            key = path.rsplit("/", 1)[1].split(".")[0]
            if key not in ART:
                return self.send_error(404)
            data, kind = ART[key], "image/png"
        elif path.startswith("/audio/"):
            key = path.rsplit("/", 1)[1].split(".")[0]
            if key not in AUDIO:
                return self.send_error(404)
            data, kind = AUDIO[key], "audio/wav"
        elif path == "/bad.xml":
            data, kind = b"<html><body>This is not a podcast feed.</body></html>", "text/html"
        else:
            data, kind = b"Podcast verification fixture server", "text/plain"
        total = len(data)
        match = re.fullmatch(r"bytes=(\d+)-(\d*)", self.headers.get("Range", ""))
        if match:
            start = int(match[1])
            end = min(int(match[2]) if match[2] else total - 1, total - 1)
            if start >= total:
                return self.send_error(416)
            self.send_response(206)
            self.send_header("Content-Range", f"bytes {start}-{end}/{total}")
            data = data[start:end + 1]
        else:
            self.send_response(200)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Accept-Ranges", "bytes")
        self.end_headers()
        try:
            self.wfile.write(data)
        except (ConnectionResetError, BrokenPipeError):
            pass


if __name__ == "__main__":
    print(f"Fixture server: {HOST}", flush=True)
    ThreadingHTTPServer(("127.0.0.1", 8765), Handler).serve_forever()
