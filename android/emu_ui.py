#!/usr/bin/env python3
"""Tiny UI driver for the emulator tests: tap views by visible text via uiautomator."""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ADB = os.environ.get("ADB", "adb")


def adb(serial, *args, capture=True):
    return subprocess.run([ADB, "-s", serial, *args], capture_output=capture, text=True, timeout=60).stdout


def dump(serial):
    for _ in range(5):
        adb(serial, "shell", "uiautomator", "dump", "/sdcard/ui.xml")
        x = adb(serial, "shell", "cat", "/sdcard/ui.xml")
        if x.strip().endswith("</hierarchy>"):
            return ET.fromstring(x)
        time.sleep(1)
    return ET.fromstring("<hierarchy/>")


def find(serial, text, contains=True):
    for n in dump(serial).iter("node"):
        t = n.get("text", "")
        if (text in t) if contains else (t == text):
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
            return (x1 + x2) // 2, (y1 + y2) // 2, t
    return None


def tap_text(serial, text, timeout=15):
    end = time.time() + timeout
    while time.time() < end:
        hit = find(serial, text)
        if hit:
            adb(serial, "shell", "input", "tap", str(hit[0]), str(hit[1]))
            return hit[2]
        time.sleep(1)
    raise SystemExit(f"[{serial}] no encuentro '{text}'")


def texts(serial):
    return [n.get("text") for n in dump(serial).iter("node") if n.get("text")]


if __name__ == "__main__":
    serial, cmd, *rest = sys.argv[1:]
    if cmd == "tap":
        print(tap_text(serial, rest[0]))
    elif cmd == "texts":
        print("\n".join(texts(serial)))
    elif cmd == "type":
        adb(serial, "shell", "input", "text", rest[0])
