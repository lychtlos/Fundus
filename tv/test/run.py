#!/usr/bin/env python3
"""Automatischer Bedientest von Fundus TV im Android-TV-Emulator.

Startet den Debug-Build mit Beispielkonto (--ez demo true), drückt die Tasten der Fernbedienung und prüft
nach jedem Druck den Fokus. Die App meldet ihren Zustand im Log (Tag FundusTest, nur Debug-Build).
Ergebnis: shots/*.png, shots/bericht.md und Fehler als Hinweise im GitHub-Lauf. Exit 1 bei Fehlern.
"""
import json, os, subprocess, sys, time, hashlib

PKG = "de.lychtlos.fundustv"
OUT = sys.argv[1] if len(sys.argv) > 1 else "shots"
os.makedirs(OUT, exist_ok=True)
fails, lines, trail = [], [], []
shot_no = 0

def adb(*a, binary=False, timeout=60):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=timeout)
    return r.stdout if binary else r.stdout.decode("utf-8", "replace")

def raw():
    l = [x for x in adb("logcat", "-d", "-v", "raw", "-s", "FundusTest:I").splitlines() if x.startswith("{")]
    return json.loads(l[-1]) if l else {"n": 0}

def key(code, wait=True):
    """Taste drücken und auf den gemeldeten Zustand warten"""
    n = raw().get("n", 0)
    trail.append(code)
    adb("shell", "input", "keyevent", "KEYCODE_" + code)
    for _ in range(12):
        time.sleep(0.25)
        s = raw()
        if s.get("n", 0) > n:
            return s
    return {**raw(), "stale": True}

def state():
    """Zustand ohne Wirkung abfragen (F1 ist in der App nicht belegt)"""
    s = key("F1"); trail.pop(); return s

def pixels():
    # Uhr/Statusleiste gibt es auf dem TV nicht: gleiche Bilder = nichts hat sich bewegt
    return hashlib.md5(adb("exec-out", "screencap", binary=True)).hexdigest()

def shot(name):
    global shot_no
    shot_no += 1
    f = f"{shot_no:02d}-{name}.png"
    open(os.path.join(OUT, f), "wb").write(adb("exec-out", "screencap", "-p", binary=True))
    return f

def fail(where, msg, s=None):
    f = shot("FEHLER-" + where)
    txt = f"{where}: {msg} · Tasten: {' '.join(trail[-8:])} · {json.dumps(s, ensure_ascii=False) if s else ''} · {f}"
    fails.append(txt); print("FEHLER", txt, flush=True)

def ok(msg):
    lines.append("- ✓ " + msg); print("ok", msg, flush=True)

def check(where, s, depth=None, rail=None):
    """genau eine Ebene hat den Fokus, und zwar die oberste"""
    if not adb("shell", "pidof", PKG).strip():
        crash = adb("logcat", "-d", "-v", "raw", "-b", "crash").strip().splitlines()
        fail(where, "App abgestürzt: " + " | ".join(crash[:6]), s); start(); return False
    if s.get("stale"): fail(where, "App meldet sich nicht (hängt oder fremdes Fenster)", s); return False
    if s.get("dialog"): return True
    if not (s["rail"] or s["base"] or s["over"]): fail(where, "kein Fokus", s); return False
    if not s["rail"] and s["depth"] > 1 and not s["over"]: fail(where, "Fokus liegt unter der Unterseite", s); return False
    if not s["rail"] and s["depth"] == 1 and not s["base"]: fail(where, "Fokus nicht auf der Hauptseite", s); return False
    if depth is not None and s["depth"] != depth: fail(where, f"Ebene {s['depth']} statt {depth}", s); return False
    if rail is not None and s["rail"] != rail: fail(where, "Menü " + ("nicht erreicht" if rail else "hat den Fokus"), s); return False
    return True

def link(u):
    trail.append(u)
    adb("shell", "am", "start", "-n", PKG + "/.MainActivity", "-a", "android.intent.action.VIEW", "-d", u)

def start():
    adb("shell", "am", "force-stop", PKG)
    adb("logcat", "-c")
    adb("shell", "am", "start", "-n", PKG + "/.MainActivity", "--ez", "demo", "true")
    for i in range(60):
        time.sleep(1)
        if i in (12, 30) and not adb("shell", "pidof", PKG).strip():   # Start kam nicht an: erneut, Absturz melden
            crash = adb("logcat", "-d", "-v", "raw", "-b", "crash").strip()
            if PKG in crash: fail("start", "Absturz beim Start: " + " | ".join(crash.splitlines()[:6]))
            adb("shell", "am", "start", "-n", PKG + "/.MainActivity", "--ez", "demo", "true")
        s = state()
        if s.get("ready") and not s.get("loading"): return s
    fail("start", "App nach 60 s nicht bereit", state()); return state()

def pos(s):
    """Reihe, Platz der markierten Karte"""
    p = s.get("marked", "").split("|")
    return (int(p[1]), int(p[2])) if len(p) >= 4 else None

def rows_page(name, tab):
    link("fundus://tab/" + tab); time.sleep(4)
    s = state(); shot(name)
    if not check(name, s, 1, False): return
    if pos(s) is None: fail(name, "keine Titel", s); return
    r0, i0 = pos(s)
    s = key("DPAD_RIGHT"); check(name, s, 1, False)
    moved = pos(s) == (r0, i0 + 1)
    if moved:
        s = key("DPAD_LEFT")
        if pos(s) != (r0, i0): fail(name, "links/rechts nicht umkehrbar", s)
    # alle Reihen hinunter und wieder hinauf
    depth = 0
    for _ in range(12):
        b = pos(s); s = key("DPAD_DOWN")
        if not check(name + "-runter", s, 1, False): return
        if pos(s) == b: break
        depth += 1
    shot(name + "-unten")
    for _ in range(depth):
        s = key("DPAD_UP")
        if not check(name + "-hoch", s, 1, False): return
    if pos(s)[0] != r0: fail(name, f"nach {depth}× runter/hoch in Reihe {pos(s)[0]}", s)
    # über die erste Reihe hinaus in die Kopfzeile und zurück
    for _ in range(4): s = key("DPAD_UP"); check(name + "-kopf", s, 1, False)
    shot(name + "-kopf")
    for _ in range(5): s = key("DPAD_DOWN"); check(name + "-kopf-zurueck", s, 1, False)
    # Menü und zurück
    for _ in range(9):
        s = key("DPAD_LEFT")
        if s.get("rail"): break
    if check(name + "-menue", s, 1, True):
        s = key("DPAD_RIGHT"); check(name + "-aus-menue", s, 1, False)
    ok(f"{name}: {depth + 1} Reihen, Kopfzeile, Menü und zurück")

def burst(*codes):
    """Tasten ohne Pause hintereinander"""
    trail.extend(codes)
    adb("shell", "input", "keyevent", *["KEYCODE_" + c for c in codes]); time.sleep(0.9)

def probe(where):
    """Navigiert die Seite wirklich? Die Markierung muss auf Pfeile reagieren (Fokus allein reicht nicht)."""
    s = state()
    if not check(where, s, 1, False): return False
    a = pos(s); s = key("DPAD_RIGHT")
    # Reihe mit nur einem Titel oder am Ende: mit runter/hoch prüfen
    if pos(s) == a: s = key("DPAD_DOWN")
    if pos(s) == a: s = key("DPAD_UP")
    if pos(s) == a or not s.get("ctrl"): fail(where, f"Markierung bewegt sich nicht ({a})", s); return False
    return True

def to_rail():
    s = state()
    for _ in range(14):
        if s.get("rail"): return True
        s = key("DPAD_LEFT")
    return bool(s.get("rail"))

def menu_stress(tab):
    """hin und her, ins Menü, zurück, weiter navigieren: in allen Spielarten"""
    n = "menue-" + tab
    def fresh():
        start(); link("fundus://tab/" + tab); time.sleep(3.5)
    fresh(); good = 0
    def run(name, f):
        nonlocal good
        trail.append("[" + name + "]")
        f()
        if probe(n + "-" + name): good += 1
        else: fresh()
    R, L, D, U, C = "DPAD_RIGHT", "DPAD_LEFT", "DPAD_DOWN", "DPAD_UP", "DPAD_CENTER"
    def back(): to_rail(); key(R)
    run("einfach", lambda: (key(R), key(R), key(L), back()))
    run("zweimal", lambda: (back(), back(), back()))
    run("reihen", lambda: (key(D), key(R), key(R), key(U), key(R), key(D), back()))
    run("schnell", lambda: (burst(R, R, R, L, L, L, L, L, L, L), to_rail(), key(R)))
    run("sehr-schnell", lambda: (burst(R, R, L, L, L, L, L, L, R, R)))
    for i in range(6):
        run(f"hektisch{i}", lambda: (burst(*([R] * (i % 4)), *([L] * (5 + i))), burst(L, L, R) if i % 2 else None, to_rail(), key(R)))
    run("halten", lambda: (burst(R, R, R, R, R), link("fundus://test/hold"), time.sleep(2.5), key(R)))
    run("halten-warten", lambda: (burst(R, R, R, R, R), link("fundus://test/hold"), time.sleep(8), key(R)))
    # zu oft links: Fokus muss auf dem Menüpunkt bleiben, einmal rechts genügt
    run("zu-oft-links", lambda: (to_rail(), key(L), key(L), key(L), key(R)))
    run("dienst-links", lambda: (to_rail(), [key(D) for _ in range(6)], key(L), key(L), [key(R) for _ in range(3)]))
    run("im-menue", lambda: (to_rail(), key(D), key(U), key(U), key(D), key(D), key(R)))
    run("dienste", lambda: (to_rail(), [key(D) for _ in range(7)], [key(R) for _ in range(4)]))
    run("oeffnen", lambda: (key(R), key(C), time.sleep(2.5), key("BACK"), time.sleep(1), back()))
    run("oeffnen-menue", lambda: (key(C), time.sleep(2.5), to_rail(), key(R), key("BACK"), time.sleep(1), back()))
    run("oeffnen-im-menue-zurueck", lambda: (key(C), time.sleep(2.5), to_rail(), key("BACK"), time.sleep(1), key(R)))
    run("kopfzeile", lambda: ([key(U) for _ in range(4)], to_rail(), key(R), key(D), key(D)))
    run("klick-selbe-seite", lambda: (to_rail(), key(C), time.sleep(1), back()))
    run("klick-andere-seite", lambda: (to_rail(), key(D), key(D), key(C), time.sleep(1.5), back()))
    run("lange-im-menue", lambda: (to_rail(), time.sleep(100), key(R)))
    ok(f"{n}: {good} von 24 Wegen ins Menü und zurück")

def detail(name, m, i):
    link(f"fundus://title/{m}/{i}"); time.sleep(5)
    s = state(); shot(name)
    if not check(name, s, 2, False): return
    n, last = 0, pixels()
    for _ in range(25):
        s = key("DPAD_DOWN")
        if not check(name + "-runter", s, 2, False): return
        p = pixels()
        if p == last: break
        last = p; n += 1
        if n == 3: shot(name + "-mitte")
    shot(name + "-unten")
    # am Ende dreimal weiter drücken, danach muss „hoch“ sofort wirken
    for _ in range(3): key("DPAD_DOWN")
    b = pixels(); s = key("DPAD_UP"); check(name + "-hoch", s, 2, False)
    if n > 1 and pixels() == b: fail(name, "unten eingefroren: hoch bewegt nichts", s)
    for _ in range(n + 4):
        s = key("DPAD_UP")
        if not check(name + "-hoch", s, 2, False): return
    b = pixels(); s = key("DPAD_DOWN")
    if n > 1 and pixels() == b: fail(name, "oben eingefroren: runter bewegt nichts", s)
    for _ in range(9):
        s = key("DPAD_LEFT")
        if s.get("rail"): break
    if check(name + "-menue", s, 2, True): s = key("DPAD_RIGHT"); check(name + "-aus-menue", s, 2, False)
    s = key("BACK"); time.sleep(0.6); s = state()
    check(name + "-zurueck", s, 1, False)
    ok(f"{name}: {n} Schritte runter, wieder hoch, Menü, zurück")

def main():
    s = start(); time.sleep(3); shot("start")
    check("start", state(), 1)
    for t in ["tips", "watch"]:
        try: menu_stress(t)
        except Exception as e: fail("menue-" + t, f"Testfehler {type(e).__name__}: {e}")
    for n, t in [("entdecken", "tips"), ("merkliste", "watch"), ("favoriten", "fav"), ("neu", "news"), ("verfolgt", "follow")]:
        try: rows_page(n, t)
        except Exception as e: fail(n, f"Testfehler {type(e).__name__}: {e}")

    # schnell blättern in Schüben (Laden beginnt nach 0,2 s und wird abgebrochen): am Ende müssen die Infos da sein
    link("fundus://tab/tips"); time.sleep(3); bad = 0
    for i in range(6):
        for _ in range(3):
            adb("shell", "input", "keyevent", "KEYCODE_DPAD_DOWN" if i % 2 else "KEYCODE_DPAD_RIGHT"); time.sleep(0.25)
        for _ in range(12):
            time.sleep(1); s = state()
            if s.get("info"): break
        if not s.get("info"): bad += 1; fail("infos", "Infos zum markierten Titel fehlen nach schnellem Blättern", s)
    if not bad: ok("Schnell blättern: Infos sind immer da")

    # Titel aus der Reihe öffnen, zurück: dieselbe Karte markiert
    link("fundus://tab/watch"); time.sleep(3); key("DPAD_RIGHT"); a = state()
    key("DPAD_CENTER"); time.sleep(2.5); s = state(); check("oeffnen", s, 2, False)
    key("BACK"); time.sleep(1); s = state()
    if check("oeffnen-zurueck", s, 1, False):
        if pos(s) != pos(a): fail("oeffnen-zurueck", f"Markierung {pos(s)} statt {pos(a)}", s)
        else: ok("Titel öffnen und zurück: dieselbe Karte markiert")

    # Suche: Einstieg im Feld, tippen, zu den Treffern
    link("fundus://tab/search"); time.sleep(4); shot("suche"); check("suche", state(), 1, False)
    key("DPAD_CENTER"); time.sleep(1.5)
    if "mInputShown=true" not in adb("shell", "dumpsys", "input_method"): fail("suche-tippen", "OK öffnet die Tastatur nicht", raw())
    adb("shell", "input", "text", "dark"); time.sleep(3)
    if "mInputShown=true" in adb("shell", "dumpsys", "input_method"): shot("suche-tastatur"); key("BACK"); time.sleep(1)
    s = state(); check("suche-tippen", s, 1)
    s = key("DPAD_DOWN")
    check("suche-treffer", s, 1, False); shot("suche-treffer")
    b = pos(s); s = key("DPAD_RIGHT")
    if b is None or pos(s) == b: fail("suche-treffer", "Treffer nicht erreichbar", s)
    else: ok("Suche: tippen, zu den Treffern, blättern")
    for _ in range(5): s = key("DPAD_UP"); check("suche-hoch", s, 1, False)
    shot("suche-oben")

    detail("detail-serie", "serie", 70523)
    detail("detail-film", "film", 329865)

    # Einstellungen, Abo-Planer, Heute Abend: hinunter und hinauf ohne Fokusverlust
    for n, u, d in [("einstellungen", "tab/settings", 1), ("abo-planer", "planner/x", 2), ("heute-abend", "tonight/x", 2)]:
        link("fundus://" + u); time.sleep(4); s = state(); shot(n)
        if not check(n, s, d, False): continue
        good = True
        for i in range(14):
            s = key("DPAD_DOWN"); good = good and check(n + "-runter", s, d, False)
            if i == 5: shot(n + "-mitte")
        shot(n + "-unten")
        for _ in range(14): s = key("DPAD_UP"); good = good and check(n + "-hoch", s, d, False)
        if good: ok(n + ": hinunter und hinauf")

    # Grund-Abfrage: „Gefällt nicht“ über die App auslösen
    link("fundus://test/reason"); time.sleep(2.5); shot("grund")
    adb("shell", "input", "keyevent", "KEYCODE_DPAD_RIGHT"); adb("shell", "input", "keyevent", "KEYCODE_DPAD_CENTER"); time.sleep(1.5)
    s = state()
    if s.get("dialog"): fail("grund", "Abfrage schließt nicht nach der Auswahl", s)
    elif check("grund", s): ok("Grund-Abfrage: auswählen und zurück")

    head = f"{len(fails)} Fehler, {len(lines)} Abläufe in Ordnung"
    open(os.path.join(OUT, "bericht.md"), "w").write("# Bedientest Fundus TV\n\n" + head + "\n\n" + "\n".join(lines) + "\n\n" + "\n".join("- ✗ " + f for f in fails) + "\n")
    print(f"::{'error' if fails else 'notice'} title=Bedientest::{head}")
    for f in fails[:10]: print("::error title=Bedientest::" + f.replace("%", "%25")[:900])
    sys.exit(1 if fails else 0)

main()
