"""Tiny adb helper for the emulator test: tap app widgets by text, or lock-screen widgets by position."""
import re, subprocess, sys, time, xml.etree.ElementTree as ET

def sh(*a):
    return subprocess.run(["adb", "shell", *a], capture_output=True, text=True).stdout

def raw_nodes():
    for _ in range(5):
        sh("uiautomator", "dump", "/sdcard/ui.xml")
        x = sh("cat", "/sdcard/ui.xml")
        if "<hierarchy" in x:
            return list(ET.fromstring(x[x.index("<?xml") if "<?xml" in x else x.index("<hierarchy"):]).iter("node"))
        time.sleep(1)
    raise SystemExit("ui dump failed")

def is_system_popup(ns):
    """A system "X isn't responding" / "X keeps stopping" dialog (often Pixel Launcher right after
    the emulator boots). It takes focus, so the dump shows only the dialog and typing goes nowhere."""
    return any(re.search(r"isn.t responding|keeps stopping|has stopped", n.get("text") or "") for n in ns)

def dismiss_popups():
    for _ in range(5):
        ns = raw_nodes()
        if not is_system_popup(ns):
            return ns
        btn = next((n for n in ns if (n.get("text") or "") in ("Wait", "Close app", "OK")), None)
        print("    closing system popup", file=sys.stderr)
        if btn is not None:
            tap(center(btn))
        else:
            sh("input", "keyevent", "KEYCODE_BACK")
        time.sleep(1.5)
    return raw_nodes()

def nodes():
    return dismiss_popups()

def center(n):
    a, b, c, d = map(int, re.findall(r"\d+", n.get("bounds")))
    return (a + c) // 2, (b + d) // 2

def find(pred, scroll=True):
    for i in range(8):
        for n in nodes():
            if pred(n):
                return center(n)
        if not scroll:
            break
        sh("input", "swipe", "540", "1500", "540", "700", "400")
        time.sleep(1)
    return None

def tap(xy):
    sh("input", "tap", str(xy[0]), str(xy[1]))

def lockdump():
    out = subprocess.run(["adb", "shell", "dumpsys", "activity", "service", "org.alahsan.timerlock"],
                         capture_output=True, text=True).stdout
    return out

cmd, args = sys.argv[1], sys.argv[2:]
if cmd == "tap-text":            # exact text
    xy = find(lambda n: n.get("text") == args[0])
    if not xy: raise SystemExit("not found: " + args[0])
    tap(xy)
elif cmd == "tap-any":           # first of several exact texts (e.g. another app's button), no scrolling
    for _ in range(4):
        ns = nodes()
        hit = next((n for t in args for n in ns if (n.get("text") or "") == t), None)
        if hit is not None:
            tap(center(hit)); break
        time.sleep(1.5)
    else:
        raise SystemExit("none found: " + ", ".join(args))
elif cmd == "find-text":         # like has-text, but scrolls the page to look for it
    sys.exit(0 if find(lambda n: args[0] in (n.get("text") or "")) else 1)
elif cmd == "has-text":
    sys.exit(0 if find(lambda n: args[0] in (n.get("text") or ""), scroll=False) else 1)
elif cmd == "tap-edit":          # n-th text field currently on screen
    eds = [m for m in nodes() if m.get("class") == "android.widget.EditText"]
    if len(eds) <= int(args[0]): raise SystemExit("edit not found")
    tap(center(eds[int(args[0])]))
elif cmd == "scroll-to-edit":    # scroll until a field with this hint/text is visible, then tap it
    xy = find(lambda n: n.get("class") == "android.widget.EditText" and
              (args[0] in (n.get("text") or "") or args[0] in (n.get("hint") or "")))
    if not xy: raise SystemExit("edit not found: " + args[0])
    tap(xy)
elif cmd == "lock-tap":          # gear / key1 / keyok ... on the black lock screen
    m = re.search(r"LOCKPOS %s (\d+) (\d+)" % re.escape(args[0]), lockdump())
    if not m: raise SystemExit("lock widget not found: " + args[0])
    tap((m.group(1), m.group(2)))
elif cmd == "key":              # the generated emergency key shown in the dialog (content-desc KEY:12345678)
    for n in nodes():
        d = n.get("content-desc") or ""
        if d.startswith("KEY:"):
            print(d[4:]); break
    else:
        raise SystemExit("key not found")
elif cmd == "dismiss-popups":    # close any system ANR/crash dialog before typing into the app
    dismiss_popups()
elif cmd == "lock-state":
    print("\n".join(l for l in lockdump().splitlines() if l.strip().startswith("LOCK")))
