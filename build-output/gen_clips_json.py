"""Build the Android clips.json for the 106-clip pack.

Coordinates are kept in DESKTOP CANVAS SPACE (640x360). The encoder stored each
clip cropped to its own alpha bbox and scaled by 0.8, so the renderer needs
(x0,y0) to put the frame back where it belongs on the canvas.
"""
import json, os

PACK = json.load(open(r'D:\dsh-pet\android-port\build-output\anim_pack.json', encoding='utf-8'))
MASTER = os.path.expandvars(r'%APPDATA%\dsh-pet-standalone-webm-chat\characters\shenshen\2.0.0-base-640x360\character.json')
master = json.load(open(MASTER, encoding='utf-8'))

bykey = {(c['category'], c['name']): c for c in PACK['clips']}

# desktop category -> android category (events collapse into acts at runtime but
# keep their own name so the balance-tier chain can address them)
out = []
missing = []
for c in master['clips']:
    key = (c['category'], c['name'])
    p = bykey.get(key)
    if p is None:
        missing.append(key)
        continue
    x0, y0, x1, y1 = p['src_bbox']
    out.append({
        'id': '%s/%s' % (c['category'], c['name']),
        'name': c['name'],
        'category': c['category'],
        'frames': c['frames'],
        'x': x0, 'y': y0, 'w': x1 - x0, 'h': y1 - y0,
    })

assert not missing, ('missing encodes: %s' % missing)

text = os.path.expandvars(r'%APPDATA%\dsh-pet-standalone-webm-chat\characters\shenshen\2.0.0-base-640x360\text_clips.json')
no_mirror = json.load(open(text, encoding='utf-8'))['no_mirror']
for c in out:
    c['noMirror'] = c['name'] in no_mirror

strides = os.path.expandvars(r'%APPDATA%\dsh-pet-standalone-webm-chat\characters\shenshen\2.0.0-base-640x360\move_strides.json')
ms = json.load(open(strides, encoding='utf-8'))
curves = {}
for name, d in ms.items():
    if not isinstance(d, dict):
        continue
    curves[name] = {'stride': d.get('stride'), 'curve': d.get('curve')}

doc = {
    'canvas': {'srcW': 640, 'srcH': 360, 'scale': PACK['scale']},
    'fps': 24,
    'anchor': [320.0, 330.0],
    'bodyBox': [212, 60, 428, 330],
    'headBox': [185, 60, 436, 195],
    'clips': out,
    'moveCurves': curves,
}
p = r'D:\dsh-pet\android-port\app\src\main\assets\clips.json'
json.dump(doc, open(p, 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
cats = {}
for c in out:
    cats[c['category']] = cats.get(c['category'], 0) + 1
print('wrote', p, len(out), 'clips', cats)
print('frames', sum(c['frames'] for c in out))
print('noMirror', [c['name'] for c in out if c['noMirror']])
print('curves', list(curves))
