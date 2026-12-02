import marshal, io, dis

path = r'D:\dsh-pet\_extract\pyc3\pet.divination.pyc'
c = marshal.loads(open(path, 'rb').read()[16:])

# find TIER_WEIGHTS assignment by walking module-level dis
buf = io.StringIO()
dis.dis(c, file=buf)
t = buf.getvalue()
i = t.find('TIER_WEIGHTS')
print(t[max(0, i - 200): i + 900])
