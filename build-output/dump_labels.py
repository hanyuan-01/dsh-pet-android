# -*- coding: utf-8 -*-
"""Build id -> label pairs from the registry pyc string sequence."""
import io
import re

s = io.open(r'D:\dsh-pet\android-port\build-output\registry_strings.txt', encoding='utf-8').read().splitlines()

pairs = []
for i in range(len(s) - 1):
    a, b = s[i], s[i + 1]
    if re.fullmatch(r"[a-z][a-z0-9_]{2,}", a) and any('\u4e00' <= c <= '\u9fff' for c in b) and len(b) < 40:
        pairs.append((a, b))

out = r'D:\dsh-pet\android-port\build-output\desktop_labels.txt'
io.open(out, 'w', encoding='utf-8').write("\n".join("%s\t%s" % p for p in pairs))
print(len(pairs))
