"""First bounded native capture stage. Assumes caller holds capture-lease.ps1."""
import importlib.util,time,subprocess,re,sys
from pathlib import Path
spec=importlib.util.spec_from_file_location('d',Path(__file__).parents[1]/'tools/device.py')
d=importlib.util.module_from_spec(spec);spec.loader.exec_module(d);d.SERIAL='emulator-5586'
out=Path('E:/Codex/App UI Reference/buds/2026-12-04-parity-v1/android');out.mkdir(parents=True,exist_ok=True)
def shot(name):
    d.tree();time.sleep(1)
    p=out/(name+'.png')
    if p.exists():raise RuntimeError('Original exists '+str(p))
    p.write_bytes(d.adb('exec-out','screencap','-p',binary=True));print('CAPTURED',name,flush=True)
def labels():
    return [n.get('content-desc') or n.get('text') for n in d.tree().iter('node') if n.get('content-desc') or n.get('text')]
def tap_prefix(prefix):
    nodes=list(d.tree().iter('node'))
    n=next(n for n in nodes if n.get('content-desc','').startswith(prefix) or n.get('text','')==prefix)
    d.adb('shell','input','tap',*d.center(n));time.sleep(.4)
def wait_text(text):
    for _ in range(10):
        if any(text in x for x in labels()):return
        time.sleep(1)
    raise RuntimeError('Missing '+text+'; current labels='+repr(labels()))
if '--ready' not in sys.argv:
    d.adb('shell','settings','put','system','screen_off_timeout','1800000')
    d.adb('shell','settings','put','system','font_scale','1.0')
    d.adb('shell','settings','put','secure','show_ime_with_hard_keyboard','1')
    d.adb('shell','cmd','uimode','night','yes')
    d.adb('shell','settings','put','global','sysui_demo_allowed','1')
    for extras in [('command','enter'),('command','clock','hhmm','1000'),('command','notifications','visible','false')]:
        args=['shell','am','broadcast','-a','com.android.systemui.demo']
        for i in range(0,len(extras),2):args += ['--es',extras[i],extras[i+1]]
        d.adb(*args)
    d.adb('shell','input','keyevent','KEYCODE_WAKEUP')
    d.adb('shell','wm','dismiss-keyguard')
    d.adb('shell','cmd','media_session','volume','--stream','3','--set','0')
    d.adb('reverse','tcp:58146','tcp:58146')
    apk=Path(__file__).parent/'native-build/outputs/apk/debug/app-debug.apk'
    print(d.adb('install','-r',str(apk.resolve())),flush=True)
    d.adb('shell','pm','grant','dev.kalle.podcasts','android.permission.POST_NOTIFICATIONS')
    d.adb('shell','am','start','-W','-n','dev.kalle.podcasts/.MainActivity')
wait_text('Add podcast');shot('empty-library')
d.tap('Add podcast');time.sleep(.4);shot('add-rss-keyboard')
d.adb('shell','input','text','http://127.0.0.1:58146/feed/field.xml');d.tap('Add');wait_text('Field Notes')
# Keep the field mounted and focused for a second subscription.
d.adb('shell','input','text','http://127.0.0.1:58146/feed/pages.xml');d.tap('Add');wait_text('Between the Pages')
d.tap('Close add podcast');time.sleep(.5);shot('library-two-shows')
tap_prefix('Field Notes');time.sleep(.5);shot('episode-list')
tap_prefix('Episode options A path through the pines');shot('episode-options')
d.tap('Select episode');time.sleep(.3);shot('episode-selection')
d.tap('Podcast settings');time.sleep(.3);shot('podcast-settings')
d.tap('Close settings');time.sleep(.3)
if not any('Select A path through the pines' in x for x in labels()):raise RuntimeError('Selection was lost through Settings')
d.tap('Clear selection');time.sleep(.3)
tap_prefix('Episode options A path through the pines');d.tap('Stream now');time.sleep(1.0)
tap_prefix('Pause');time.sleep(.4);shot('episode-list-mini-player')
mini=max((n for n in d.tree().iter('node') if n.get('text')=='A path through the pines'),key=lambda n:int(re.findall(r'\d+',n.get('bounds'))[1]));d.adb('shell','input','tap',*d.center(mini));shot('full-player')
print('CORE_NATIVE_CAPTURE_COMPLETE',flush=True)
print('\n'.join(labels()),flush=True)
