"""Verify the Kotlin port of pet/divination against the real desktop module.

The mirror below reproduces the KOTLIN code exactly, including its signed/unsigned
handling, so a mismatch here means the Kotlin transcription is wrong.
"""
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
TIER_WEIGHTS = {'上上': 4, '上': 18, '中平': 56, '下': 22}
EPOCH_ORDINAL = 719163
SEED_SALT = 2685821657736338717


def splitmix64(seed):
    """Kotlin Long arithmetic: the result is the same bit pattern."""
    x = (seed + 0x9E3779B97F4A7C15) & MASK
    x = ((x ^ (x >> 30)) * 0xBF58476D1CE4E5B9) & MASK
    x = ((x ^ (x >> 27)) * 0x94D049BB133111EB) & MASK
    return x ^ (x >> 31)


def as_long(v):
    """Reinterpret unsigned bits as a Kotlin Long."""
    v &= MASK
    return v - TWO64 if v >> 63 else v


def seed_for(day):
    ordinal = (day - datetime.date(1970, 1, 1)).days + EPOCH_ORDINAL
    return as_long(splitmix64((ordinal * SEED_SALT) & MASK))


def tier_for(seed_bits, available):
    tiers = TIERS if not available else ([t for t in TIERS if t in available] or TIERS)
    total = sum(TIER_WEIGHTS[t] for t in tiers)
    point = ((seed_bits & MASK) >> 11) % total          # Kotlin: (seed ushr 11) % total
    acc = 0
    for t in tiers:
        acc += TIER_WEIGHTS[t]
        if point < acc:
            return t
    return tiers[-1]


def pick_in_tier(tier, seed_bits, pool):
    cands = [q for q in pool if q.tier == tier] or pool
    v = splitmix64(as_long(seed_bits ^ TIERS.index(tier)))
    slot = (v & MASK) % len(cands)                      # Kotlin: Long.remainderUnsigned
    return cands[slot]


def draw_for_day(day, drawn_ids=()):
    drawn = set(drawn_ids)
    remaining = [q for q in D.QUOTES if q.id not in drawn] or list(D.QUOTES)
    seed = seed_for(day)
    tier = tier_for(seed, {q.tier for q in remaining})
    return pick_in_tier(tier, seed, remaining)


start = datetime.date(2026, 1, 1)
bad = 0
checked = 0
for i in range(0, 1200, 1):
    day = start + datetime.timedelta(days=i)
    for drawn in ([], list(range(1, 20)), list(range(1, 41)), list(range(1, 48))):
        a = D.draw_for_day(day, drawn)
        b = draw_for_day(day, drawn)
        checked += 1
        if a.id != b.id:
            bad += 1
            if bad <= 6:
                print('MISMATCH', day, 'drawn', len(drawn), 'desktop', a.id, a.tier,
                      '| port', b.id, b.tier)

print('checked', checked, 'mismatches', bad)

drawn = []
day = start
for step in range(48):
    q = D.draw_for_day(day, drawn)
    drawn.append(q.id)
    day += datetime.timedelta(days=1)
print('round covers all 48:', sorted(drawn) == list(range(1, 49)))

# Same-day determinism across two independent calls
d = datetime.date(2026, 12, 1)
print('same day twice:', D.draw_for_day(d, []).id == D.draw_for_day(d, []).id)
