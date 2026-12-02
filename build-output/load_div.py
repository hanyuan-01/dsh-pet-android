import datetime
import marshal
import sys
import types

EXTRACT = r'D:\dsh-pet\_extract'


def load_pyc(path, name, package):
    code = marshal.loads(open(path, 'rb').read()[16:])
    mod = types.ModuleType(name)
    mod.__file__ = path
    mod.__package__ = package
    sys.modules[name] = mod
    exec(code, mod.__dict__)
    return mod


# pet.divination.quotes first, then pet.divination which imports from it
q = load_pyc(EXTRACT + r'\pyc3\pet.divination.quotes.pyc', 'pet_divquotes_shim', 'pet_divquotes_shim')
# the real module does `from .quotes import ...`
import builtins
qname = 'pet'
pet_mod = types.ModuleType('pet')
pet_mod.__path__ = []
sys.modules['pet'] = pet_mod
q = load_pyc(EXTRACT + r'\pyc3\pet.divination.quotes.pyc', 'dshpet_div_quotes', 'dshpet_div_quotes')
dpkg = types.ModuleType('dshdiv')
dpkg.__path__ = []
sys.modules['dshdiv'] = dpkg
sys.modules['dshdiv.quotes'] = q
D = load_pyc(EXTRACT + r'\pyc3\pet.divination.pyc', 'dshdiv', 'dshdiv')
sys.modules['dshdiv'].QUOTES  # noqa

print('module ok', len(D.QUOTES), 'quotes')
