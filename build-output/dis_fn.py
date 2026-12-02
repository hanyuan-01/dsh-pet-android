import marshal, sys, dis, io, os

BASE = r'D:\dsh-pet\_extract\pyc3'

def load(name):
    p = os.path.join(BASE, name + '.pyc')
    data = open(p, 'rb').read()
    return marshal.loads(data[16:])

def find(code, name, path=''):
    if code.co_name == name:
        return code
    for c in code.co_consts:
        if hasattr(c, 'co_name'):
            r = find(c, name, path + code.co_name + '.')
            if r is not None:
                return r
    return None

if __name__ == '__main__':
    mod = sys.argv[1]
    fn = sys.argv[2]
    code = load(mod)
    target = find(code, fn)
    if target is None:
        print('NOT FOUND', fn)
        sys.exit(1)
    buf = io.StringIO()
    dis.dis(target, file=buf, depth=6)
    s = buf.getvalue()
    limit = int(sys.argv[3]) if len(sys.argv) > 3 else 0
    if limit:
        print('\n'.join(s.splitlines()[:limit]))
    else:
        print(s)
