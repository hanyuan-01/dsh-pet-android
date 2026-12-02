import re, sys

SRC = r'D:\dsh-pet\android-port\app\src\main\java\com\dshpet\service\PetService.kt'
DEX = r'D:\dsh-pet\android-port\build-output\dex_strings.txt'
sys.stdout.reconfigure(encoding='utf-8')

strings = [s for s in open(DEX, encoding='utf-8').read().split('\n') if s]
raw = open(SRC, 'rb').read()
txt = raw.decode('utf-8', 'surrogateescape')
lines = txt.split('\n')


def is_bad(ch):
    return 0xDC80 <= ord(ch) <= 0xDCFF


def clean(line):
    return ''.join('\uFFFD' if is_bad(c) else c for c in line)


BROKEN = '\uFFFD'
fixed_runs = 0
unresolved = []

for idx, line in enumerate(lines):
    if not any(is_bad(c) for c in line):
        continue
    shown = clean(line)
    out = []
    i = 0
    n = len(shown)
    while i < n:
        if shown[i] != BROKEN:
            out.append(shown[i])
            i += 1
            continue
        j = i
        while j < n and (shown[j] == BROKEN or shown[j] == '?'):
            j += 1
        run = shown[i:j]
        before = ''.join(out)[-10:]
        after = shown[j:j + 10]
        # search dex strings for  before + X + after
        best = None
        for length in range(1, 6):
            pat = re.escape(before) + '(.{%d})' % length + re.escape(after)
            rx = re.compile(pat)
            for cand in strings:
                m = rx.search(cand)
                if m:
                    best = m.group(1)
                    break
            if best:
                break
        if best is None and after == '':
            # end-of-line damage: match prefix only
            for length in range(1, 6):
                rx = re.compile(re.escape(before) + '(.{%d})$' % length)
                for cand in strings:
                    m = rx.search(cand)
                    if m:
                        best = m.group(1)
                        break
                if best:
                    break
        if best is None:
            unresolved.append((idx, run, before, after, shown))
            out.append('\u2400')  # placeholder marker kept for manual fix
        else:
            out.append(best)
            fixed_runs += 1
        i = j
    lines[idx] = ''.join(out)

print('fixed runs', fixed_runs, 'unresolved', len(unresolved))
for idx, run, before, after, shown in unresolved:
    print('UNRES', idx + 1, 'run=%r before=%r after=%r' % (run, before, after))

out = '\n'.join(lines)
sys.stdout.reconfigure(encoding='utf-8')
open(r'D:\dsh-pet\android-port\build-output\PetService.repaired.kt', 'w', encoding='utf-8', newline='\n').write(out)
print('wrote repaired file')
print('markers left:', out.count('\u2400'))
