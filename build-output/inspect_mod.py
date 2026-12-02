import marshal, sys, dis, io, json, os

BASE = r'D:\dsh-pet\_extract\pyc3'

def load(name):
    p = os.path.join(BASE, name + '.pyc')
    data = open(p, 'rb').read()
    return marshal.loads(data[16:])

def walk(code, depth=0, out=None):
    if out is None:
        out = []
    out.append((depth, code.co_name, [(c.co_name, c) for c in code.co_consts if hasattr(c, 'co_name')]))
    for c in code.co_consts:
        if hasattr(c, 'co_name'):
            walk(c, depth + 1, out)
    return out

def consts(code, prefix='', out=None, depth=0):
    if out is None:
        out = []
    for c in code.co_consts:
        if isinstance(c, str) and len(c) < 200:
            out.append((prefix + code.co_name, c))
        elif isinstance(c, tuple):
            for x in c:
                if isinstance(x, str) and len(x) < 200:
                    out.append((prefix + code.co_name, x))
    for c in code.co_consts:
        if hasattr(c, 'co_name'):
            consts(c, prefix, out, depth + 1)
    return out

if __name__ == '__main__':
    mod = sys.argv[1]
    code = load(mod)
    funcs = walk(code)
    print('MODULE', mod, 'funcs:', len(funcs))
    for d, n, _ in funcs:
        print('  ' * d + n)
