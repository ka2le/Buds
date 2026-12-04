"""Explicit input only for this task's emulator; original PNG capture helper."""
import importlib.util
from pathlib import Path
import sys, json
spec=importlib.util.spec_from_file_location('device',Path(__file__).parents[1]/'tools/device.py')
d=importlib.util.module_from_spec(spec);spec.loader.exec_module(d)
d.SERIAL='emulator-5586'
action,*args=sys.argv[1:]
if action=='screen':
    for n in d.tree().iter('node'):
        if n.get('text') or n.get('content-desc'):
            print(json.dumps({k:n.get(k) for k in ('text','content-desc','bounds','clickable','checked')},ensure_ascii=False))
elif action=='tap':d.tap(args[0])
elif action=='type':print(d.adb('shell','input','text',args[0].replace(' ','%s')))
elif action=='shot':
    folder=Path('E:/Codex/App UI Reference/buds/2026-12-04-parity-v1/android');folder.mkdir(parents=True,exist_ok=True)
    path=folder/(args[0]+'.png')
    if path.exists():raise RuntimeError('Never overwrite an original capture: '+str(path))
    path.write_bytes(d.adb('exec-out','screencap','-p',binary=True));print(path)
else:print(d.adb(*args))
