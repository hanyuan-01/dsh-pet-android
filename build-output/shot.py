"""Capture a clean PNG from the emulator without PowerShell text redirection.

Usage: python shot.py <out.png>
"""
import subprocess
import sys

ADB = r"D:\dsh-pet\_toolchain\android-sdk\platform-tools\adb.exe"


def main() -> int:
    out = sys.argv[1] if len(sys.argv) > 1 else "shot.png"
    r = subprocess.run(
        [ADB, "exec-out", "screencap", "-p"], capture_output=True, check=False
    )
    if r.returncode != 0:
        print("adb failed:", r.stderr.decode("utf-8", "replace")[:400])
        return 1
    data = r.stdout
    if not data.startswith(b"\x89PNG"):
        print("not a png, header:", data[:16])
        return 2
    with open(out, "wb") as f:
        f.write(data)
    print("wrote", out, len(data), "bytes")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
