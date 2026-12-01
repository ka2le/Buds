"""Small explicit emulator interaction helper for repeatable manual verification.

Examples: python verification/tools/device.py screen
          python verification/tools/device.py tap 'Add podcast'
          python verification/tools/device.py type http://127.0.0.1:8765/feed/field.xml
          python verification/tools/device.py shot verification/home.png
"""

import json
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

ADB = r"C:\Users\kallek\AppData\Local\Android\Sdk\platform-tools\adb.exe"
SERIAL = "emulator-5554"


def adb(*args, binary=False):
    result = subprocess.run([ADB, "-s", SERIAL, *args], capture_output=True, check=True)
    return result.stdout if binary else result.stdout.decode("utf-8", errors="replace")


def tree():
    result = adb("shell", "uiautomator", "dump", "/sdcard/podcast-check.xml")
    if "dumped to" not in result:
        raise RuntimeError(f"Could not capture a fresh UI hierarchy: {result.strip()}")
    raw = adb("shell", "cat", "/sdcard/podcast-check.xml")
    return ET.fromstring(raw[raw.index("<?xml"):])


def center(node):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds", "")))
    return str((x1 + x2) // 2), str((y1 + y2) // 2)


def tap(label):
    root = tree()
    described = [n for n in root.iter("node") if label == n.get("content-desc") and n.get("enabled") == "true"]
    matches = described or [n for n in root.iter("node") if label == n.get("text") and n.get("enabled") == "true"]
    if not matches:
        raise RuntimeError(f"Visible enabled item not found: {label!r}")
    # Prefer the actual clickable target, otherwise the text center inside it.
    chosen = next((n for n in matches if n.get("clickable") == "true"), matches[0])
    adb("shell", "input", "tap", *center(chosen))
    print(f"Tapped {label}")


if __name__ == "__main__":
    action, *args = sys.argv[1:]
    if action == "screen":
        for node in tree().iter("node"):
            if node.get("text") or node.get("content-desc"):
                print(json.dumps({k: node.get(k) for k in ("text", "content-desc", "bounds", "clickable", "checked", "enabled")}, ensure_ascii=False))
    elif action == "tap":
        tap(args[0])
    elif action == "type":
        adb("shell", "input", "text", args[0].replace(" ", "%s"))
    elif action == "key":
        adb("shell", "input", "keyevent", args[0])
    elif action == "swipe":
        adb("shell", "input", "swipe", *args)
    elif action == "shot":
        path = Path(args[0]).resolve()
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(adb("exec-out", "screencap", "-p", binary=True))
        print(path)
    elif action == "state":
        print(adb("shell", "run-as", "dev.kalle.podcasts", "cat", "files/library.json"))
    else:
        raise SystemExit("Use screen, tap LABEL, type VALUE, key CODE, swipe X Y X Y MS, shot PATH, or state")
