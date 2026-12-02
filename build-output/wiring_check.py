import io, re, sys
sys.stdout.reconfigure(encoding='utf-8')

ROOT = r'D:\dsh-pet\android-port\app\src\main\java\com\dshpet'
OUT = r'D:\dsh-pet\android-port\build-output\wiring_report.txt'

menu_src = io.open(ROOT + r'\ui\MenuModel.kt', encoding='utf-8').read()
# collect Item("id", ...) declarations
items = re.findall(r'Item\(\s*"([a-z0-9_:<>]+)"\s*,\s*"([^"]*)"', menu_src)
seps = re.findall(r'separator\("([a-z0-9\-]+)"\)', menu_src)

svc = io.open(ROOT + r'\service\PetService.kt', encoding='utf-8').read()
# ids explicitly named in string literals inside the when block / nested
handled = set(re.findall(r'"([a-z0-9_]+)"\s*->', svc))
handled |= set(re.findall(r'in\s+AppLauncher\.MUSIC_APPS\.keys', svc) and [])
music_apps = re.findall(r'"([a-z_]+)"\s+to\s+"([a-z0-9.]+)"', io.open(ROOT + r'\tools\AppLauncher.kt', encoding='utf-8').read())

live = []
for iid, label in items:
    live.append((iid, label))

lines = []
lines.append('menu items (non-separator): %d   separators: %d' % (len(live), len(seps)))
lines.append('')
missing = []
for iid, label in live:
    if iid in ('animations_hub',):
        lines.append('OK   %-22s %-14s (submenu, filled by animationMenu())' % (iid, label))
        continue
    if iid in ('music', 'pet_controls', 'tools_help'):
        lines.append('OK   %-22s %-14s (submenu, static children)' % (iid, label))
        continue
    ok = iid in handled or (iid in dict(music_apps))
    if ok:
        lines.append('OK   %-22s %s' % (iid, label))
    else:
        lines.append('MISS %-22s %s' % (iid, label))
        missing.append(iid)

lines.append('')
lines.append('unhandled ids: %d %s' % (len(missing), missing))

# animation menu categories
cats = re.findall(r'anim_cat_([a-z]+)', svc)
lines.append('animation categories in code: %s' % cats)
lines.append('anim: prefix dispatch present: %s' % ('anim:' in svc))
lines.append('AnimationGroups used: %s' % ('AnimationGroups' in svc))
lines.append('')

# feature wiring greps
checks = {
    'ClipLibrary.acts()': r'acts\(\)',
    'pool("random")': r'pool\("random"\)',
    'pool("events")': r'pool\("events"\)',
    'countdown/todo tick': r'todoTick',
    'chime tick': r'chimeTick',
    'festival tick': r'festivalTick',
    'proactive watcher start': r'ProactiveWatcherService\.start',
    'divination draw': r'drawDivination',
    'goldenSpin': r'goldenSpin',
    'edgeProbe': r'edgeProbe',
}
for name, pat in checks.items():
    lines.append('%-24s %s' % (name, 'present' if re.search(pat, svc) else 'ABSENT'))

with io.open(OUT, 'w', encoding='utf-8') as f:
    f.write('\n'.join(lines) + '\n')
print('\n'.join(lines))
