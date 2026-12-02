import io, sys, re
sys.stdout.reconfigure(encoding='utf-8')

OLD = r'D:\dsh-pet\android-port\build-output\dex_escaped.txt'
NEWTXT = r'D:\dsh-pet\android-port\build-output\dex_escaped_new.txt'

# which OLD lines contain the whale greeting fragment / the emoji
for line in io.open(OLD, encoding='utf-8'):
    s = line.rstrip('\n')
    if '肥鱼图鉴' in s:
        print('OLD:', repr(s))
    if 'ud83d' in s.lower() and 'udc0b' in s.lower():
        print('OLD-EMOJI-LINE:', repr(s))
