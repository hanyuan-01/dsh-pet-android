"""Resolve a menu row id to absolute screen coordinates, then tap it.

The menu panel is taller than the screen, so a row's on-screen position depends
on how far the ScrollView has been scrolled. The app already logs both halves:

    MenuBuilder: row[29] id=modern_settings top=2732 bottom=2840 h=108
    MenuWindow: shown at x=216 y=860 w=864 h=1288 anchor=...
    MenuBuilder: scroll y=1660

so this script reads the most recent of each from `adb logcat -d`, computes the
row's centre in screen space, and taps it.

Usage:
    python tap_row.py <row-id> [--dry-run]

Exit code 1 when the row id is not in the current log (menu closed / not built).
"""
import re
import subprocess
import sys

ADB = r"D:\dsh-pet\_toolchain\android-sdk\platform-tools\adb.exe"

ROW_RE = re.compile(r"MenuBuilder: row\[(\d+)\] id=(\S+) top=(-?\d+) bottom=(-?\d+) h=(\d+)")
WIN_RE = re.compile(r"MenuWindow: shown at x=(-?\d+) y=(-?\d+) w=(\d+) h=(\d+)")
SCROLL_RE = re.compile(r"MenuBuilder: scroll y=(\d+)")
PAD = 6  # the panel's own 6dp padding at the top


def logcat():
    out = subprocess.run(
        [ADB, "logcat", "-d", "-t", "2000"],
        capture_output=True, text=True, errors="replace",
    )
    return out.stdout


def resolve(want):
    """Return (win_x, win_y, win_w, win_h, scroll_y, idx, rid, top, bottom)."""
    text = logcat()
    shown = list(WIN_RE.finditer(text))
    if not shown:
        return None, "no menu open (no 'MenuWindow: shown' in log)"
    win = shown[-1]
    win_x, win_y = int(win.group(1)), int(win.group(2))
    win_w, win_h = int(win.group(3)), int(win.group(4))
    tail = text[win.end():]
    scroll = SCROLL_RE.findall(tail)
    scroll_y = int(scroll[-1]) if scroll else 0
    rows = ROW_RE.findall(tail)
    if not rows:
        return None, "menu window is open but no rows were logged"
    for idx, rid, top, bottom, _h in rows:
        if rid.rstrip("<") == want:
            return (win_x, win_y, win_w, win_h, scroll_y,
                    int(idx), rid, int(top), int(bottom)), None
    return None, f"row {want!r} not found; available: " + ", ".join(r[1] for r in rows)


def main():
    if len(sys.argv) < 2:
        print("usage: tap_row.py <row-id> [--dry-run]")
        return 2
    want = sys.argv[1]
    dry = "--dry-run" in sys.argv
    density = 440 / 160.0
    pad_px = int(PAD * density)

    for attempt in range(6):
        got, err = resolve(want)
        if got is None:
            print(err)
            return 1
        win_x, win_y, win_w, win_h, scroll_y, idx, rid, top, bottom = got
        content_center = (top + bottom) / 2.0
        screen_y = win_y + pad_px + content_center - scroll_y
        # Usable band inside the window, keeping a row-height margin so a tap
        # never lands on the window edge (where the panel rounds off).
        lo = win_y + 60
        hi = win_y + win_h - 60
        if lo <= screen_y <= hi:
            screen_x = win_x + win_w / 2.0
            print(f"row[{idx}] {rid}: content {top}..{bottom} scroll={scroll_y} "
                  f"-> tap ({int(screen_x)}, {int(screen_y)})")
            if dry:
                return 0
            subprocess.run([ADB, "shell", "input", "tap",
                            str(int(screen_x)), str(int(screen_y))])
            return 0
        # Row is outside the visible slice: scroll it into view and re-resolve.
        delta = int(screen_y - (win_y + win_h / 2.0))
        step = max(-1200, min(1200, delta))
        start_y = win_y + win_h / 2.0
        print(f"row[{idx}] {rid} at y={int(screen_y)} is outside "
              f"{int(lo)}..{int(hi)}; scrolling {step}")
        if dry:
            return 0
        subprocess.run([ADB, "shell", "input", "swipe",
                        str(int(win_x + win_w / 2)), str(int(start_y)),
                        str(int(win_x + win_w / 2)), str(int(start_y - step)),
                        "400"])
        import time
        time.sleep(1.2)
    print("gave up scrolling the row into view")
    return 1


if __name__ == "__main__":
    sys.exit(main())
