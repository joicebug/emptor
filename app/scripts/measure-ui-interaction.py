#!/usr/bin/env python3
"""Repeat a warm, read-only interaction sequence on the 1080x2400 test AVD.
No UIAutomator snapshots during the measured interval. Run from repository root.
"""
import argparse, pathlib, subprocess, time, re, json

p = argparse.ArgumentParser()
p.add_argument("--adb", default="adb")
p.add_argument("--serial", default="emulator-5554")
p.add_argument("--output", required=True)
args = p.parse_args()
base = [args.adb, "-s", args.serial]
def adb(*x):
    return subprocess.check_output(base+list(x), text=True)
def shell(*x):
    return adb("shell",*x)
assert "1080x2400" in shell("wm","size"), "Expected the reference AVD resolution"
# Assumes the home directory is visible. Return to it after each pair.
shell("input","tap","330","2250")
time.sleep(2)
shell("dumpsys","gfxinfo","com.emptor.app","reset")
for _ in range(4):
    shell("input","tap","820","2250")
    time.sleep(1.1)
    shell("input","tap","330","2250")
    time.sleep(1.1)
for _ in range(2):
    shell("input","swipe","530","560","530","1470","450")
    time.sleep(2.2)
raw = shell("dumpsys","gfxinfo","com.emptor.app")
out = pathlib.Path(args.output)
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text(raw)
for line in raw.splitlines():
    if re.match(r"^(Total frames rendered|Janky frames:|[0-9]+th percentile:|Number High input latency|Number Slow UI thread|Number Slow issue draw commands)",line):
        print(line)
