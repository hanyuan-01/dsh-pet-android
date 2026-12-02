"""Open the pet's context menu by long-pressing wherever the pet currently is.

The pet walks around, so the long-press point cannot be hardcoded: this reads the
overlay window rect from `dumpsys window windows`, presses its centre for 2 s,
and waits for `MenuWindow: shown` to appear in logcat.

Usage:
    python open_menu.py [--close]

--close taps far outside the panel instead (the panel dismisses on ACTION_OUTSIDE).
Exit code 1 if the menu did not open.
"""
import re
import subprocess
import sys
import time

ADB = r"D:\dsh-pet\_toolchain\android-sdk\platform-tools\adb.exe"

# mAttrs={(437,939)(326x301) gr=TOP START CENTER ... ty=APPLICATION_OVERLAY
ATTRS_RE = re.compile(
    r"mAttrs=\{\((-?\d+),(-?\d+)\)\((\d+)x(\d+)\).*?ty=APPLICATION_OVERLAY"
)


def sh(*args, timeout=20):
    return subprocess.run([ADB, "shell", *args], capture_output=True,
                          text=True, errors="replace", timeout=timeout).stdout


def pet_rect():
    out = subprocess.run([ADB, "shell", "dumpsys", "window", "windows"],
                         capture_output=True, text=True, errors="replace").stdout
    m = ATTRS_RE.search(out)
    if not m:
        return None
    return tuple(int(m.group(i)) for i in (1, 2, 3, 4))


def main():
    if "--close" in sys.argv:
        sh("input", "tap", "30", "300")
        print("tapped outside to dismiss")
        return 0

    rect = pet_rect()
    if rect is None:
        print("no pet overlay window found (is the pet started?)")
        return 1
    x, y, w, h = rect
    cx, cy = x + w // 2, y + h // 2
    print(f"pet window ({x},{y}) {w}x{h} -> long press ({cx},{cy})")
    subprocess.run([ADB, "shell", "input", "swipe",
                    str(cx), str(cy), str(cx + 1), str(cy), "2000"])
    time.sleep(1.5)
    log = subprocess.run([ADB, "logcat", "-d", "-t", "120"],
                         capture_output=True, text=True, errors="replace").stdout
    if "MenuWindow: shown" in log:
        print("menu open")
        return 0
    print("menu did NOT open")
    return 1


if __name__ == "__main__":
    sys.exit(main())
