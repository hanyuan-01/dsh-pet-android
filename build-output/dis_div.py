import marshal, dis, io, sys

path = r'D:\dsh-pet\_extract\pyc3\pet.divination.pyc'
names = {'_splitmix64', '_seed_for', 'tier_probabilities', '_tier_for', '_pick_in_tier',
         'draw_for_day', 'bubble_lines', 'card_lines', 'speech_text', 'quote_by_id'}

c = marshal.loads(open(path, 'rb').read()[16:])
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
open(r'D:\dsh-pet\android-port\build-output\dis_divination.txt', 'w', encoding='utf-8').write(t)
print('lines', len(t.splitlines()))
