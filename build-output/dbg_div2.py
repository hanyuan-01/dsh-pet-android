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
TIERS = ['上上', '上', '中平', '下']
TWO64 = 1 << 64


def splitmix64(seed):
    x = (seed + 0x9E3779B97F4A7C15) & MASK
    x = ((x ^ (x >> 30)) * 0xBF58476D1CE4E5B9) & MASK
    x = ((x ^ (x >> 27)) * 0x94D049BB133111EB) & MASK
    return x ^ (x >> 31)


def signed(v):
    v &= MASK
    return v - TWO64 if v >> 63 else v


day = datetime.date(2026, 1, 1)
ordinal = (day - datetime.date(1970, 1, 1)).days + 719163
print('desktop toordinal', day.toordinal(), 'mine', ordinal)
print('seed desktop', D._seed_for(day))
print('seed mine   ', signed(splitmix64((ordinal * 2685821657736338717) & MASK)))
print('seed mine2  ', signed(splitmix64(ordinal * 2685821657736338717)))
