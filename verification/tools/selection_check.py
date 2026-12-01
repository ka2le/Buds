"""Focused emulator check for episode range selection and its four bulk actions.

Uses the existing Field Notes fixture with the first three episodes selected.
Run after fixture_server.py, adb reverse and opening the feed. Only that fixture is changed.
"""
import json
from pathlib import Path
import device as d

OUT = Path(__file__).resolve().parents[1] / "selection"
OUT.mkdir(exist_ok=True)


def state():
    return json.loads(d.adb("shell", "run-as", "dev.kalle.podcasts", "cat", "files/library.json"))


def feed(s):
    return sorted([e for e in s["episodes"] if e["podcast"] == podcast_id], key=lambda e: e["published"])


def count(n):
    root = d.tree()
    assert any(x.get("text") == f"{n} selected" for x in root.iter("node")), f"Expected {n} selected"
    return root


def shot(name):
    d.tree()  # Wait for the current UI before capturing, never reuse a stale hierarchy.
    (OUT / f"{name}.png").write_bytes(d.adb("exec-out", "screencap", "-p", binary=True))


def above():
    d.tap("Episode options Where the river bends")
    d.tap("Select all above")
    count(3)


def bulk(label):
    d.tap("Selected episode actions")
    d.tap(label)


original = state()
podcast_id = next(p["id"] for p in original["podcasts"] if p["title"] == "Field Notes")
others = [e for e in original["episodes"] if e["podcast"] != podcast_id]
root = count(3)
assert sum(x.get("checked") == "true" for x in root.iter("node")) == 3
d.tap("Select A path through the pines")
count(2)
d.tap("A path through the pines")
count(3)
d.tap("Podcast settings")
d.tap("Back")
count(3)
print("PASS: inclusive above range, individual checkbox/text adjustment, settings continuity", flush=True)

d.tap("Selected episode actions")
root = d.tree()
labels = {x.get("text") for x in root.iter("node")}
assert {"Delete all selected", "Mark as played", "Mark as unplayed", "Download"} <= labels
shot("bulk-menu")
d.adb("shell", "input", "keyevent", "4")
bulk("Download")
d.tree()
assert all(e.get("file") for e in feed(state())[:3])
print("PASS: all four bulk choices, missing audio downloaded without playback", flush=True)

above()
bulk("Delete all selected")
shot("delete-confirmation")
d.tap("Cancel")
count(3)
assert all(e.get("file") for e in feed(state())[:3])
bulk("Delete all selected")
d.tap("Delete downloads")
d.tree()
assert all(not e.get("file") for e in feed(state())[:3])
assert len(feed(state())) == len(feed(original))
print("PASS: delete Cancel retains selection/files; confirm removes only audio", flush=True)

above()
bulk("Mark as played")
d.tree()
assert all(e["played"] for e in feed(state())[:3])
assert all(not e["played"] for e in feed(state())[3:])
d.tap("Show played episodes")
above()
bulk("Mark as unplayed")
d.tree()
assert all(not e["played"] and e["position"] == 0 for e in feed(state())[:3])
print("PASS: selected played/unplayed flags, unplayed reset, hidden played filtering", flush=True)

above()
bulk("Download")
d.tree()
above()
bulk("Mark as played")
d.tap("Cancel")
count(3)
assert all(e.get("file") and not e["played"] for e in feed(state())[:3])
bulk("Mark as played")
d.tap("Mark played")
d.tree()
assert all(e["played"] and not e.get("file") for e in feed(state())[:3])
print("PASS: bulk played respects delete-finished and its destructive confirmation", flush=True)

d.tap("Episode options Where the river bends")
d.tap("Select all below")
count(len(feed(original)) - 2)
d.tap("Podcast settings")
d.tap("Newest first")
d.tap("Back")
count(len(feed(original)) - 2)
d.tap("Clear selection")
d.tap("Episode options Where the river bends")
d.tap("Select all above")
count(len(feed(original)) - 2)
print("PASS: below range and newest-first above range; selection survives reordering", flush=True)

font = d.adb("shell", "settings", "get", "system", "font_scale").strip()
try:
    d.adb("shell", "wm", "density", "480")  # 360dp at this emulator's 1080px width.
    d.adb("shell", "settings", "put", "system", "font_scale", "1.3")
    count(len(feed(original)) - 2)
    shot("compact-large-text")
    d.tap("Selected episode actions")
    shot("compact-large-text-menu")
    d.adb("shell", "input", "keyevent", "4")
finally:
    d.adb("shell", "settings", "put", "system", "font_scale", font)
    d.adb("shell", "wm", "density", "reset")

d.tap("Clear selection")
d.tap("Podcast settings")
d.tap("Oldest first")
d.tap("Back")
above()
bulk("Mark as unplayed")
d.tree()
assert [e for e in state()["episodes"] if e["podcast"] != podcast_id] == others
print("PASS: compact/larger-text workflow; every other podcast unchanged", flush=True)
print("SELECTION CHECK PASSED", flush=True)
