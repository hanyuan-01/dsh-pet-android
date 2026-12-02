import re, sys
p = r'app\src\main\java\com\dshpet\core\PetConfig.kt'
t = open(p, encoding='utf-8').read()
print('--- properties ---')
for m in re.finditer(r'^\s*var\s+(\w+)', t, re.M):
    print(m.group(1))
print('--- val ---')
for m in re.finditer(r'^\s*val\s+(\w+)', t, re.M):
    print(m.group(1))
print('--- keys ---')
for m in re.finditer(r'K_[A-Z0-9_]+\s*=\s*"([^"]+)"', t):
    print(m.group(1))
print('--- methods ---')
for m in re.finditer(r'^\s*fun\s+(\w+)', t, re.M):
    print(m.group(1))
