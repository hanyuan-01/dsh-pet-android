import marshal, types, dis, io, sys

p = r'D:\dsh-pet\_extract\pyc3\pet.festival.service.pyc'
data = open(p, 'rb').read()
c = marshal.loads(data[16:])
want = {'remind_now', '_on_tick', '_catch_up', '_speak', '_bubble', 'apply_config',
        'start', 'stop', 'is_running', 'should_speak_at', '_roll_day'}
out = io.StringIO()
def walk(c):
    for k in c.co_consts:
        if isinstance(k, types.CodeType):
            if k.co_name in want:
                buf = io.StringIO()
                dis.dis(k, file=buf)
                out.write('=' * 60 + '\n' + k.co_name + '\n' + buf.getvalue() + '\n')
            walk(k)
walk(c)
open(r'D:\dsh-pet\android-port\build-output\festival_service_dis.txt', 'w', encoding='utf-8').write(out.getvalue())
print('chars', len(out.getvalue()))
