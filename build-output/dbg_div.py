import datetime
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

day = datetime.date(2026, 1, 1)
seed = D._seed_for(day)
print('desktop seed', seed)
remaining = list(D.QUOTES)
tiers = frozenset(q.tier for q in remaining)
tier = D._tier_for(seed, tiers)
print('tier', tier)
picked = D._pick_in_tier(tier, seed, remaining)
print('picked', picked.id, picked.title)

print('splitmix(seed)', D._splitmix64(seed))
print('index', D.TIERS.index(tier))
print('xor', seed ^ D.TIERS.index(tier))
print('splitmix(xor)', D._splitmix64(seed ^ D.TIERS.index(tier)))
print('mod len remaining', D._splitmix64(seed ^ D.TIERS.index(tier)) % len(remaining))

cands = [q for q in remaining if q.tier == tier]
print('cands', len(cands), 'first id', cands[0].id)
print('mod len cands', D._splitmix64(seed ^ D.TIERS.index(tier)) % len(cands))
print('-> id', cands[D._splitmix64(seed ^ D.TIERS.index(tier)) % len(cands)].id)
