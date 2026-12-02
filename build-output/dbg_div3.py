"""Print the desktop internals for one divergence so the exact step can be found."""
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

MASK = (1 << 64) - 1
TWO64 = 1 << 64
TIERS = ['上上', '上', '中平', '下']


def splitmix64(seed):
    x = (seed + 0x9E3779B97F4A7C15) & MASK
    x = ((x ^ (x >> 30)) * 0xBF58476D1CE4E5B9) & MASK
    x = ((x ^ (x >> 27)) * 0x94D049BB133111EB) & MASK
    return x ^ (x >> 31)


def signed(v):
    v &= MASK
    return v - TWO64 if v >> 63 else v


day = datetime.date(2026, 1, 1)
seed = D._seed_for(day)
print('seed', seed)

remaining = list(D.QUOTES)
tier = D._tier_for(seed, frozenset(q.tier for q in remaining))
print('tier', tier, 'idx', TIERS.index(tier))

cands = [q for q in remaining if q.tier == tier]
v = D._splitmix64(seed ^ TIERS.index(tier))
print('splitmix(seed^idx) =', v, 'len', len(cands), 'mod', v % len(cands),
      '-> id', cands[v % len(cands)].id)
print('desktop picked', D._pick_in_tier(tier, seed, remaining).id)

# my mirror
mv = signed(splitmix64(signed(seed ^ TIERS.index(tier))))
print('mirror splitmix', mv, 'mod', mv % len(cands), '-> id', cands[mv % len(cands)].id)
print('cand ids', [c.id for c in cands])
