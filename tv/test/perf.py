#!/usr/bin/env python3
"""Tempo-Vergleich zweier Builds im Emulator: python3 perf.py alt.apk neu.apk
Gleiche Tastenfolge für beide, abwechselnd; Werte nur im Vergleich aussagekräftig (Emulator ohne echte Grafikkarte)."""
import re, statistics as st, subprocess, sys, time
PKG = "de.lychtlos.fundustv"
def adb(*a, t=120): return subprocess.run(["adb", *a], capture_output=True, timeout=t).stdout.decode("utf-8", "replace")
def sh(c): return adb("shell", c)
def start(): return sh(f"am start -W -n {PKG}/.MainActivity --ez demo true")
def cpu():
    f = sh(f"cat /proc/$(pidof {PKG})/stat").split(") ")[-1].split()
    return (int(f[11]) + int(f[12])) * 10   # ms
def keys(l, gap):
    for k in l: sh(f"input keyevent KEYCODE_DPAD_{k}"); time.sleep(gap)
def frames():
    o = sh(f"dumpsys gfxinfo {PKG}")
    g = lambda r: float(m.group(1)) if (m := re.search(r, o)) else -1
    return dict(bilder=g(r"Total frames rendered: (\d+)"), ruckler=g(r"Janky frames: \d+ \(([\d.]+)%"), p50=g(r"50th percentile: (\d+)"), p90=g(r"90th percentile: (\d+)"), p95=g(r"95th percentile: (\d+)"), p99=g(r"99th percentile: (\d+)"))
def measure(apk, warm):
    adb("uninstall", PKG); adb("install", "-r", apk)
    sh(f"cmd package compile -m speed-profile -f {PKG}")
    start(); time.sleep(25 if warm else 15)              # Zwischenspeicher füllen
    r = {}
    ts = []
    for _ in range(5):
        sh(f"am force-stop {PKG}"); time.sleep(1.5)
        m = re.search(r"TotalTime: (\d+)", start()); time.sleep(5)
        if m: ts.append(int(m.group(1)))
    r["start"] = st.median(ts) if ts else -1
    time.sleep(6)
    keys(["RIGHT", "LEFT", "DOWN", "UP"], .5)
    for name, seq, gap in [("blaettern", ["RIGHT"] * 12 + ["LEFT"] * 11, .35), ("reihen", (["DOWN"] * 5 + ["UP"] * 5) * 2, .45), ("detail", ["CENTER", "DOWN", "DOWN", "DOWN", "DOWN", "UP", "UP"], .9)]:
        sh(f"dumpsys gfxinfo {PKG} reset"); c = cpu(); keys(seq, gap); time.sleep(.6)
        f = frames(); f["cpu"] = cpu() - c
        for k, v in f.items(): r[f"{name}.{k}"] = v
        if name == "detail": sh("input keyevent KEYCODE_BACK"); time.sleep(1)
    m = re.search(r"TOTAL PSS:\s+(\d+)", sh(f"dumpsys meminfo {PKG}"))
    r["speicher_mb"] = int(m.group(1)) // 1024 if m else -1
    return r
old, new = [], []
for i in range(3):
    old.append(measure(sys.argv[1], i == 0)); new.append(measure(sys.argv[2], i == 0))
out = []
for k in old[0]:
    a, b = st.median(x[k] for x in old), st.median(x[k] for x in new)
    out.append(f"{k}: {a:g} -> {b:g}")
print("\n".join(out))
for i in range(0, len(out), 14): print("::notice title=Tempo::" + " | ".join(out[i:i + 14]))
