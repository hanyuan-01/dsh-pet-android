"""Read-only host-side full-frame WebP decoder check for the shipped manifest."""
import argparse
import json
import pathlib
import sys
import time

from PIL import Image


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--assets-root", required=True, type=pathlib.Path)
    args = parser.parse_args()
    assets = args.assets_root.resolve()
    manifest = json.loads((assets / "clips.json").read_text(encoding="utf-8"))
    total = 0
    failures: list[tuple[str, int, str]] = []
    started = time.monotonic()

    for clip in manifest["clips"]:
        decoded = 0
        for frame in range(1, int(clip["frames"]) + 1):
            path = assets / "anim" / clip["id"] / f"f_{frame:04d}.webp"
            try:
                with Image.open(path) as image:
                    image.load()
                    if image.format != "WEBP" or image.width <= 0 or image.height <= 0:
                        raise ValueError(f"unexpected {image.format} {image.size}")
                decoded += 1
                total += 1
            except Exception as exc:  # collect every failure for one useful report
                failures.append((clip["id"], frame, str(exc)))
        print(f"{clip['category']}: {decoded}/{clip['frames']} frames decoded", flush=True)

    print(
        f"DECODE_RESULT clips={len(manifest['clips'])} frames={total} "
        f"failures={len(failures)} seconds={time.monotonic() - started:.1f}"
    )
    for clip_id, frame, error in failures[:30]:
        print(f"ERROR {clip_id} frame={frame}: {error}")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
