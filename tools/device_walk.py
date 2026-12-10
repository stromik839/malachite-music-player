#!/usr/bin/env python3
"""
Walks through Malachite on an emulator the way a person would: the first-run screens, the
permissions, the main folder, importing the test songs, then the songs list, the song screen,
every tab, healing, settings, help and search. Buttons are found by the words on the screen
(the emulator speaks English, so the app does too; the words come from the app's own
dictionary). After every step the words on the screen are printed, so the build log shows
what each Android version displayed.

A missing button is reported (the interface may have changed), a crash of the app is a
failure. Usage (from the repository root, with one emulator attached): device_walk.py <api>
"""
import html
import os
import re
import subprocess
import sys
import time

PKG = "app.malachite.player"
API = sys.argv[1] if len(sys.argv) > 1 else "?"
OUT = f"device-report/api-{API}"
os.makedirs(OUT, exist_ok=True)
missing = []


def adb(*args, timeout=60):
    try:
        return subprocess.run(["adb", *args], capture_output=True, text=True, timeout=timeout).stdout
    except subprocess.TimeoutExpired:
        return ""


def load_english():
    words, block = {}, []
    for line in open("core/src/main/resources/i18n/en.txt", encoding="utf-8").read().split("\n") + [""]:
        if line.startswith("#"):
            continue
        if not line.strip():
            if len(block) == 2:
                words[block[0]] = block[1]
            block = []
        else:
            block.append(line)
    return words


EN = load_english()


def pattern(ru):
    """The English text of a Russian one as a regular expression ({} holes match anything)."""
    return "^" + ".*".join(re.escape(part) for part in EN.get(ru, ru).split("{}")) + "$"


size = re.search(r"(\d+)x(\d+)", adb("shell", "wm", "size"))
W, H = (int(size.group(1)), int(size.group(2))) if size else (1080, 2400)


dismissed = 0


def dump():
    """The screen's elements; a system "… isn't responding" window over it is closed with "Wait"."""
    global dismissed
    nodes = []
    for _ in range(4):
        nodes = raw_dump()
        # another app crashed ("Messages has stopped"): close its window and go on
        crash = next((n for n in nodes if re.search(r"(has stopped|keeps stopping|остановлено|постоянно останавливается)$", n["text"])), None)
        if crash and dismissed < 12:
            dismissed += 1
            if "Malachite" in crash["text"]:
                print(f"::error::Android API {API}: «{crash['text']}» — the app itself crashed")
            else:
                print(f"  (system window «{crash['text']}» over the screen: closed)")
            close = next((n for n in nodes if n["text"] in ("Close app", "Close", "OK", "Закрыть приложение", "Закрыть", "ОК")), None)
            if close:
                tap(close)
            else:
                adb("shell", "input", "keyevent", "4")
            time.sleep(3)
            continue
        anr = next((n for n in nodes if re.search(r"(isn.t responding|не отвечает)$", n["text"])), None)
        wait = next((n for n in nodes if n["text"] in ("Wait", "Подождать")), None)
        close = next((n for n in nodes if n["text"] in ("Close app", "Закрыть приложение")), None)
        if not anr or not (wait or close) or dismissed >= 20:
            return nodes
        dismissed += 1
        if "Malachite" in anr["text"]:
            # the app itself: given the time it asks for, and reported
            print(f"::warning::Android API {API}: «{anr['text']}» — the app itself was not responding")
            tap(wait or close)
        else:
            # another app of the emulator (its launcher, System UI) hangs at boot: waiting only
            # brought the window back again and again, so it is closed (Android starts it anew)
            print(f"  (system window «{anr['text']}» over the screen: closed)")
            tap(close or wait)
        time.sleep(4)
    return nodes


def raw_dump():
    # (the dump waits for the screen to be still: anything moving makes it fail, so playback is
    # paused before the screens are read)
    for _ in range(3):
        adb("shell", "rm", "-f", "/sdcard/ui.xml")
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml", timeout=20)
        xml = adb("shell", "cat", "/sdcard/ui.xml")
        if "<hierarchy" in xml:
            nodes = []
            for m in re.finditer(r"<node ([^>]*?)/?>", xml):
                a = dict(re.findall(r'([\w-]+)="([^"]*)"', m.group(1)))
                b = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", a.get("bounds", ""))
                if not b:
                    continue
                x1, y1, x2, y2 = map(int, b.groups())
                if x2 <= x1 or y2 <= y1:
                    continue
                nodes.append({
                    "cls": a.get("class", ""),
                    "rid": a.get("resource-id", ""),
                    "text": html.unescape(a.get("text", "")).strip(),
                    "desc": html.unescape(a.get("content-desc", "")).strip(),
                    "enabled": a.get("enabled") == "true",
                    "clickable": a.get("clickable") == "true",
                    "focused": a.get("focused") == "true",
                    "box": (x1, y1, x2, y2),
                })
            return nodes
        time.sleep(1.5)
    return []


def words(nodes):
    seen = []
    for n in nodes:
        for v in (n["text"], n["desc"]):
            if v and v not in seen:
                seen.append(v)
    return " | ".join(seen)[:1400] or "(nothing readable)"


def layout(nodes, limit=70):
    """The screen's elements with their places and names in the system's layout: what a system
    window the walk could not work really shows."""
    out = []
    for n in nodes:
        rid = n["rid"].split("/")[-1]
        label = (n["text"] or n["desc"])[:28]
        if not (label or rid or n["clickable"]):
            continue
        flags = "".join(f for f, on in (("c", n["clickable"]), ("e", n["enabled"]), ("f", n["focused"])) if on)
        out.append(f"{n['cls'].split('.')[-1]}#{rid} «{label}» {list(n['box'])} {flags}")
        if len(out) >= limit:
            break
    return "; ".join(out) or "(nothing readable)"


def alive():
    return adb("shell", "pidof", PKG).strip() != ""


def responsive():
    return adb("shell", "echo", "ok", timeout=20).strip() == "ok"


def give_up_if_dead(where):
    """An emulator that stopped answering cannot be walked any further: the rest only waits."""
    if not responsive():
        print(f"::error::Android API {API}: the emulator stopped answering ({where})")
        sys.exit(3)


shots = 0


def screen(name):
    global shots
    nodes = dump()
    shots += 1
    # numbered: "songs" and "Songs" must not be one file where letter case does not count
    safe = re.sub(r"[^\w-]+", "-", name)
    with open(f"{OUT}/walk-{shots:02d}-{safe}.png", "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
    print(f"  [{name}] {words(nodes)}")
    return nodes


def find(nodes, ru=None, regex=None, desc=False, lowest=False, enabled=True):
    pat = re.compile(regex or pattern(ru))
    hits = [n for n in nodes if pat.search(n["desc"] if desc else n["text"]) and (n["enabled"] or not enabled)]
    if not hits:
        return None
    return max(hits, key=lambda n: n["box"][1]) if lowest else hits[0]


def tap(n):
    x1, y1, x2, y2 = n["box"]
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


def swipe_up():
    # slow: a fast swipe flings the list on, and a moving screen cannot be read
    adb("shell", "input", "swipe", str(W // 2), str(int(H * 0.7)), str(W // 2), str(int(H * 0.4)), "700")
    time.sleep(1.2)


def scroll_top():
    for _ in range(4):
        adb("shell", "input", "swipe", str(W // 2), str(int(H * 0.3)), str(W // 2), str(int(H * 0.8)), "300")
    time.sleep(1.5)


def back():
    adb("shell", "input", "keyevent", "4")
    time.sleep(1.5)


STATES = {"0": "NONE", "1": "STOPPED", "2": "PAUSED", "3": "PLAYING", "6": "BUFFERING", "7": "ERROR", "8": "CONNECTING"}


def media_state():
    """The player's state and position as Android sees them (what the notification and lock screen show)."""
    out = adb("shell", "dumpsys", "media_session", timeout=20)
    at = out.find("package=" + PKG)
    m = re.search(r"PlaybackState \{state=(\w+)(?:\((\d+)\))?, position=(-?\d+)", out[at:] if at >= 0 else out)
    if not m:
        return None, None
    name = STATES.get(m.group(2) or m.group(1), m.group(1))
    return name, int(m.group(3))


def media_info():
    """The actions Android offers for the player (notification, lock screen) and the song it shows."""
    out = adb("shell", "dumpsys", "media_session", timeout=20)
    at = out.find("package=" + PKG)
    part = out[at:] if at >= 0 else out
    a = re.search(r"actions=(\d+)", part)
    d = re.search(r"description=([^,\n]*)", part)
    return (int(a.group(1)) if a else None), (d.group(1).strip() if d else None)


def wait_state(want, seconds):
    end = time.time() + seconds
    st = pos = None
    while time.time() < end:
        st, pos = media_state()
        if st == want:
            break
        time.sleep(0.2)
    return st, pos


def follow(seconds):
    """States one after another for a while after a tap: "PLAYING 0.0 s → BUFFERING 0.3 s → PLAYING 0.6 s"."""
    t0 = time.time()
    seen = []
    pos = None
    while time.time() - t0 < seconds:
        st, pos = media_state()
        if st and (not seen or seen[-1][0] != st):
            seen.append((st, time.time() - t0))
    return " → ".join(f"{s} {t:.1f} s" for s, t in seen) or "nothing reported", seen, pos


def step(name, ru=None, regex=None, desc=False, lowest=False, scroll=0, wait=12, optional=False):
    """Waits for a button (scrolling down when asked) and taps it."""
    end = time.time() + wait
    swipes = 0
    nodes = []
    while True:
        nodes = dump()
        n = find(nodes, ru, regex, desc, lowest)
        if n:
            print(f"OK   {name}")
            tap(n)
            time.sleep(2)
            if not alive():
                print(f"::error::Android API {API}: the app is gone after «{name}»")
            return True
        if swipes < scroll:
            swipe_up()
            swipes += 1
            continue
        if time.time() > end:
            if not nodes:
                give_up_if_dead(f"looking for «{name}»")
            print(f"{'SKIP' if optional else 'MISS'} {name} — on the screen: {words(nodes)}")
            if not optional:
                missing.append(name)
            return False
        time.sleep(1.5)



def in_app():
    """Whether the player's window is the one in front (not the system's file picker)."""
    out = adb("shell", "dumpsys", "window")
    focus = re.findall(r"mCurrentFocus=.*", out)
    return any(PKG in f for f in focus)


def back_to_app():
    for _ in range(3):
        if in_app():
            return
        back()
    if not in_app():
        adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1")
        time.sleep(3)


def system_tap(regex, wait=8, desc=False):
    """Taps an element of a system window (the file picker): its words are the system's own."""
    end = time.time() + wait
    while time.time() < end:
        n = find(dump(), regex=regex, desc=desc)
        if n:
            tap(n)
            time.sleep(2)
            return True
        time.sleep(1)
    return False


def pick_folder(name):
    """In the system's folder picker: open the phone's folder [name] and allow the player to use it.
    Gives the folder that was chosen (another one when [name] could not be opened), or None."""
    storage = r"(?i)(android sdk built for|sdk_gphone|internal (shared )?storage|^aosp)"
    folder = rf"^{re.escape(name)}$"

    # the folders Android makes on its storage: they show where the picker's list is on the screen
    shelf = r"^(0walk|Alarms|Android|Audiobooks|DCIM|Documents|Download|Malachite|Movies|Music|Notifications|Pictures|Podcasts|Recordings|Ringtones)$"

    def scroll_list(nodes):
        # within the list itself: on some phones it is a small window in the middle of the screen,
        # and a swipe below it moves nothing
        items = [n for n in nodes if re.match(shelf, n["text"])]
        if len(items) >= 2:
            top = min(items, key=lambda n: n["box"][1])
            low = max(items, key=lambda n: n["box"][3])
            x = (low["box"][0] + low["box"][2]) // 2
            y1, y2 = (low["box"][1] + low["box"][3]) // 2, (top["box"][1] + top["box"][3]) // 2
            adb("shell", "input", "swipe", str(x), str(y1), str(x), str(y2), "900")
        else:
            adb("shell", "input", "swipe", str(W // 4), str(int(H * 0.7)), str(W // 4), str(int(H * 0.4)), "700")
        time.sleep(1.5)

    def press(n, nodes, how):
        """One way of opening a folder of the list. On Android 11 the walk's taps on a folder were
        lost again and again while its taps on buttons worked, so other ways are tried as well."""
        x1, y1, x2, y2 = n["box"]
        cx, cy = (x1 + x2) // 2, (y1 + y2) // 2
        if how == "a tap on the name":
            tap(n)
        elif how == "a tap on the row":
            # the smallest tappable element around the name (its row), in its middle; never the
            # whole list, whose middle is another folder
            rows = [m for m in nodes if m["clickable"] and m["box"][0] <= cx <= m["box"][2] and m["box"][1] <= cy <= m["box"][3]
                    and m["box"][3] - m["box"][1] <= 3 * (y2 - y1) + 80]
            row = min(rows, key=lambda m: (m["box"][2] - m["box"][0]) * (m["box"][3] - m["box"][1]), default=None)
            bx = row["box"] if row else (x1, y1, min(W - 40, x2 + (W - x2) // 2), y2)
            adb("shell", "input", "tap", str((bx[0] + bx[2]) // 2), str((bx[1] + bx[3]) // 2))
        elif how == "a finger held a moment":
            adb("shell", "input", "swipe", str(cx), str(cy), str(cx), str(cy), "180")
        elif how == "the keyboard":
            # the arrows move along the list until the folder's row has the focus; Enter opens it
            for _ in range(14):
                f = next((m for m in dump() if m["focused"]), None)
                if f and f["box"][1] <= cy <= f["box"][3] and f["box"][3] - f["box"][1] < H // 3:
                    adb("shell", "input", "keyevent", "66")
                    return
                adb("shell", "input", "keyevent", "20")
                time.sleep(0.8)
            print(f"  the keyboard did not reach «{name}»")

    ways = ["a tap on the name", "a tap on the row", "a finger held a moment", "the keyboard"]

    def open_folder():
        # a list shows more folders at once than a grid of big tiles (Android 9)
        if system_tap(r"(?i)^list view$", wait=2, desc=True) or system_tap(r"(?i)^list view$", wait=1):
            time.sleep(1.5)  # the list settles: a tap while it moves is lost
        tried = 0
        for i in range(10):
            nodes = dump()
            n = find(nodes, regex=folder)
            # the lowest folder on the screen may be half hidden under the picker's button bar:
            # the list is moved up first (unless it cannot move any more)
            lowest = max((m["box"][3] for m in nodes if re.match(shelf, m["text"])), default=0)
            if n and (n["box"][3] < lowest or i >= 6):
                how = ways[tried % len(ways)]
                press(n, nodes, how)
                tried += 1
                time.sleep(2.5)
                # inside it now: the phone's own folders are gone from the screen
                after = dump()
                if not find(after, regex=r"^(Alarms|DCIM)$"):
                    if tried > 1:
                        print(f"  «{name}» opened by {how}")
                    return True
                if tried == 1:
                    print(f"  a tap on «{name}» did not open it; the screen: {layout(after)}")
                continue  # once more, another way
            scroll_list(nodes)
        print(f"  folders on the phone's storage: {adb('shell', 'ls', '/sdcard').split()}")
        return False

    def new_folder(fresh):
        """The picker's own "New folder": made in the picker, which then opens it by itself."""
        if not (system_tap(r"(?i)^(new folder|create new folder)$", wait=4, desc=True)
                or system_tap(r"(?i)^(new folder|create new folder)$", wait=2)):
            return False
        time.sleep(2)
        adb("shell", "input", "text", fresh)
        time.sleep(1)
        if not system_tap(r"(?i)^(ok|create)$", wait=5):
            return False
        time.sleep(3)
        return not find(dump(), regex=r"^(Alarms|DCIM)$")

    select = r"(?i)^(select|use this folder|allow access to .*)$"

    def choose():
        if system_tap(select, wait=8):
            return True
        nodes = dump()
        print(f"  no button to choose at first; the screen: {layout(nodes)}")
        # Android 10: a tall heading above the list may push the button bar below the screen;
        # it folds away when the heading (or the list) is pushed up
        head = find(nodes, regex=r"(?i)^files (on|in) ")
        y = (head["box"][1] + head["box"][3]) // 2 if head else int(H * 0.25)
        adb("shell", "input", "swipe", str(W // 2), str(y), str(W // 2), str(max(y - H // 3, 10)), "500")
        time.sleep(1.5)
        if system_tap(select, wait=3):
            print("  the button showed up once the heading was pushed up")
            return True
        adb("shell", "input", "swipe", str(W // 2), str(int(H * 0.8)), str(W // 2), str(int(H * 0.3)), "500")
        time.sleep(1.5)
        if system_tap(select, wait=3):
            print("  the button showed up once the list was pushed up")
            return True
        n = next((m for m in dump() if re.search(r"(button1|button2|pick|select)$", m["rid"]) and m["enabled"]
                  and not re.search(r"(?i)cancel", m["text"])), None)
        if n:
            print(f"  a button found by its name in the layout: {n['rid']} «{n['text']}»")
            tap(n)
            time.sleep(2)
            return True
        return False

    # the picker can take a while to open and to settle (the screen cannot be read while it loads)
    end = time.time() + 40
    while not dump() and time.time() < end:
        time.sleep(2)
    if not dump():
        said = adb("shell", "uiautomator dump /sdcard/ui.xml 2>&1", timeout=20).strip()
        focus = re.findall(r"mCurrentFocus=.*", adb("shell", "dumpsys", "window"))
        print(f"  the picker cannot be read: {said or 'no answer'}; in front: {focus[:1]}")
        return None
    # the phone's storage is open already when its usual folders are on the screen;
    # otherwise (Recent, Downloads) it is chosen from the list of places
    if not find(dump(), regex=r"^(Alarms|Android|DCIM|Download)$"):
        listed = system_tap(r"(?i)^show roots$", wait=4, desc=True)
        if not system_tap(storage, wait=6):
            # Android 8 and 9 hide the phone's storage unless the app asks for it (or the menu's
            # "Show internal storage" is used): that it is missing is worth a warning of its own
            print(f"::warning::Android API {API}: the folder picker does not list the phone's storage")
            if listed:
                back()  # the list of places closes, the picker stays
            system_tap(r"(?i)^more options$", wait=4, desc=True)
            system_tap(r"(?i)^show internal storage$", wait=4)
            system_tap(r"(?i)^show roots$", wait=4, desc=True)
            system_tap(storage, wait=6)
    chosen = name
    if not open_folder():
        print(f"  «{name}» could not be opened in the picker: {words(dump())}")
        # a folder made in the picker is opened by the picker itself
        chosen = name + "new"
        if not new_folder(chosen):
            print(f"  the picker's «New folder» did not help either: {words(dump())}")
            return None
        print(f"  a new folder «{chosen}» was made and opened in the picker instead")
    if not choose():
        print(f"  no button to choose «{chosen}»: {words(dump())}")
        return None
    system_tap(r"(?i)^allow$", wait=6)
    return chosen


def wait_text(regex, seconds):
    end = time.time() + seconds
    while time.time() < end:
        n = find(dump(), regex=regex)
        if n:
            return n["text"]
        time.sleep(2)
    return None


adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity")
time.sleep(6)
screen("start")

# --- first run
step("Next — the user agreement", "Далее — пользовательское соглашение")
step("Accept the agreement", "Принять", scroll=30, wait=60)
step("Got it (one main folder)", "Понятно")
step("Next (permissions)", "Дальше", wait=20)
step("Next (where the main folder is)", "Дальше")
step("Next (full move or not)", "Дальше")
step("Find music on the device", "Найти музыку на устройстве", wait=20)
step("Add the found songs", "Добавить {} в главную папку", wait=120, scroll=3)
step("Done (import)", "Готово", wait=120, scroll=3)
time.sleep(4)
screen("main screen")
step("Skip the tour", "Пропустить", optional=True, wait=10)

# --- songs and the song screen
screen("songs")
step("Play a test song", regex=r"^First Song$", wait=25)
time.sleep(4)
# older Android prints "state=3", newer "state=PLAYING(3)"
playing = re.search(r"state=(3\b|PLAYING)", adb("shell", "dumpsys", "media_session")) is not None
print(f"  playing: {'yes' if playing else 'no (or not reported)'}")
adb("shell", "input", "keyevent", "127")  # pause: a moving progress bar keeps the screen from being read
time.sleep(1)
step("Open the song screen from the mini player", regex=r"^First Song$", lowest=True, wait=10)
time.sleep(2)
nodes = screen("song screen")

# --- seeking and play/pause on the song screen, the way people use them (taps on the bar,
# several quick taps while it plays, pause right after a seek). The song is 45 s long.
bar = next((n for n in nodes if n["cls"].endswith("SeekBar")), None)
play = find(nodes, regex=r"^(Play|Pause)$", desc=True)
if not bar or not play:
    print(f"MISS seek bar or play button — on the screen: {words(nodes)}")
    missing.append("seek bar / play button")
else:
    x1, y1, x2, y2 = bar["box"]

    def tap_bar(frac):
        adb("shell", "input", "tap", str(int(x1 + (x2 - x1) * frac)), str((y1 + y2) // 2))

    def secs(ms):
        return "?" if ms is None else f"{ms / 1000:.1f} s"

    tap_bar(0.75)
    time.sleep(2)
    st, pos = media_state()
    print(f"  seek to 3/4 while paused: {st} at {secs(pos)}")
    if st != "PAUSED" or pos is None or not 25_000 <= pos <= 42_000:
        print(f"::warning::Android API {API}: a seek while paused did not land at about 34 s ({st} at {secs(pos)})")
        missing.append("seek while paused")
    screen("after a seek while paused")

    tap(play)
    st, pos = wait_state("PLAYING", 8)
    print(f"  play button: {st} at {secs(pos)}")
    time.sleep(2)
    busy = adb("shell", "top", "-b", "-n", "1", "-m", "8", timeout=20).strip().splitlines()
    print("  busiest processes while it plays: " + (" / ".join(l.strip()[:110] for l in busy[-9:]) if busy else "no answer"))
    give_up_if_dead("playing on the song screen")
    if st != "PLAYING":
        print(f"::warning::Android API {API}: the play button did not start playback ({st})")
        missing.append("play button")
    time.sleep(1)
    tap_bar(0.25)
    line, seen, pos = follow(3)
    print(f"  seek to 1/4 while playing: {line}; now at {secs(pos)}")
    if pos is None or not 5_000 <= pos <= 20_000:
        # once more: tells a tap lost by the emulator from a seek that does not work
        tap_bar(0.25)
        line2, seen2, pos2 = follow(3)
        works = pos2 is not None and 5_000 <= pos2 <= 20_000
        print(f"::warning::Android API {API}: a seek while playing did not move the player (at {secs(pos)}); "
              f"a second tap: {line2}, at {secs(pos2)} — {'the first tap was lost' if works else 'seeking while playing does not work'}")
        missing.append("seek while playing" + ("" if works else " (twice)"))
        line, seen, pos = line2, seen2, pos2
    back_at = next((t for s2, t in seen[1:] if s2 == "PLAYING"), None)
    if seen and seen[-1][0] != "PLAYING":
        print(f"::warning::Android API {API}: after a seek while playing the player did not play on ({line})")
        missing.append("seek while playing")
    elif back_at is not None:
        print(f"  playing again {back_at * 1000:.0f} ms after the seek")
    # quick taps one after another, like a person looking for a place in the song
    for frac in (0.6, 0.3, 0.8, 0.45, 0.5):
        tap_bar(frac)
        time.sleep(0.25)
    line, seen, pos = follow(3)
    print(f"  five quick seeks while playing: {line}; now at {secs(pos)}")
    if not seen or seen[-1][0] != "PLAYING" or pos is None or not 18_000 <= pos <= 32_000:
        print(f"::warning::Android API {API}: after quick seeks the player is not playing near the middle ({line}, {secs(pos)})")
        missing.append("quick seeks")
    # pause right after a seek: the moment the button used to be wrong
    tap_bar(0.7)
    time.sleep(0.15)
    tap(play)
    st, pos = wait_state("PAUSED", 4)
    print(f"  pause right after a seek: {st} at {secs(pos)}")
    if st != "PAUSED":
        print(f"::warning::Android API {API}: pause right after a seek did not pause ({st})")
        missing.append("pause after a seek")
        adb("shell", "input", "keyevent", "127")
    if not alive():
        print(f"::error::Android API {API}: the app is gone after seeking")
    give_up_if_dead("after seeking")
    time.sleep(1)
    nodes = screen("after seeking and pause")

    # "next" on the last song of the queue: the system must still offer it, and it wraps round
    # to the first song (the button used to vanish there and "next" did nothing)
    nxt = find(nodes, regex=r"^Next$", desc=True)
    if not nxt:
        print("MISS the next button on the song screen")
        missing.append("next button")
    else:
        for _ in range(2):  # First → Second → Third (the songs list is sorted by title)
            tap(nxt)
            time.sleep(1.5)
        acts, now = media_info()
        offered = acts is not None and acts & 32 != 0  # PlaybackState.ACTION_SKIP_TO_NEXT
        print(f"  on the last song «{now}»: next {'offered' if offered else 'NOT offered'} (actions={acts})")
        if not offered:
            print(f"::warning::Android API {API}: on the last song the system does not offer «next»")
            missing.append("next on the last song")
        # Android's media session must not carry the whole queue: sending it on every change of
        # the queue (a thousand songs and more) held the main thread up to a second at each song
        dump_ms = adb("shell", "dumpsys", "media_session", timeout=20)
        at_pkg = dump_ms.find("package=" + PKG)
        qm = re.search(r"queueTitle=[^\n]*?size=(\d+)", dump_ms[at_pkg:] if at_pkg >= 0 else dump_ms)
        qsize = int(qm.group(1)) if qm else None
        print(f"  the queue Android's media session holds: {qsize if qsize is not None else 'not shown by this Android'}")
        if qsize is not None and qsize > 1:
            print(f"::warning::Android API {API}: Android's media session holds the whole queue ({qsize} songs)")
            missing.append("no queue in the system's media session")
        tap(nxt)
        time.sleep(2)
        acts, now = media_info()
        print(f"  next on the last song → «{now}»")
        if not (now or "").startswith("First Song"):
            print(f"::warning::Android API {API}: «next» on the last song did not go round to the first one («{now}»)")
            missing.append("next wraps round")
        if media_state()[0] == "PLAYING":
            adb("shell", "input", "keyevent", "127")
        time.sleep(1)
# the song's menu (a sheet of tiles): the best moment, "don't like" and healing this song are there
if step("Song screen menu", "Ещё", desc=True, optional=True):
    time.sleep(2)
    nodes = screen("song screen menu")
    # a menu item may carry a value ("… здесь (0:05)"): its words before the brackets are enough
    for key in ("Лучший момент здесь ({})", "Не нравится", "Исцелить"):
        word = key.split(" (")[0]
        en = EN.get(key, word).split(" (")[0]
        if not any(n["text"].startswith(en) or n["text"].startswith(word) for n in nodes):
            print(f"MISS «{en}» in the song's menu")
            missing.append(f"song menu: {en}")
    back()
step("Lyrics on the song screen", "Текст", desc=True, optional=True)
time.sleep(3)
screen("lyrics panel")
adb("shell", "input", "keyevent", "127")  # pause: a still screen is easier to read


# --- syncing lyrics by hand (the song's menu): the song plays slower while the big button is held
# for every line; «Skip» passes a line over. «Skip» must leave the player alone: a person pressed it
# and the sound was gone, the system showing 00:00 / 00:00. The song must also stay where it is in
# the queue (the queue used to be replaced by that one song).
def media_speed():
    out = adb("shell", "dumpsys", "media_session", timeout=20)
    at = out.find("package=" + PKG)
    m = re.search(r"PlaybackState \{[^}]*?speed=(-?[\d.]+)", out[at:] if at >= 0 else out)
    return float(m.group(1)) if m else None


def in_s(ms):
    return "?" if ms is None else f"{ms / 1000:.1f} s"


app_uid = None
sound_told = False


def sounding():
    """Whether Android counts a player of the app as started (its sound goes out); None: not told."""
    global app_uid, sound_told
    if app_uid is None:
        # "userId=10154" on older versions, "appId=10154" on newer ones
        m = re.search(r"\b(?:userId|appId)=(\d+)", adb("shell", "dumpsys", "package", PKG, timeout=30))
        app_uid = m.group(1) if m else ""
        if not app_uid:
            print("  (the app's user id is not in «dumpsys package»: the sound cannot be told)")
    if not app_uid:
        return None
    lines = adb("shell", "dumpsys", "audio", timeout=20).splitlines()
    mine = [l for l in lines if re.search(rf"\bu/pid:{app_uid}/", l)]
    if not mine and not sound_told:
        # once: what Android lists about players here, so that the check can be taught it
        sound_told = True
        sample = [l.strip()[:200] for l in lines if "u/pid:" in l or "AudioPlaybackConfiguration" in l][:4]
        print(f"  (no player of uid {app_uid} in «dumpsys audio»; it lists: {sample or 'no players'})")
    return any("state:started" in l for l in mine) if mine else None


def keyboard_away():
    """The on-screen keyboard is closed with "back" (only when it is there: "back" would leave the screen)."""
    out = adb("shell", "dumpsys", "input_method", timeout=20)
    if re.search(r"(mInputShown|isInputViewShown)=true", out):
        adb("shell", "input", "keyevent", "4")
        time.sleep(1.5)


def sync_counter(nodes):
    """The «marked / all» of the sync screen's header ("0:03 • 0.75x • 1/6")."""
    for n in nodes:
        m = re.search(r"(\d+)/(\d+)$", n["text"])
        if m and "x" in n["text"]:
            return int(m.group(1)), int(m.group(2))
    return None


def sync_lyrics():
    if not step("Song screen menu (to sync lyrics)", "Ещё", desc=True, optional=True):
        return
    time.sleep(2)
    if not step("Lyrics sync", "Синхронизация текста", optional=True, wait=6, scroll=1):
        missing.append("song menu: lyrics sync")
        back()
        return
    time.sleep(3)
    nodes = screen("lyrics sync")
    field = next((n for n in nodes if n["cls"].endswith("EditText")), None)
    if field is None:
        print(f"MISS the text field of the lyrics sync — on the screen: {words(nodes)}")
        missing.append("lyrics sync: text field")
        back()
        return
    tap(field)
    time.sleep(1)
    for i in range(6):
        adb("shell", "input", "text", f"Line%snumber%s{i + 1}")
        adb("shell", "input", "keyevent", "66")
    keyboard_away()
    _, songs_before = media_info()
    if not step("Start syncing", "Начать ({} строк)", scroll=4, wait=8, optional=True):
        missing.append("lyrics sync: start")
        back()
        return
    st, pos = wait_state("PLAYING", 8)
    speed = media_speed()
    print(f"  syncing started: {st} at {in_s(pos)}, speed {speed}")
    if st != "PLAYING":
        print(f"::warning::Android API {API}: the song did not play when syncing started ({st})")
        missing.append("lyrics sync: plays from the start")
        adb("shell", "input", "keyevent", "126")
        wait_state("PLAYING", 5)
    adb("shell", "input", "keyevent", "127")  # paused for a moment: a moving screen cannot be read
    time.sleep(1.5)
    nodes = screen("syncing")
    skip = find(nodes, "Пропустить")
    hold = find(nodes, regex=r"^(Hold|Держите)")
    counter = sync_counter(nodes)
    if not skip or not hold or not counter:
        print(f"MISS «Skip», the big button or the counter of the sync — on the screen: {words(nodes)}")
        missing.append("lyrics sync: buttons")
        back()
        return
    print(f"  lines to mark: {counter[1]}")
    adb("shell", "input", "keyevent", "126")
    wait_state("PLAYING", 5)
    x1, y1, x2, y2 = hold["box"]
    cx, cy = (x1 + x2) // 2, (y1 + y2) // 2
    adb("shell", "input", "swipe", str(cx), str(cy), str(cx), str(cy), "1200")  # held while a line is sung
    time.sleep(0.5)
    silent = []
    for k in range(2):
        tap(skip)
        line, seen, _ = follow(2)
        snd = sounding()
        print(f"  «Skip» {k + 1}: {line}; sound {'goes out' if snd else 'NOT going out' if snd is False else 'not told'}")
        if not seen or seen[-1][0] != "PLAYING" or snd is False:
            silent.append(f"{line}, sound {snd}")
    adb("shell", "input", "keyevent", "127")
    time.sleep(1.5)
    nodes = screen("after «Skip»")
    counter = sync_counter(nodes) or counter
    print(f"  marked or passed over: {counter[0]} of {counter[1]}")
    if counter[0] != 3:
        print(f"::warning::Android API {API}: after one held line and two «Skip» the sync counts {counter[0]}, not 3")
        missing.append("lyrics sync: counting")
    adb("shell", "input", "keyevent", "126")
    wait_state("PLAYING", 5)
    for _ in range(max(0, counter[1] - counter[0])):
        tap(skip)
        time.sleep(0.5)
    line, seen, after = follow(2)
    speed = media_speed()
    snd = sounding()
    print(f"  every line passed: {line}; at {in_s(after)}, speed {speed}, sound {'goes out' if snd else 'NOT going out' if snd is False else 'not told'}")
    if not seen or seen[-1][0] != "PLAYING" or snd is False:
        silent.append(f"after the last line: {line}, sound {snd}")
    if speed is not None and abs(speed - 1.0) > 0.01:
        print(f"::warning::Android API {API}: after the sync the speed is still {speed}")
        missing.append("lyrics sync: speed back to normal")
    if silent:
        print(f"::warning::Android API {API}: «Skip» in the lyrics sync stopped the song: " + "; ".join(silent))
        missing.append("lyrics sync: «Skip» keeps playing")
    adb("shell", "input", "keyevent", "127")
    time.sleep(1.5)
    nodes = screen("sync check")
    if not find(nodes, "Проверка: включите песню и посмотрите, совпадает ли текст"):
        print(f"MISS the check of the sync after the last line — on the screen: {words(nodes)}")
        missing.append("lyrics sync: check")
    st, pos = media_state()
    _, now = media_info()
    print(f"  the system shows: {st} at {in_s(pos)}, «{now}» (before: «{songs_before}»)")
    if st not in ("PAUSED", "PLAYING") or not pos:
        print(f"::warning::Android API {API}: after the sync the system shows {st} at {in_s(pos)} (00:00?)")
        missing.append("lyrics sync: the song is still there")
    if not alive():
        print(f"::error::Android API {API}: the app is gone after the lyrics sync")
    give_up_if_dead("after the lyrics sync")
    back()  # the sync is left without saving
    time.sleep(1)


def on_main(nodes):
    """The main screen in front: its tabs, and no song screen, page with «Back» or menu over them."""
    over = any(re.search(r"^(Close sheet|Drag handle)$", n["desc"] or n["text"]) for n in nodes)
    return bool(find(nodes, "Песни", lowest=True)) and not over and not any(
        find(nodes, key, desc=True) for key in ("Назад", "Свернуть"))


def to_main():
    """Back to the main screen: "back" only while something is over it (there "back" leaves the app,
    and the walk went on over the home screen)."""
    for _ in range(4):
        if not in_app():
            back_to_app()
            continue
        if on_main(dump()):
            return
        back()
    nodes = dump()
    if not on_main(nodes):
        print(f"MISS the main screen after the song screen — on the screen: {words(nodes)}")
        missing.append("back to the main screen")


sync_lyrics()
to_main()

# --- every tab
for tab in ["Альбомы", "Исполнители", "Избранное", "Плейлисты", "Исцеление", "Статистика", "Процессы", "Песни"]:
    if step(f"Tab «{EN.get(tab, tab)}»", tab, lowest=True, optional=True):
        time.sleep(2)
        screen(EN.get(tab, tab))
        if tab == "Исцеление":
            # one analysis reads the tags of every song (the tag library must survive R8)
            # what to heal: each step by itself or all at once (nothing is started here)
            if step("Healing: choose what to heal", "Исцелить всё или выбрать, что именно…", optional=True):
                time.sleep(1)
                screen("what to heal")
                if not step("Healing: cancel the choice", "Отмена", optional=True):
                    back()
            # a long description is folded to two lines: «Подробнее» under it opens the whole text
            if step("Healing: open a description", "Подробнее", optional=True):
                time.sleep(1)
                screen("healing description opened")
            if step("Healing: check", "Проверить", optional=True, scroll=2):
                time.sleep(8)
                screen("healing checked")

# --- choosing several songs (the "Songs" tab is open after the loop above)
if step("Choose several songs", "Выбрать несколько", desc=True, optional=True):
    time.sleep(1)
    if step("Choose all songs", "Выбрать все", optional=True):
        time.sleep(1)
        screen("all songs chosen")
    if step("What to do with the chosen songs", "Что сделать с выбранным", desc=True, optional=True):
        time.sleep(1)
        screen("actions for chosen songs")
        if step("Heal the chosen songs", "Исцелить выбранные…", optional=True):
            time.sleep(1)
            screen("what to heal in the chosen songs")
            if not step("Cancel healing the chosen songs", "Отмена", optional=True):
                back()
        else:
            back()
    # hold a song and slide over the others: they are chosen one after another
    if step("Untick all", "Снять все", optional=True):
        time.sleep(1)
        nodes = dump()
        rows = [n for n in nodes if n["text"] in ("First Song", "Second Song", "Third Song")]
        if len(rows) >= 2:
            a, b = rows[0]["box"], rows[-1]["box"]
            out = adb("shell", "input", "draganddrop", str((a[0] + a[2]) // 2), str((a[1] + a[3]) // 2),
                      str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2), "2000")
            time.sleep(2)
            nodes = dump()
            chosen = [n["text"] for n in nodes if n["text"].startswith("Chosen:")]
            print(f"  hold and slide over {len(rows)} songs: {chosen or 'no count on the screen'} {out.strip()[:80] if out else ''}")
            screen("chosen by sliding")
    step("Stop choosing", "Закончить выбор", desc=True, optional=True)

# --- the folder of favourites: a heart on every song, the folder switched on, the copies appear
if step("Favourites: choose several songs", "Выбрать несколько", desc=True, optional=True):
    time.sleep(1)
    step("Favourites: choose all songs", "Выбрать все", optional=True)
    if step("Favourites: what to do with the chosen songs", "Что сделать с выбранным", desc=True, optional=True):
        time.sleep(1)
        if not step("Favourite the chosen songs", "В избранное", optional=True, scroll=2):
            back()
    step("Favourites: stop choosing", "Закончить выбор", desc=True, optional=True)
if step("Tab «Favorites» with its folder", "Избранное", lowest=True, optional=True):
    time.sleep(2)
    if step("Favourites folder: switch on", "Папка «Избранное» на телефоне", optional=True):
        time.sleep(2)
        screen("favourites folder: the room it takes")
        if step("Favourites folder: confirm", "Включить", optional=True):
            # made in the background, after healing of the new songs (if any) is over
            copies, listing = [], ""
            for _ in range(45):
                time.sleep(2)
                listing = adb("shell", "ls", "-a", "/sdcard/Malachite/_Favorites", "/sdcard/Malachite/_Избранное")
                copies = [l.strip() for l in listing.splitlines() if re.search(r"\.(mp3|flac|ogg|opus|m4a|wav)$", l.strip(), re.I)]
                if len(copies) >= 3:
                    break
            nodes = screen("favourites folder on")
            print(f"  copies in the favourites folder: {copies}; hidden from other players: {'.nomedia' in listing}")
            if len(copies) < 3:
                waiting = any(n["text"].startswith(EN.get("Скопирует, когда можно будет: {}", "x").split("{}")[0]) for n in nodes)
                print(f"::warning::Android API {API}: the favourites folder holds {len(copies)} copies of 3 songs{' (still waiting for healing)' if waiting else ''}")
                if not waiting:
                    missing.append("copies in the favourites folder")

# --- settings, help, search
if step("Settings", "Настройки", desc=True, optional=True):
    screen("settings")
    scroll_top()
    if step("Settings: lyrics", "Тексты песен", optional=True, scroll=3):
        screen("settings lyrics")
        back()
    scroll_top()
    if step("Settings: playback", "Воспроизведение и звук", optional=True, scroll=3):
        screen("settings playback")
        # the DJ mixer: turn LOW all the way down (KILL) and let the music play through it
        if step("Equalizer and DJ mixer", "Эквалайзер и DJ-микшер", optional=True, scroll=12):
            time.sleep(1)
            nodes = screen("equalizer and mixer")
            knob = find(nodes, regex=r"^LOW: ", desc=True)
            if not knob:
                print(f"MISS the LOW knob — on the screen: {words(nodes)}")
                missing.append("mixer knob LOW")
            else:
                x1, y1, x2, y2 = knob["box"]
                cx, cy = (x1 + x2) // 2, (y1 + y2) // 2
                adb("shell", "input", "swipe", str(cx), str(cy), str(cx - 380), str(cy + 380), "700")
                time.sleep(1)
                killed = find(dump(), regex=r"^KILL$") is not None
                print(f"  LOW turned all the way down: {'KILL shown' if killed else 'no KILL on the screen'}")
                if not killed:
                    missing.append("mixer KILL")
                adb("shell", "input", "keyevent", "126")  # play: the sound goes through the mixer
                time.sleep(5)
                screen("mixer playing with the bass killed")
                adb("shell", "input", "keyevent", "127")
                time.sleep(1)
                if not alive():
                    print(f"::error::Android API {API}: the app is gone while the mixer played")
            back()
        back()
    # the frosted glass and the cover's colours for the whole app: on for the rest of the walk
    # (the first song has a cover, so both have a picture to work with)
    scroll_top()
    if step("Settings: theme, colours and language", "Тема, цвета и язык", optional=True, scroll=3):
        time.sleep(1)
        for sw in ["Размытие", "Цвета из обложки везде"]:
            if not step(f"Switch on «{EN.get(sw, sw)}»", sw, optional=True, scroll=8):
                missing.append(f"switch {EN.get(sw, sw)}")
            time.sleep(1)
        screen("blur and cover colours on")
        give_up_if_dead("switching on the blur and the cover colours")
        back()
        # the song screen with them: it slides in with its cover and colours
        if step("Open the song screen with the cover colours", regex=r"^First Song$", lowest=True, optional=True, wait=10):
            time.sleep(2)
            nodes = screen("song screen with the cover colours")
            if not find(nodes, regex=r"^Cover$", desc=True):
                print(f"::warning::Android API {API}: no cover on the song screen — on the screen: {words(nodes)}")
                missing.append("cover on the song screen")
            give_up_if_dead("the song screen with the cover colours")
            back()
    scroll_top()
    if step("Settings: recognition by sound", "Узнавание песен по звуку", optional=True, scroll=4):
        screen("settings sound recognition")
        back()
    # the favourites taken elsewhere: into the phone's «Music» through the system's folder picker
    # (twice: the second time nothing is copied again), then into one ZIP file
    scroll_top()
    if step("Settings: moving and backups", "Перенос и резервные копии", optional=True, scroll=8):
        time.sleep(1)
        songs_in_library = adb("shell", "find /sdcard/Malachite -type f -name '*.mp3' | grep -v _Favorites | wc -l").strip()
        # a folder of its own that heads the picker's list: no scrolling through the system's
        # window, which every Android version draws differently
        adb("shell", "mkdir", "-p", "/sdcard/0walk")
        target = "0walk"
        if step("Favourites: copy into a folder", "Скопировать в папку…", optional=True, scroll=6):
            time.sleep(3)
            screen("the system's folder picker")
            picked = pick_folder("0walk")
            target = picked or target
            back_to_app()
            done = wait_text(pattern("Готово. В «{}»:")[:-1], 60) if picked else None
            listing = adb("shell", "ls", "-a", f"/sdcard/{target}/Favorites")
            sent = [l.strip() for l in listing.splitlines() if re.search(r"\.(mp3|flac|ogg|opus|m4a|wav)$", l.strip(), re.I)]
            print(f"  favourites copied into {target}/Favorites: {sent}; note there: {'.malachite-transfer.json' in listing}; the player says: {done}")
            if len(sent) < 3:
                print(f"::warning::Android API {API}: the favourites were not copied through the folder picker ({'picked' if picked else 'the picker could not be worked'})")
            elif step("Favourites: bring the folder up to date", "Докопировать в «{}»", optional=True, scroll=6, wait=15):
                again = wait_text(pattern("Готово. В «{}»:")[:-1], 60)
                print(f"  the second time: {again}")
            screen("favourites taken into a folder")
        back_to_app()
        if step("Favourites: pack into a ZIP", "Упаковать в ZIP", optional=True, scroll=6):
            time.sleep(3)
            screen("the system's save window")
            saved = system_tap(r"(?i)^save$", wait=8)
            back_to_app()
            done = wait_text(pattern("Готово: {} песен в ZIP, {}"), 60) if saved else None
            # the save window opens where a file was saved last: Download, or the folder above
            zips = {d: [l for l in adb("shell", "ls", f"/sdcard/{d}").split() if l.endswith(".zip")] for d in ("Download", target, f"{target}/Favorites")}
            print(f"  favourites packed: {done}; ZIP files: {', '.join(f'{d}: {z}' for d, z in zips.items() if z) or 'none'}")
            if not done:
                print(f"::warning::Android API {API}: the favourites ZIP was not made through the save window")
        back_to_app()
        # the copies taken elsewhere are not new songs: the library must not take them in once more
        time.sleep(15)
        after = adb("shell", "find /sdcard/Malachite -type f -name '*.mp3' | grep -v _Favorites | wc -l").strip()
        print(f"  songs in the main folder before the transfer: {songs_in_library}, after: {after}")
        if songs_in_library.isdigit() and after.isdigit() and int(after) > int(songs_in_library):
            print(f"::warning::Android API {API}: the copies taken into {target} came back into the library as new songs")
            missing.append("copies taken elsewhere stay out of the library")
        back()
    # which build is installed, and what it brought
    scroll_top()
    if step("Settings: what's new", "Что нового", optional=True, scroll=8):
        time.sleep(1)
        screen("what's new")
        if not step("What's new: got it", "Понятно", optional=True):
            back()
    back()
if step("Questions and answers", "Вопросы и ответы", desc=True, optional=True):
    screen("help")
    back()
if step("Search", "Поиск", desc=True, optional=True):
    adb("shell", "input", "text", "First")
    time.sleep(3)
    screen("search First")
    back()
    back()

# --- the «Add» tab: a song is converted with the phone's own encoders, then converted once more
# (last in the walk: the converted song replaces the original, which goes to the trash)
def convert(to_ru, label, now):
    """Finds First Song (now a .{now} file) in the «Add» tab, converts it to {label}, reports the result."""
    def need(ok, what):
        if not ok:
            print(f"::warning::Android API {API}: converting to {label}: «{what}» not found")
            missing.append(f"convert to {label}: {what}")
        return ok
    if not need(step(f"Convert: find First Song ({label})", "Найти песню в библиотеке", optional=True, scroll=4), "search field"):
        return
    adb("shell", "input", "text", "First")
    time.sleep(1)
    # "search" on the keyboard puts it away: swipes and taps then cannot land on its keys
    adb("shell", "input", "keyevent", "66")
    time.sleep(2)
    # the found song's second line («Test Artist • MP3»): the mini player shows «First Song» too
    if not need(step(f"Convert: choose First Song ({label})", regex=rf"^Test Artist • {now}$", optional=True, scroll=2), f"Test Artist • {now}"):
        return
    time.sleep(2)
    if not step(f"Convert: choose {label}", to_ru, optional=True, scroll=3):
        if label != "FLAC":  # FLAC is offered only where the phone has its encoder
            need(False, label + " choice")
        return
    if not need(step(f"Convert: start ({label})", "Перевести", optional=True, scroll=3), "Convert button"):
        return
    end = time.time() + 120
    said = None
    while time.time() < end and said is None:
        time.sleep(3)
        for n in dump():
            if n["text"].startswith("Done:") or n["text"].startswith(EN.get("Не получилось: {}", "?").split("{}")[0]):
                said = n["text"]
    print(f"  converting to {label}: {said or 'no result on the screen in 2 minutes'}")
    if not said or not said.startswith("Done:"):
        print(f"::warning::Android API {API}: converting a song to {label} did not finish well: {said}")
        missing.append(f"convert to {label}")
    # the song has a cover: the tags and the cover must reach the new file too
    elif "could not be carried over" in said:
        print(f"::warning::Android API {API}: converting to {label}: the tags were not carried over: {said}")
        missing.append(f"tags carried over to {label}")


# the search above ends with "back" twice, which can leave the app: open it again
adb("shell", "am", "start", "-n", f"{PKG}/.MainActivity")
time.sleep(5)
if step("Tab «Add»", "Добавить", lowest=True, optional=True, wait=20):
    time.sleep(2)
    screen("add")
    convert("M4A (AAC) — маленький файл, играет везде", "M4A", "MP3")
    screen("after converting to M4A")
    # FLAC: only where the phone has its encoder (the choice is not offered otherwise)
    convert("FLAC — без потерь", "FLAC", "M4A")
    screen("after converting to FLAC")

print(f"Walk on Android API {API}: {'every step found' if not missing else 'not found: ' + ', '.join(missing)}")
if missing:
    print(f"::warning::Android API {API}: the walk did not find {len(missing)} step(s): {', '.join(missing)}")
