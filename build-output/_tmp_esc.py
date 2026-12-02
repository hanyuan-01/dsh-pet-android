import sys, io, re, os
sys.stdout.reconfigure(encoding='utf-8')

DEX_RAW = r'D:\dsh-pet\android-port\build-output\dex_strings.txt'
BAD = r'D:\dsh-pet\android-port\build-output\PetService.broken.kt'
OUT_ESC = r'D:\dsh-pet\android-port\build-output\dex_escaped.txt'

CJK = re.compile(r'[\u3000-\u9fff\uff00-\uffef\u3001-\u303f]')


def esc(s):
    out = []
    for c in s:
        if c == '\\':
            out.append('\\\\')
        elif c == '\n':
            out.append('\\n')
        elif c == '\r':
            out.append('\\r')
        elif c == '\t':
            out.append('\\t')
        elif c == '"':
            out.append('\\"')
        else:
            out.append(c)
    return ''.join(out)


# rebuild escaped dex list from the raw dump (newlines inside strings were split across lines,
# so re-join: a dump line that does not start a new string continues the previous one)
raw = io.open(DEX_RAW, encoding='utf-8').read()

# The dump wrote one string per line but embedded newlines split them. We do not know the
# original split, so instead rebuild by joining continuation lines: any line whose predecessor
# ended mid-string cannot be detected reliably. Better: re-extract from the APK below.
print('raw bytes', len(raw))
