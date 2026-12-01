"""Emulator-only artwork/download/collapse regression check; restores its original library."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from threading import Event, Thread
import hashlib
import io
import json
import re
import tempfile
import time
from PIL import Image
import device as d
from fixture_server import ART, AUDIO, feed, SHOWS

APP = 'dev.kalle.podcasts'
OUT = Path(__file__).resolve().parents[1] / 'artwork'
OUT.mkdir(exist_ok=True)
HOST = 'http://127.0.0.1:8766'
offline = False
omit_art = False
slow_art = Event()
audio_started = Event()
audio_done = Event()
requests = []


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def do_GET(self):
        requests.append(self.path)
        if offline:
            return self.send_error(503)
        if self.path.startswith('/feed/'):
            key = self.path.rsplit('/', 1)[1][:-4]
            data = feed(key).replace(b'http://127.0.0.1:8765', HOST.encode())
            if key == 'field':
                data = data.replace(b'A path through the pines', b'Cached offline episode')
                data = data.replace(b'The art of paying attention', b'Slow download episode')
            if omit_art:
                data = re.sub(rb'<itunes:image[^>]+/>', b'', data)
            kind = 'application/rss+xml'
        elif self.path.startswith('/art/'):
            key = self.path.rsplit('/', 1)[1].split('.')[0]
            if key == 'slow':
                slow_art.wait(20)
                key = 'field'
            data, kind = ART[key], 'image/png'
        elif self.path in ('/audio/slow.wav', '/audio/long.wav'):
            data, kind = AUDIO['long'], 'audio/wav'
        else:
            return self.send_error(404)
        self.send_response(200)
        self.send_header('Content-Type', kind)
        self.send_header('Content-Length', len(data))
        self.end_headers()
        try:
            if self.path in ('/audio/slow.wav', '/audio/long.wav'):
                audio_started.set()
                for start in range(0, len(data), 65536):
                    self.wfile.write(data[start:start+65536])
                    self.wfile.flush()
                    time.sleep(.25)
                audio_done.set()
            else:
                self.wfile.write(data)
        except (BrokenPipeError, ConnectionResetError):
            pass


def state():
    return json.loads(d.adb('shell', 'run-as', APP, 'cat', 'files/library.json'))


def launch(value=None):
    d.adb('shell', 'am', 'force-stop', APP)
    if value is not None:
        path = OUT / 'fixture-library.json'
        path.write_text(json.dumps(value))
        d.adb('push', str(path), '/data/local/tmp/podcast-artwork.json')
        d.adb('shell', 'run-as', APP, 'cp', '/data/local/tmp/podcast-artwork.json', 'files/library.json')
    d.adb('shell', 'am', 'start', '-n', APP + '/.MainActivity')
    # Cold starts vary on a busy host. Wait for the actual home instead of assuming a fixed delay.
    time.sleep(4)
    deadline = time.monotonic() + 30
    while True:
        try:
            if any(n.get('content-desc') == 'Add podcast' for n in d.tree().iter('node')):
                break
        except RuntimeError:
            pass
        assert time.monotonic() < deadline, 'Home did not become ready after launch'
        time.sleep(1)


def shot(name, keys=('field', 'signal', 'pages')):
    root = d.tree()
    data = d.adb('exec-out', 'screencap', '-p', binary=True)
    (OUT / f'{name}.png').write_bytes(data)
    image = Image.open(io.BytesIO(data)).convert('RGB')
    for key in keys:
        title, color, *_ = SHOWS[key]
        node = next(n for n in root.iter('node') if n.get('content-desc') == title or n.get('content-desc', '').startswith(title + ','))
        x1, y1, x2, y2 = map(int, re.findall(r'\d+', node.get('bounds')))
        pixel = image.getpixel(((x1+x2)//2, (y1+y2)//2))
        expected = tuple(min(255, int(c*1.18)) for c in color)
        assert max(abs(a-b) for a,b in zip(pixel, expected)) < 8, (key, pixel, expected)
    return root


def visible(label):
    return any(label == n.get('text') or label == n.get('content-desc') for n in d.tree().iter('node'))


def open_field():
    node = next(n for n in d.tree().iter('node') if n.get('content-desc', '').startswith('Field Notes,'))
    d.adb('shell', 'input', 'tap', *d.center(node))


original = state()
cache_backup = tempfile.TemporaryDirectory(prefix='podcast-artwork-')
cache_archive = Path(cache_backup.name) / 'artwork.tar'
d.adb('shell', 'run-as', APP, 'mkdir', '-p', 'files/artwork')
cache_archive.write_bytes(d.adb('exec-out', 'run-as', APP, 'tar', '-C', 'files', '-cf', '-', 'artwork', binary=True))
original_font = d.adb('shell', 'settings', 'get', 'system', 'font_scale').strip()
density_match = re.search(r'Override density: (\d+)', d.adb('shell', 'wm', 'density'))
original_density = density_match[1] if density_match else 'reset'
server = ThreadingHTTPServer(('127.0.0.1', 8766), Handler)
Thread(target=server.serve_forever, daemon=True).start()
d.adb('reverse', 'tcp:8766', 'tcp:8766')
now = int(d.adb('shell', 'date', '+%s').strip())*1000
pods = [dict(id='artcheck-'+k, url=f'{HOST}/feed/{k}.xml', title=SHOWS[k][0], description='',
             artwork=f'{HOST}/art/{k}.png', refreshedAt=now, hidePlayed=True, overrides={})
        for k in ('field', 'signal', 'pages')]
episodes = [dict(id='artcheck-'+str(i), podcast=pods[0]['id'], identity='field-'+str(i),
                 title=title, description='Artwork cache verification.', audio=f'{HOST}/audio/slow.wav',
                 published=i+1, duration=240000, position=0, played=False, **extra)
            for i, title, extra in [(0, 'Cached offline episode', {'file':'artcheck-0.audio'}),
                                    (1, 'Slow download episode', {})]]
fixture = dict(version=1, preferences=dict(speed=1, auto=False, delete=False, order='OLDEST', next=False),
               pendingDeletes=[], playbackGroups=[], podcasts=pods, episodes=episodes)
try:
    path = OUT / 'fixture.wav'
    path.write_bytes(AUDIO['short'])
    d.adb('push', str(path), '/data/local/tmp/podcast-artwork.wav')
    d.adb('shell', 'run-as', APP, 'cp', '/data/local/tmp/podcast-artwork.wav', 'files/audio/artcheck-0.audio')
    launch(fixture)
    shot('expanded')
    assert visible('Cached offline episode')
    d.tap('Downloaded')
    assert not visible('Cached offline episode')
    assert state()['downloadsExpanded'] is False
    shot('collapsed')
    launch()
    assert not visible('Cached offline episode')
    d.tap('Downloaded')
    assert visible('Cached offline episode')
    print('PASS: whole header collapses/expands; saved state survives process restart', flush=True)

    d.adb('shell', 'wm', 'density', '480')
    d.adb('shell', 'settings', 'put', 'system', 'font_scale', '1.3')
    launch()
    shot('compact-expanded')
    d.tap('Downloaded')
    assert not visible('Cached offline episode')
    shot('compact-collapsed')
    d.tap('Downloaded')
    assert visible('Cached offline episode')
    d.adb('shell', 'wm', 'density', original_density)
    d.adb('shell', 'settings', 'put', 'system', 'font_scale', original_font)
    launch()
    print('PASS: same header interaction at 360dp with 1.3 font scale', flush=True)

    open_field()
    d.tap('Download Slow download episode')
    assert audio_started.wait(5)
    d.tap('Back')
    assert not audio_done.is_set()
    before = len([r for r in requests if r.startswith('/art/')])
    shot('during-download')
    open_field()
    d.tap('Back')
    shot('during-download-return')
    assert before == len([r for r in requests if r.startswith('/art/')])
    assert audio_done.wait(30)
    print('PASS: three covers remain rendered through audio transfer and feed/home navigation; no artwork refetch', flush=True)

    omit_art = True
    d.adb('shell', 'input', 'swipe', '500', '400', '500', '1250', '800')
    time.sleep(2)
    saved = state()
    assert all(p.get('artwork') for p in saved['podcasts'])
    assert all(p['refreshedAt'] > now for p in saved['podcasts'])
    shot('rss-without-art')
    print('PASS: successful RSS refresh omitting artwork retains every saved cover URL', flush=True)

    # Cold memory cache with one genuinely slow cover: other disk hits must still render.
    delayed = state()
    delayed['podcasts'][0]['artwork'] = f'{HOST}/art/slow.png'
    launch(delayed)
    assert '/art/slow.png' in requests
    shot('slow-image-independent', ('signal', 'pages'))
    assert not slow_art.is_set()
    # Force cache pressure while the slow request is pending, making the retained covers oldest.
    d.adb('shell', 'run-as', APP, 'dd', 'if=/dev/zero', 'of=files/artwork/artcheck-pressure', 'bs=1048576', 'count=33')
    retained_files = ['files/artwork/'+hashlib.sha256(f'{HOST}/art/{key}.png'.encode()).hexdigest()[:32]
                      for key in ('signal', 'pages')]
    for filename in retained_files:
        d.adb('shell', 'run-as', APP, 'touch', '-t', '200001010000', filename)
    slow_art.set()
    time.sleep(2)
    shot('slow-image-finished')
    for filename in retained_files:
        d.adb('shell', 'run-as', APP, 'test', '-f', filename)
    d.adb('shell', 'run-as', APP, 'test', '!', '-f', 'files/artwork/artcheck-pressure')
    print('PASS: unrelated cached covers render while a different image server is stalled', flush=True)
    print('PASS: cache pressure evicts disposable files while retaining subscription covers', flush=True)

    offline = True
    before = len(requests)
    launch()
    shot('offline-restart')
    assert not any(r.startswith('/art/') for r in requests[before:])
    assert visible('Cached offline episode')
    print('PASS: cold offline restart renders every cover directly from durable disk cache', flush=True)
finally:
    slow_art.set()
    d.adb('shell', 'wm', 'density', original_density)
    d.adb('shell', 'settings', 'put', 'system', 'font_scale', original_font)
    d.adb('shell', 'am', 'force-stop', APP)
    d.adb('push', str(cache_archive), '/data/local/tmp/podcast-artwork-cache.tar')
    d.adb('shell', 'run-as', APP, 'tar', '-C', 'files', '-xf', '/data/local/tmp/podcast-artwork-cache.tar')
    launch(original)
    for filename in ('artcheck-0.audio', 'artcheck-1.audio', 'artcheck-1.part'):
        d.adb('shell', 'run-as', APP, 'rm', '-f', 'files/audio/'+filename)
    for key in ('field', 'signal', 'pages', 'slow'):
        name = hashlib.sha256(f'{HOST}/art/{key}.png'.encode()).hexdigest()[:32]
        d.adb('shell', 'run-as', APP, 'rm', '-f', 'files/artwork/'+name)
    d.adb('shell', 'run-as', APP, 'rm', '-f', 'files/artwork/artcheck-pressure')
    d.adb('shell', 'rm', '-f', '/data/local/tmp/podcast-artwork.json', '/data/local/tmp/podcast-artwork.wav', '/data/local/tmp/podcast-artwork-cache.tar')
    d.adb('reverse', '--remove', 'tcp:8766')
    server.shutdown()
    path.unlink(missing_ok=True)
    (OUT / 'fixture-library.json').unlink(missing_ok=True)
    cache_backup.cleanup()
