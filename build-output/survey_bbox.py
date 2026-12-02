import os, sys, json
from PIL import Image
from multiprocessing import Pool

SRC = os.path.expandvars(r'%APPDATA%\dsh-pet-standalone-webm-chat\characters\shenshen\2.0.0-base-640x360\anim')

def clip_bbox(args):
    cat, name = args
    d = os.path.join(SRC, cat, name)
    files = sorted(f for f in os.listdir(d) if f.endswith('.webp'))
    x0 = y0 = 10 ** 6
    x1 = y1 = -1
    for f in files:
        im = Image.open(os.path.join(d, f))
        b = im.split()[-1].getbbox()
        if b is None:
            continue
        x0 = min(x0, b[0]); y0 = min(y0, b[1]); x1 = max(x1, b[2]); y1 = max(y1, b[3])
    return (cat, name, len(files), x0, y0, x1, y1)

def main():
    jobs = []
    for cat in sorted(os.listdir(SRC)):
        cd = os.path.join(SRC, cat)
        if not os.path.isdir(cd):
            continue
        for name in sorted(os.listdir(cd)):
            if os.path.isdir(os.path.join(cd, name)):
                jobs.append((cat, name))
    print('clips', len(jobs), flush=True)
    with Pool(16) as p:
        res = p.map(clip_bbox, jobs, chunksize=1)
    gx0 = min(r[3] for r in res); gy0 = min(r[4] for r in res)
    gx1 = max(r[5] for r in res); gy1 = max(r[6] for r in res)
    out = {'clips': [{'cat': r[0], 'name': r[1], 'frames': r[2],
                      'bbox': [r[3], r[4], r[5], r[6]]} for r in res],
           'global_bbox': [gx0, gy0, gx1, gy1]}
    p2 = r'D:\dsh-pet\android-port\build-output\anim_bbox.json'
    json.dump(out, open(p2, 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
    print('global bbox', gx0, gy0, gx1, gy1, 'size', gx1 - gx0, gy1 - gy0)
    over = [r for r in res if r[3] < 117 or r[4] < 14 or r[5] > 472 or r[6] > 341]
    print('clips outside current crop (117,14,472,341):', len(over))
    for r in over[:20]:
        print('  ', r[0], r[1], r[3:7])

if __name__ == '__main__':
    main()
