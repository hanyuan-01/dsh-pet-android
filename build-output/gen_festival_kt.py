import json

d = json.load(open(r'app\src\main\assets\data\festival_data.json', encoding='utf-8'))
lines = []
for f in d['festivals']:
    cats = ', '.join('"%s"' % c for c in f['categories'])
    lines.append('        F("%s", "%s", setOf(%s), "%s", %d, %d, %d, %d, "%s", %d, %d),' % (
        f['id'], f['name'], cats, f['kind'],
        f['month'], f['day'], f['lunar_month'], f['lunar_day'], f['term'], f['weekday'], f['nth']))
open(r'build-output\festivals_kt.txt', 'w', encoding='utf-8').write('\n'.join(lines))
print(len(lines))
print('\n'.join(lines[:4]))
print('...')
print('\n'.join(lines[-3:]))
print('categories', d['categories'], 'kinds', d['kinds'])
print('cn keys', sorted(d['quotes_cn'].keys()))
