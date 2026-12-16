#!/usr/bin/env python3
import re
import subprocess
import sys

if len(sys.argv) != 2:
    raise SystemExit("usage: emulator_tap_text.py <visible text>")

subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/ui.xml"], check=True)
subprocess.run(["adb", "pull", "/sdcard/ui.xml", "/tmp/ui.xml"], check=True)
xml = open("/tmp/ui.xml", encoding="utf-8").read()
target = sys.argv[1]
bounds = r'[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"'
match = re.search(r'text="' + re.escape(target) + r'"' + bounds, xml)
if not match:
    match = re.search(r'content-desc="' + re.escape(target) + r'"' + bounds, xml)
if not match:
    match = re.search(r'text="[^"]*' + re.escape(target) + r'[^"]*"' + bounds, xml)
if not match:
    match = re.search(r'content-desc="[^"]*' + re.escape(target) + r'[^"]*"' + bounds, xml)
if not match:
    print("Could not find text:", target)
    print(xml[:8000])
    raise SystemExit(1)

x1, y1, x2, y2 = map(int, match.groups())
x, y = (x1 + x2) // 2, (y1 + y2) // 2
print("Tapping", target, "at", x, y)
subprocess.run(["adb", "shell", "input", "tap", str(x), str(y)], check=True)
