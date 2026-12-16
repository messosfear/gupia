#!/usr/bin/env python3
import subprocess
import sys
import time

if len(sys.argv) not in (2, 3):
    raise SystemExit("usage: emulator_wait_text.py <visible text> [timeout-seconds]")

target = sys.argv[1]
timeout = int(sys.argv[2]) if len(sys.argv) == 3 else 120
deadline = time.time() + timeout
while time.time() < deadline:
    subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/ui.xml"], check=True,
                   stdout=subprocess.DEVNULL)
    subprocess.run(["adb", "pull", "/sdcard/ui.xml", "/tmp/ui.xml"], check=True,
                   stdout=subprocess.DEVNULL)
    xml = open("/tmp/ui.xml", encoding="utf-8").read()
    if target in xml:
        print("Found:", target)
        raise SystemExit(0)
    time.sleep(3)
print("Timed out waiting for:", target)
raise SystemExit(1)
