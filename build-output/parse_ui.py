import re
import sys

raw = open(sys.argv[1], 'rb').read()
# uiautomator XML sometimes has a BOM
try:
    xml = raw.decode('utf-8-sig')
except Exception:
    xml = raw.decode('gbk', errors='replace')

for m in re.finditer(r'<node[^>]*?text="([^"]*)"[^>]*?bounds="(\[[^"]*\])"[^>]*?>', xml):
    t, b = m.group(1), m.group(2)
    if t.strip():
        print(f'{t}  {b}')