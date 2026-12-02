import marshal, io, dis

path = r'D:\dsh-pet\_extract\pyc3\pet.edge_probe.pyc'
c = marshal.loads(open(path, 'rb').read()[16:])
names = {'cancel', '_cancel_reentry', 'on_release', 'on_drag_started', '_begin_return',
         'pause', 'resume', 'set_enabled', 'on_throw_settled', '_apply_pose'}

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
open(r'D:\dsh-pet\android-port\build-output\dis_edge3.txt', 'w', encoding='utf-8').write(buf.getvalue())
print('ok')
