"""One compact/larger-text rendering check of the final grouping editor."""
import time
import device as d
import playback_groups_check as q

try:
    d.tap('General settings')
    d.tap('Playback groups')
    d.tap('Queue Alpha'); d.tap('Group with another podcast')
    assert q.has('Cancel')
    time.sleep(1)  # Let the row menu's native popup finish dismissing before Back.
    d.adb('shell', 'input', 'keyevent', '4')
    assert q.has('How to group')
    d.tap('How to group')
    d.adb('shell', 'wm', 'density', '480')
    d.adb('shell', 'settings', 'put', 'system', 'font_scale', '1.3')
    time.sleep(3)
    q.shot('final-compact-groups-help')
    assert q.has('Close settings')
    d.tap('Queue Beta'); d.tap('Group with another podcast'); d.tap('Queue Alpha')
    assert ['queue-a', 'queue-b'] in q.layout()
    q.shot('final-compact-grouped')
    d.tap('Close settings')
    print('PASS: final compact/larger text, grouping help, Back cancels transfer, grouped action and settings dismissal', flush=True)
finally:
    d.adb('shell', 'wm', 'density', '420')
    d.adb('shell', 'settings', 'put', 'system', 'font_scale', '1.0')
