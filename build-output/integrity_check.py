import io, os, re, sys, json
sys.stdout.reconfigure(encoding='utf-8')

ROOT = r'D:\dsh-pet\android-port\app\src\main\java'
OUT = r'D:\dsh-pet\android-port\build-output\integrity_report.txt'

rows = []
for dirpath, dirnames, filenames in os.walk(ROOT):
    for fn in sorted(filenames):
        if not fn.endswith('.kt'):
            continue
        p = os.path.join(dirpath, fn)
        raw = open(p, 'rb').read()
        problems = []

        if len(raw) == 0:
            problems.append('EMPTY_FILE')
        try:
            txt = raw.decode('utf-8')
        except UnicodeDecodeError as e:
            problems.append('INVALID_UTF8 @%d' % e.start)
            txt = raw.decode('utf-8', 'surrogateescape')

        if '\ufffd' in txt:
            problems.append('HAS_UFFFD x%d' % txt.count('\ufffd'))
        if '\x01' in txt:
            problems.append('HAS_MARKER')

        # brace / paren balance ignoring strings and comments
        i = 0
        n = len(txt)
        depth_c = 0
        depth_p = 0
        min_c = 0
        while i < n:
            c = txt[i]
            if c == '/' and i + 1 < n and txt[i + 1] == '/':
                j = txt.find('\n', i)
                i = n if j < 0 else j
                continue
            if c == '/' and i + 1 < n and txt[i + 1] == '*':
                j = txt.find('*/', i + 2)
                i = n if j < 0 else j + 2
                continue
            if c == '"':
                if txt[i:i + 3] == '"""':
                    j = txt.find('"""', i + 3)
                    i = n if j < 0 else j + 3
                    continue
                i += 1
                while i < n:
                    if txt[i] == '\\':
                        i += 2
                        continue
                    if txt[i] == '"':
                        i += 1
                        break
                    i += 1
                continue
            if c == '{':
                depth_c += 1
            elif c == '}':
                depth_c -= 1
                min_c = min(min_c, depth_c)
            elif c == '(':
                depth_p += 1
            elif c == ')':
                depth_p -= 1
            i += 1

        if depth_c != 0:
            problems.append('BRACE_UNBALANCED %+d' % depth_c)
        if min_c < 0:
            problems.append('BRACE_NEGATIVE')
        if depth_p != 0:
            problems.append('PAREN_UNBALANCED %+d' % depth_p)

        # last non-empty line should not look like a cut-off statement
        lines = txt.splitlines()
        tail = ''
        for ln in reversed(lines):
            if ln.strip():
                tail = ln.rstrip()
                break
        if tail and not (tail.endswith('}') or tail.endswith('*/') or tail.endswith(')')):
            problems.append('TAIL_SUSPECT: ' + tail[-40:])

        rel = os.path.relpath(p, ROOT).replace('\\', '/')
        rows.append((rel, len(raw), len(lines), problems))

bad = [r for r in rows if r[3]]
with io.open(OUT, 'w', encoding='utf-8') as f:
    f.write('files: %d\n' % len(rows))
    f.write('clean: %d  problems: %d\n\n' % (len(rows) - len(bad), len(bad)))
    for rel, size, nl, probs in rows:
        flag = 'OK  ' if not probs else 'BAD '
        f.write('%s %-52s %8d B %5d lines  %s\n' % (flag, rel, size, nl, '; '.join(probs)))

print('files', len(rows), 'bad', len(bad))
for r in bad:
    print('BAD', r[0], r[3])
