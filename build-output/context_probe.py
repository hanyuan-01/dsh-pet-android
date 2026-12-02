# -*- coding: utf-8 -*-
import io, re
DIS = r'D:\dsh-pet\android-port\build-output\_olddex\dis.txt'
OUT = r'D:\dsh-pet\android-port\build-output\olddex_context.txt'

targets = [
    '表演一个！', '暂时没有其他动画～', '当前版本 1.0.0，已是最新',
    '主动看屏幕：开', '主动看屏幕：关',
    '自定义时间点（仅', '每天提醒次数（1', '自定义提醒时间（如',
    '打开通知使用权（音乐控制需要）', '打开应用信息（检查权限）',
    '（还没有待办）', '添加一条待办…',
]

cls = ''
name = ''
hits = []
seen = set()
with io.open(DIS, encoding='utf-8', errors='replace') as f:
    for i, line in enumerate(f, 1):
        if line.startswith('Class descriptor'):
            m = re.search(r"'(.+)'", line)
            if m:
                cls = m.group(1)
        elif line.lstrip().startswith('name'):
            m = re.search(r"'(.+)'", line)
            if m:
                name = m.group(1)
        else:
            for t in targets:
                if t in line and t not in seen:
                    seen.add(t)
                    hits.append((i, t, cls, name, line.strip()[:150]))

with io.open(OUT, 'w', encoding='utf-8') as o:
    for i, t, c, n, raw in hits:
        o.write('=== %s\n' % t)
        o.write('  line   : %d\n' % i)
        o.write('  class  : %s\n' % c)
        o.write('  method : %s\n' % n)
        o.write('  raw    : %s\n\n' % raw)
print('hits', len(hits))
