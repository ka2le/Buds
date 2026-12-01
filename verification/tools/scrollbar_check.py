"""Emulator-only gestures, cutoff and selection checks using the Long Signal fixture."""
import re
from pathlib import Path
import device as d

OUT = Path(__file__).resolve().parents[1] / "scrollbar"
OUT.mkdir(exist_ok=True)


def root():
    return d.tree()


def has(label):
    return any(n.get("content-desc") == label or n.get("text") == label for n in root().iter("node"))


def count(n):
    assert has(f"{n} selected"), f"Expected {n} selected"


def shot(name):
    root()
    (OUT / f"{name}.png").write_bytes(d.adb("exec-out", "screencap", "-p", binary=True))


def rail():
    node = next(n for n in root().iter("node") if n.get("content-desc") == "Scroll episodes")
    return list(map(int, re.findall(r"\d+", node.get("bounds"))))


def seek(fraction):
    x1, y1, x2, y2 = rail()
    d.adb("shell", "input", "tap", str((x1 + x2)//2), str(round(y1 + fraction * (y2-y1))))
    root()


def bulk(label):
    d.tap("Selected episode actions")
    d.tap(label)
    root()


assert has("Select all episodes")
seek(0)
shot("initial")
x1, y1, x2, y2 = rail()
x = str((x1+x2)//2)
d.adb("shell", "input", "swipe", x, str(y1+70), x, str(y2-2), "900")
assert has("The Long Signal: What we carry forward 105")
shot("end")
d.adb("shell", "input", "swipe", x, str(y2-70), x, str(y1+2), "900")
assert has("The Long Signal: A path through the pines 1")
seek(.5)
assert not has("The Long Signal: A path through the pines 1")
print("PASS: drag to both ends and tap track to middle", flush=True)

d.tap("Select all episodes")
count(105)
assert has("Deselect all episodes")
checkbox = next(n for n in root().iter("node") if n.get("content-desc", "").startswith("Select The Long Signal:")
                and (lambda b: b[3] - b[1] >= 100)(list(map(int, re.findall(r"\d+", n.get("bounds"))))))
d.adb("shell", "input", "tap", *d.center(checkbox))
count(104)
assert has("Select all episodes")
d.tap("Select all episodes")
count(105)
d.tap("Deselect all episodes")
assert not has("Clear selection")
print("PASS: unchecked/partial/checked header and select/deselect all", flush=True)

seek(.53)
d.tap("Episode options The Long Signal: A conversation that takes the long way home 54")
d.tap("Select all above")
count(54)
bulk("Mark as played")
assert has("Scroll episodes")  # 105 - 54 = 51 visible
shot("51-visible")
seek(0)
d.tap("Episode options The Long Signal: What we carry forward 55")
d.tap("Mark played")
assert not has("Scroll episodes")  # Exactly 50 visible
shot("50-visible")
d.tap("Select all episodes")
count(50)
shot("filtered-select-all")
d.tap("Deselect all episodes")
print("PASS: scrollbar at 51; absent at 50; select-all includes only 50 visible episodes", flush=True)

d.tap("Show played episodes")
assert has("Scroll episodes")
d.tap("Select all episodes")
count(105)
bulk("Mark as unplayed")
d.tap("Hide played episodes")
seek(0)
font = d.adb("shell", "settings", "get", "system", "font_scale").strip()
try:
    d.adb("shell", "wm", "density", "480")
    d.adb("shell", "settings", "put", "system", "font_scale", "1.3")
    assert has("Scroll episodes")
    d.tap("Select all episodes")
    count(105)
    shot("compact-selection")
    d.tap("Selected episode actions")
    shot("compact-menu")
    d.adb("shell", "input", "keyevent", "4")
    root()
    d.tap("Deselect all episodes")
finally:
    d.adb("shell", "settings", "put", "system", "font_scale", font)
    d.adb("shell", "wm", "density", "reset")
print("PASS: compact 360dp/130% text and bulk menu; fixture flags restored", flush=True)
print("SCROLLBAR CHECK PASSED", flush=True)
