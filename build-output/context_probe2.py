# -*- coding: utf-8 -*-
import io, re
DIS = r'D:\dsh-pet\android-port\build-output\_olddex\dis.txt'
OUT = r'D:\dsh-pet\android-port\build-output\olddex_context.txt'
targets = ['表演一个！', '暂时没有其他动画～', '当前版本 1.0.0，已是最新', '主动看屏幕：开',
           '自定义时间点（仅', '每天提醒次数（1', '自定义提醒时间（如',
           '打开通知使用权（音乐控制需要）', '打开应用信息（检查权限）',
           '（还没有待办）', '添加一条待办…']
found = {}
cls = ''
name = ''
with io.open(DIS, encoding='utf-16-le', errors='replace') as f:
    for line in f:
        s = line.strip()
        if s.startswith('Class descriptor'):
            m = re.search(r"Class descriptor\s*:\s*'(.+)'", s)
            if m:
                cls = m.group(1)
        elif s.startswith('name') and ':' in s and cls:
            m = re.search(r"name\s*:\s*'(.+)'", s)
            if m:
                name = m.group(1)
        else:
            for t in targets:
                if t in s and t not in found:
                    found[t] = (cls, name, s[:150])
with io.open(OUT, 'w', encoding='utf-8') as o:
    for t in targets:
        c, n, raw = found.get(t, ('(not found)', '', ''))
        o.write('=== %s\n  class : %s\n  method: %s\n  raw   : %s\n\n' % (t, c, n, raw))
print('done', len(found))
