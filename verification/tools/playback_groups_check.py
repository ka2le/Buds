"""Focused emulator-only checks for playback groups and settings overlays.

Uses temporary deterministic local WAVs and restores the previous library in finally.
Run after installing the current debuggable APK on emulator-5554.
"""
import io
import json
from pathlib import Path
import subprocess
import time
import wave
import device as d

OUT = Path(__file__).resolve().parents[1] / 'playback-groups'
OUT.mkdir(exist_ok=True)
APP = 'dev.kalle.podcasts'


def state():
    return json.loads(d.adb('shell', 'run-as', APP, 'cat', 'files/library.json'))


def write_state(value):
    p = OUT / 'fixture-library.json'
    p.write_text(json.dumps(value))
    d.adb('push', str(p), '/data/local/tmp/podcast-queue.json')
    d.adb('shell', 'run-as', APP, 'cp', '/data/local/tmp/podcast-queue.json', 'files/library.json')


def launch(value=None):
    d.adb('shell', 'am', 'force-stop', APP)
    if value is not None:
        write_state(value)
    d.adb('shell', 'am', 'start', '-n', APP + '/.MainActivity')
    time.sleep(10)
    try:
        root = d.tree()
        if any(n.get('text') == "Podcasts isn't responding" for n in root.iter('node')):
            d.tap('Wait')
            time.sleep(3)
    except RuntimeError:
        time.sleep(5)


def shot(name):
    d.tree()
    time.sleep(2)
    (OUT / f'{name}.png').write_bytes(d.adb('exec-out', 'screencap', '-p', binary=True))


def has(label):
    return any(label in (n.get('content-desc', ''), n.get('text', '')) for n in d.tree().iter('node'))


def layout():
    return state().get('playbackGroups', [])


def drop(source, target, fraction=.5):
    root = d.tree()
    def bounds(name):
        import re
        node = next(n for n in root.iter('node') if n.get('content-desc') == name)
        return list(map(int, re.findall(r'\d+', node.get('bounds'))))
    a, b = bounds(source), bounds(target)
    start = ((a[0]+a[2])//2, (a[1]+a[3])//2)
    end = ((b[0]+b[2])//2, int(b[1]+fraction*(b[3]-b[1])))
    # Hold stationary, then move, in one uninterrupted Linux input gesture.
    script = f'''input motionevent DOWN {start[0]} {start[1]}
sleep 0.7
input motionevent MOVE {start[0]} {start[1]}
input motionevent MOVE {end[0]} {end[1]}
sleep 0.2
input motionevent UP {end[0]} {end[1]}'''
    d.adb('shell', script)
    time.sleep(.6)


def wait_for(test, label, timeout=20):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        current = state()
        if test(current):
            return current
        time.sleep(.5)
    (OUT / 'audio-failure-session.txt').write_text(d.adb('shell', 'dumpsys', 'media_session'))
    raise AssertionError(f"Timed out: {label}; selected={state().get('selected')}")


def fixture():
    now = int(d.adb('shell', 'date', '+%s').strip())*1000
    pods = [dict(id='queue-'+key, url=f'https://example.invalid/{key}', title=title, description='',
                 hidePlayed=True, refreshedAt=now, overrides={'order':'NEWEST'} if key == 'b' else {})
            for key, title in [('a', 'Queue Alpha'), ('b', 'Queue Beta'), ('c', 'Queue Gamma'), ('d', 'Queue Solo')]]
    episodes = [dict(id='queue-'+id, podcast='queue-'+pod, identity=id, title='Queue episode '+id, description='',
                     audio='https://example.invalid/audio', published=date, duration=4000, position=0,
                     played=False, file='queue-'+id+'.audio')
                for id, pod, date in [('a1','a',100), ('a2','a',200), ('b1','b',1), ('b2','b',2), ('c1','c',0), ('d1','d',0)]]
    return dict(version=1, preferences=dict(speed=1, auto=False, delete=False, order='OLDEST', next=True),
                podcasts=pods, episodes=episodes, playbackGroups=[], pendingDeletes=[])


if __name__ == '__main__':
    import sys
    playback_only = '--playback-only' in sys.argv
    # Kept in memory; no persistent backup of the user's existing feed URLs is written.
    original = state()
    raw_tree = d.tree
    def settled_tree():
        for attempt in range(3):
            try:
                return raw_tree()
            except RuntimeError:
                if attempt == 2: raise
                time.sleep(1)
    d.tree = settled_tree
    baseline = fixture()
    wav = io.BytesIO()
    with wave.open(wav, 'wb') as f:
        f.setparams((1, 2, 8000, 0, 'NONE', 'not compressed'))
        f.writeframes(bytes(4 * 8000 * 2))
    audio = OUT / 'fixture.wav'
    audio.write_bytes(wav.getvalue())
    d.adb('push', str(audio), '/data/local/tmp/podcast-queue.wav')
    for e in baseline['episodes']:
        d.adb('shell', 'run-as', APP, 'cp', '/data/local/tmp/podcast-queue.wav', 'files/audio/'+e['file'])
    try:
        if not playback_only:
            launch(baseline)
            d.tap('General settings')
            assert has('Playback groups')
            shot('settings-overlay')
            d.tap('Close settings')
            assert has('General settings')
            d.tap('General settings')
            d.adb('shell', 'input', 'tap', '25', '600')
            assert has('General settings')
            d.tap('General settings'); d.tap('Playback groups')
            shot('ungrouped')
            drop('Queue Beta', 'Queue Alpha')
            assert ['queue-a', 'queue-b'] in layout(), layout()
            drop('Queue Gamma', 'Queue Alpha', .1)
            assert ['queue-c', 'queue-a', 'queue-b'] in layout(), layout()
            shot('grouped-priority')
            drop('Queue Beta', 'Queue Gamma', .1)
            assert ['queue-b', 'queue-c', 'queue-a'] in layout(), layout()
            d.tap('Queue Gamma'); d.tap('Remove from group')
            assert ['queue-b', 'queue-a'] in layout() and ['queue-c'] in layout(), layout()
            d.tap('Queue Gamma'); d.tap('Group with another podcast'); d.tap('Queue Alpha')
            assert ['queue-b', 'queue-a', 'queue-c'] in layout(), layout()
            d.tap('Close settings')
            saved = layout()
            launch()
            assert layout() == saved
            print('PASS: overlay toggle/outside dismiss; drag group/order; separate/regroup; persistence', flush=True)
        # The actual service consumes local WAVs, completing Alpha before entering ranked Beta.
        playback = fixture()
        playback['playbackGroups'] = [['queue-b','queue-c','queue-a'], ['queue-d']]
        launch(playback)
        d.tap('Queue Alpha')
        d.tap('Play Queue episode a1')
        for expected in ['queue-a2', 'queue-b2', 'queue-b1', 'queue-c1']:
            wait_for(lambda current: current.get('selected') == expected, expected)
        s = wait_for(lambda current: all(e['played'] for e in current['episodes'] if e['podcast'] != 'queue-d'), 'group exhausted')
        assert s['selected'] == 'queue-c1'
        assert all(e['played'] for e in s['episodes'] if e['podcast'] != 'queue-d')
        assert not next(e for e in s['episodes'] if e['podcast'] == 'queue-d')['played']
        print('PASS: service drains own podcast, follows group priorities and per-podcast sort, stops before isolated podcast', flush=True)
        solo = fixture()
        launch(solo)
        d.tap('Queue Solo')
        d.tap('Play Queue episode d1')
        s = wait_for(lambda current: any(e['id'] == 'queue-d1' and e['played'] for e in current['episodes']), 'solo completed')
        assert s['selected'] == 'queue-d1'
        assert sum(e['played'] for e in s['episodes']) == 1
        print('PASS: ungrouped completion does not start another podcast', flush=True)
        stopped = fixture()
        stopped['preferences']['next'] = False
        launch(stopped)
        d.tap('Queue Alpha')
        d.tap('Play Queue episode a1')
        s = wait_for(lambda current: any(e['id'] == 'queue-a1' and e['played'] for e in current['episodes']), 'continuation disabled')
        assert s['selected'] == 'queue-a1'
        assert sum(e['played'] for e in s['episodes']) == 1
        print('PASS: disabling continuation stops even with same-podcast downloads available', flush=True)
    finally:
        launch(original)
        for e in baseline['episodes']:
            d.adb('shell', 'run-as', APP, 'rm', 'files/audio/'+e['file'])
        d.adb('shell', 'rm', '/data/local/tmp/podcast-queue.json', '/data/local/tmp/podcast-queue.wav')
