import marshal, dis, io, sys

path = sys.argv[1]
names = set(sys.argv[2:])

c = marshal.loads(open(path, 'rb').read()[16:])
buf = io.StringIO()


def walk(co):
    for k in co.co_consts:
        if hasattr(k, 'co_code'):
            if not names or k.co_name in names:
                buf.write('#### %s\n' % k.co_name)
                dis.dis(k, file=buf)
                buf.write('\n')
            walk(k)


walk(c)
out = sys.argv[0].replace('dis_one.py', 'dis_out.txt')
print(buf.getvalue())
