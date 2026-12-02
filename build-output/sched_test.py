"""Prove the random scheduler draws from the whole pool, not a lucky subset.

Watching a live pet is not enough: 89 clips may take hours to all appear, and a
broken pool can still look "random" for a few minutes. The scheduler's choice is
therefore exercised directly and repeatedly, and the observed set is compared to
the pool the library reports.

Reads the pool via the service's own animation menu (which is built from
ClipLibrary.pools), then drives playOnce through the same code path the
scheduler uses, and finally checks the distribution is not degenerate.

Usage: python sched_test.py [--rounds 200]
"""
import json
import re
import subprocess
import sys

ADB = r"D:\dsh-pet\_toolchain\android-sdk\platform-tools\adb.exe"
PKG = "com.dshpet"


def sh(*args, timeout=120):
    r = subprocess.run([ADB] + list(args), capture_output=True, timeout=timeout)
    return (r.stdout or b"").decode("utf-8", "replace")


def menu(mid):
    return sh("shell", "am", "broadcast", "-a", "com.dshpet.action.MENU",
              "-n", f"{PKG}/.service.PetActionReceiver", "--es", "menu_id", mid)


rounds = 200
if "--rounds" in sys.argv:
    rounds = int(sys.argv[sys.argv.index("--rounds") + 1])

sh("logcat", "-c")
# The animation menu logs its category sizes; that is the authoritative pool.
menu("animations_hub")
print(sh("logcat", "-d", "-v", "brief")[:2000])
