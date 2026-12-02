"""Dump the authoritative 48-quote book by EXECUTING the desktop module.

Parsing co_consts cannot work reliably: the marshal constant pool dedupes
identical strings and BUILD_TUPLE may reference them out of order, so a linear
scan can silently reorder the book. Executing the real module and reading
QUOTES is the only faithful source.
"""
import json
import os
import marshal
import sys
import types

EXTRACT = r'D:\dsh-pet\_extract'


def load_pyc(path, name, package=None):
    code = marshal.loads(open(path, 'rb').read()[16:])
    mod = types.ModuleType(name)
    mod.__file__ = path
    mod.__package__ = package if package is not None else name
    mod.__path__ = []
    sys.modules[name] = mod
    exec(code, mod.__dict__)
    return mod


pkg = types.ModuleType('dshdiv')
pkg.__file__ = '<dshdiv>'
pkg.__path__ = []
sys.modules['dshdiv'] = pkg
load_pyc(EXTRACT + r'\pyc3\pet.divination.quotes.pyc', 'dshdiv.quotes', 'dshdiv')
D = load_pyc(EXTRACT + r'\pyc3\pet.divination.pyc', 'dshdiv', 'dshdiv')

out = []
for q in D.QUOTES:
    out.append({
        'id': int(q.id),
        'tier': q.tier,
        'title': q.title,
        'verses': list(q.verses),
        'reading': q.reading,
    })

dst = r'D:\dsh-pet\android-port\app\src\main\assets\data\divination_quotes.json'
os.makedirs(os.path.dirname(dst), exist_ok=True)
with open(dst, 'w', encoding='utf-8') as f:
    json.dump(out, f, ensure_ascii=False, indent=0)

from collections import Counter
print('quotes', len(out))
print('tiers', Counter(q['tier'] for q in out))
print('ids contiguous', [q['id'] for q in out] == list(range(1, len(out) + 1)))
print('first', out[0]['id'], out[0]['tier'], out[0]['title'])
print('written', dst, os.path.getsize(dst), 'bytes')
