"""Check retained feed selection, player and RSS draft behind the settings overlay."""
import sys
import time
import device as d
import playback_groups_check as q

original = q.state()
raw_tree = d.tree

def settled_tree():
    for i in range(3):
        try: return raw_tree()
        except RuntimeError:
            if i == 2: raise
            time.sleep(1)
d.tree = settled_tree

try:
    fixture = q.fixture()
    fixture['selected'] = 'queue-a1'
    q.launch(fixture)
    d.tap('Queue Alpha')
    d.tap('Episode options Queue episode a1')
    d.tap('Select episode')
    assert q.has('1 selected')
    d.tap('Podcast settings')
    d.tap('Close settings')
    assert q.has('1 selected')
    d.tap('Podcast settings')
    d.adb('shell', 'input', 'keyevent', '4')
    assert q.has('1 selected')
    print('PASS: settings toggle and Back preserve underlying episode selection', flush=True)
    root = d.tree()
    mini = next(n for n in root.iter('node') if n.get('clickable') == 'true'
                and any(x.get('text') == 'Queue episode a1' for x in n.iter('node'))
                and any(x.get('text') == 'Queue Alpha' for x in n.iter('node')))
    d.adb('shell', 'input', 'tap', *d.center(mini))
    assert q.has('Collapse player')
    d.tap('Episode settings'); d.tap('Podcast settings')
    q.shot('player-settings-overlay')
    d.tap('Close settings')
    assert q.has('Collapse player')
    d.tap('Collapse player')
    assert q.has('1 selected')
    print('PASS: podcast settings retains full player and feed selection underneath', flush=True)
    d.adb('shell', 'input', 'keyevent', '4')
    d.adb('shell', 'input', 'keyevent', '4')
    d.tap('Add podcast')
    d.tree()
    time.sleep(1)
    d.adb('shell', 'input', 'text', 'https://draft.example/rss')
    assert q.has('https://draft.example/rss'), 'Input did not reach focused draft field'
    d.tap('General settings')
    d.tap('Close settings')
    assert q.has('https://draft.example/rss')
    q.shot('retained-rss-draft')
    print('PASS: opening settings retains the RSS draft', flush=True)
finally:
    q.launch(original)
