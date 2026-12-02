import marshal, io, dis

path = r'D:\dsh-pet\_extract\pyc3\pet.edge_probe.pyc'
c = marshal.loads(open(path, 'rb').read()[16:])
names = {'_on_timer', '_maybe_enter', 'on_clicked'}

buf = io.StringIO()


def walk(co):
    for k in co.co_consts:
        if hasattr(k, 'co_code'):
            if k.co_name in names:
                buf.write('#### %s\n' % k.co_name)
                dis.dis(k, file=buf)
                buf.write('\n')
            walk(k)


walk(c)
t = buf.getvalue()
open(r'D:\dsh-pet\android-port\build-output\dis_edge_timer.txt', 'w', encoding='utf-8').write(t)
print(len(t.splitlines()), 'lines')
