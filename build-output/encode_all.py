"""Encode all 106 desktop animation clips into Android assets.

Design (mirrors the desktop renderer instead of a single global crop):
  * virtual canvas 512x288 = 640x360 * SCALE 0.8
  * every clip is cropped to its OWN alpha bbox (union over its 241 frames)
  * the crop offset is recorded, so the renderer can draw each clip back at the
    exact place it occupies on the desktop canvas -> no geometry drift, and no
    clip gets clipped away (75 of 106 exceed the old fixed crop).
"""
import os, sys, json, io, time
from PIL import Image
from multiprocessing import Pool

SCALE = 0.8
SRC = os.path.expandvars(r'%APPDATA%\dsh-pet-standalone-webm-chat\characters\shenshen\2.0.0-base-640x360\anim')
DST = r'D:\dsh-pet\android-port\app\src\main\assets\anim'
QUALITY = 80
METHOD = 4
ALPHA_Q = 100
CANVAS = (640, 360)

# desktop category -> android category name (identical; kept explicit for the audit)
def clip_list():
    out = []
    for cat in sorted(os.listdir(SRC)):
        cd = os.path.join(SRC, cat)
        if not os.path.isdir(cd):
            continue
        for name in sorted(os.listdir(cd)):
            p = os.path.join(cd, name)
            if os.path.isdir(p):
                out.append((cat, name, p))
    return out


def encode_one(job):
    cat, name, path, x0, y0, x1, y1 = job
    files = sorted(f for f in os.listdir(path) if f.endswith('.webp'))
    w = max(1, int(round((x1 - x0) * SCALE)))
    h = max(1, int(round((y1 - y0) * SCALE)))
    dx = int(round(x0 * SCALE))
    dy = int(round(y0 * SCALE))
    outdir = os.path.join(DST, cat, name)
    os.makedirs(outdir, exist_ok=True)
    total = 0
    for i, f in enumerate(files):
        im = Image.open(os.path.join(path, f)).convert('RGBA')
        im = im.crop((x0, y0, x1, y1)).resize((w, h), Image.LANCZOS)
        buf = io.BytesIO()
        im.save(buf, 'WEBP', quality=QUALITY, method=METHOD, alpha_quality=ALPHA_Q)
        data = buf.getvalue()
        total += len(data)
        with open(os.path.join(outdir, 'f_%04d.webp' % (i + 1)), 'wb') as fh:
            fh.write(data)
    return {'category': cat, 'name': name, 'frames': len(files),
            'x': dx, 'y': dy, 'w': w, 'h': h,
            'src_bbox': [x0, y0, x1, y1], 'bytes': total}


def main():
    clips = clip_list()
    bb = json.load(open(r'D:\dsh-pet\android-port\build-output\anim_bbox.json', encoding='utf-8'))
    bmap = {(c['cat'], c['name']): c for c in bb['clips']}
    jobs = []
    for cat, name, path in clips:
        c = bmap[(cat, name)]
        b = c['bbox']
        jobs.append((cat, name, path, b[0], b[1], b[2], b[3]))
    print('clips to encode:', len(jobs), flush=True)
    t0 = time.time()
    os.makedirs(DST, exist_ok=True)
    results = []
    with Pool(12) as p:
        for i, r in enumerate(p.imap_unordered(encode_one, jobs, chunksize=1)):
            results.append(r)
            if (i + 1) % 5 == 0:
                print('  %d/%d  %.0fs' % (i + 1, len(jobs), time.time() - t0), flush=True)
    results.sort(key=lambda r: (r['category'], r['name']))
    total_frames = sum(r['frames'] for r in results)
    total_bytes = sum(r['bytes'] for r in results)
    meta = {'scale': SCALE, 'canvas': list(CANVAS),
            'frameCanvas': [int(CANVAS[0] * SCALE), int(CANVAS[1] * SCALE)],
            'quality': QUALITY, 'clips': results}
    json.dump(meta, open(r'D:\dsh-pet\android-port\build-output\anim_pack.json', 'w', encoding='utf-8'),
              ensure_ascii=False, indent=1)
    print('DONE %d clips, %d frames, %.1f MB in %.0fs' %
          (len(results), total_frames, total_bytes / 1048576, time.time() - t0))


if __name__ == '__main__':
    main()
