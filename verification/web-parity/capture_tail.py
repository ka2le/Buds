import importlib.util,time,re,json
from pathlib import Path
sp=importlib.util.spec_from_file_location('d',Path(__file__).parents[1]/'tools/device.py');d=importlib.util.module_from_spec(sp);sp.loader.exec_module(d);d.SERIAL='emulator-5586'
folder=Path('E:/Codex/App UI Reference/buds/2026-12-04-parity-v1/android')
def tree():return d.tree()
def shot(name):
    tree();time.sleep(1)
    path=folder/(name+'.png');assert not path.exists();path.write_bytes(d.adb('exec-out','screencap','-p',binary=True));print('CAPTURED',name,flush=True)
def prefix(text):
    n=next(n for n in tree().iter('node') if n.get('content-desc','').startswith(text) or n.get('text')==text)
    d.adb('shell','input','tap',*d.center(n))
d.tap('Podcast settings');shot('podcast-settings-settled')
d.tap('Playback groups');shot('playback-groups-ungrouped')
d.tap('Field Notes');shot('playback-group-actions')
d.tap('Group with another podcast');shot('grouping-targets')
d.tap('Between the Pages');shot('playback-groups-grouped')
d.adb('shell','input','keyevent','4');d.tap('Close settings');d.tap('Collapse player');shot('episode-list-paused-settled')
prefix('Episode options A path through the pines');shot('episode-options-settled')
d.tap('Mark played')
root=tree();undo=next(n for n in root.iter('node') if n.get('text')=='Undo')
p=folder/'mark-played-undo.png';assert not p.exists();p.write_bytes(d.adb('exec-out','screencap','-p',binary=True));d.adb('shell','input','tap',*d.center(undo));print('MARK_PLAYED_UNDO_TAPPED',flush=True)
shot('episode-after-undo')
d.tap('Download The art of paying attention');shot('episode-downloaded')
d.tap('Back');shot('library-downloaded')
d.tap('General settings');shot('general-settings-settled')
d.tap('Close settings')
print('NATIVE_TAIL_COMPLETE',flush=True)
print(d.adb('shell','run-as','dev.kalle.podcasts','cat','files/library.json'),flush=True)
