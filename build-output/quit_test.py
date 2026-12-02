"""Probe the quit / restart contract instead of assuming it.

Each scenario starts from a known state, performs one user-visible action, then
asks the SYSTEM what happened — process alive? foreground service present? is a
real overlay window attached? Logs alone are not accepted as proof.

Usage: python quit_test.py
"""
import json
import re
import subprocess
import time

ADB = r"D:\dsh-pet\_toolchain\android-sdk\platform-tools\adb.exe"
PKG = "com.dshpet"


def sh(*args, timeout=90):
    r = subprocess.run([ADB] + list(args), capture_output=True, timeout=timeout)
    return (r.stdout or b"").decode("utf-8", "replace")


def logs():
    return sh("logcat", "-d", "-v", "brief")


def pid():
    return sh("shell", "pidof", PKG).strip()


def service_running():
    out = sh("shell", "dumpsys", "activity", "services", PKG)
    return f"ServiceRecord" in out and f"{PKG}/.service.PetService" in out


def overlay_attached():
    """True only when a real overlay window of ours is in the window list."""
    out = sh("shell", "dumpsys", "window", "windows")
    for line in out.splitlines():
        if "Window #" in line and f" {PKG}}}" in line:
            return True
    return False


def broadcast(action, **extras):
    cmd = ["shell", "am", "broadcast", "-a", action,
           "-n", f"{PKG}/.service.PetActionReceiver"]
    for k, v in extras.items():
        cmd += ["--es", k, v]
    return sh(*cmd)


def menu(mid):
    return broadcast("com.dshpet.action.MENU", menu_id=mid)


def wait_for(pred, timeout=12.0, step=0.25):
    end = time.time() + timeout
    while time.time() < end:
        if pred():
            return True
        time.sleep(step)
    return pred()


def state():
    return {"pid": pid(), "service": service_running(),
            "overlay": overlay_attached()}


def start_pet():
    broadcast("com.dshpet.action.START")
    return wait_for(lambda: service_running() and overlay_attached())


results = {}

# ---------------------------------------------------------------- scenario 1
# A deliberate 退出 must leave nothing behind.
sh("shell", "am", "force-stop", PKG)
time.sleep(1.5)
started = start_pet()
logcat_clear = sh("logcat", "-c")
before = state()
menu("quit")
time.sleep(3)
after = state()
results["1_quit"] = {
    "started_ok": started, "before": before, "after": after,
    "logs": [l.strip() for l in logs().splitlines() if "user quit" in l][:4],
    "ok": started and before["service"] and before["overlay"]
    and not after["service"] and not after["overlay"],
}

# ---------------------------------------------------------------- scenario 2
# A stray command must NOT resurrect a quit pet.
sh("logcat", "-c")
menu("chat")
time.sleep(2.5)
results["2_command_after_quit"] = {
    **state(),
    "logs": [l.strip() for l in logs().splitlines() if "not starting" in l][:3],
    "ok": not service_running() and not overlay_attached(),
}

# ---------------------------------------------------------------- scenario 3
# An explicit start DOES bring it back and clears the flag.
sh("logcat", "-c")
ok3 = start_pet()
results["3_explicit_start"] = {
    **state(),
    "logs": [l.strip() for l in logs().splitlines()
             if "explicit start clears" in l or "pet overlay attached" in l][:4],
    "ok": ok3,
}

# ---------------------------------------------------------------- scenario 4
# A real process death (reclaim / crash) must STILL recover — this is the
# capability the brief forbids trading away for a clean quit.
# `am crash` is the honest trigger: ActivityManager treats it as an app crash
# and applies START_STICKY. force-stop would not (it marks the app stopped),
# and `run-as kill` cannot signal the app (kill: unknown pid).
# The error dialog must be suppressed or it covers the overlay window and the
# screenshot-based checks see nothing.
sh("shell", "settings", "put", "global", "hide_error_dialogs", "1")
if not service_running():
    start_pet()
sh("logcat", "-c")
old = pid()
sh("shell", "am", "crash", PKG)
recovered = wait_for(
    lambda: pid() not in ("", old) and overlay_attached(), 30, step=0.5)
results["4_crash_recovery"] = {
    "pid_before": old, "pid_after": pid(),
    **{k: v for k, v in state().items() if k != "pid"},
    "logs": [l.strip() for l in logs().splitlines()
             if "Scheduling restart" in l or "pet overlay attached" in l][:6],
    "ok": bool(old) and recovered,
}

# ---------------------------------------------------------------- scenario 5
# BOOT_COMPLETED after a quit must not start it.
if not service_running():
    start_pet()
sh("logcat", "-c")
menu("quit")
time.sleep(2.5)
broadcast("android.intent.action.BOOT_COMPLETED")
time.sleep(3)
results["5_boot_after_quit"] = {
    **state(),
    "logs": [l.strip() for l in logs().splitlines()
             if "not autostarting" in l or "not starting" in l][:3],
    "ok": not service_running(),
}

print(json.dumps(results, indent=2, ensure_ascii=False))
with open("quit_test.json", "w", encoding="utf-8") as f:
    json.dump(results, f, indent=2, ensure_ascii=False)
failed = [k for k, v in results.items() if not v.get("ok")]
print("FAILED:", failed if failed else "none")
