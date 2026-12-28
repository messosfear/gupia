#!/usr/bin/env python3
import re
import subprocess
import sys
import time

if len(sys.argv) not in (2, 3):
    raise SystemExit("usage: emulator_scroll_to_text.py <visible text> [--tap]")

target = sys.argv[1]
tap = len(sys.argv) == 3 and sys.argv[2] == "--tap"
bounds_re = r'[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"'


def find():
    subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/ui.xml"],
                   check=True, stdout=subprocess.DEVNULL)
    subprocess.run(["adb", "pull", "/sdcard/ui.xml", "/tmp/ui.xml"],
                   check=True, stdout=subprocess.DEVNULL)
    xml = open("/tmp/ui.xml", encoding="utf-8").read()
    for attr in ("text", "content-desc"):
        match = re.search(attr + r'="[^"]*' + re.escape(target) + r'[^"]*"' + bounds_re, xml)
        if match:
            return tuple(map(int, match.groups()))
    return None


for _ in range(8):
    found = find()
    if found:
        x1, y1, x2, y2 = found
        x, y = (x1 + x2) // 2, (y1 + y2) // 2
        print("Found", target, "at", x, y)
        if tap:
            subprocess.run(["adb", "shell", "input", "tap", str(x), str(y)], check=True)
        raise SystemExit(0)
    subprocess.run(["adb", "shell", "input", "swipe", "540", "1700",
                    "540", "700", "500"], check=True)
    time.sleep(1)

print("Could not find text after scrolling:", target)
raise SystemExit(1)
