import io, sys
sys.stdout.reconfigure(encoding='utf-8')
p = r'D:\dsh-pet\android-port\build-output\dex_escaped.txt'
for line in io.open(p, encoding='utf-8'):
    s = line.rstrip('\n')
    if '一共' in s or '喷' in s:
        print(repr(s))
