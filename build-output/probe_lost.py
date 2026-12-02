# -*- coding: utf-8 -*-
import io, os, re
root = r'D:\dsh-pet\android-port\app\src\main'
texts = []
for dp, dn, fn in os.walk(root):
    for f in fn:
        if f.endswith(('.kt', '.xml', '.json')):
            p = os.path.join(dp, f)
            try:
                texts.append((p, io.open(p, encoding='utf-8').read()))
            except Exception:
                pass
needles = ['主动看屏幕', '主动识屏', '表演一个', '还没有待办', '其他动画', '自定义提醒时间', '自定义时间点',
           '每天提醒次数', '添加一条待办', '打开应用信息', '打开通知使用权', '已是最新', '电池白名单', '悬浮窗权限']
out = io.open(r'D:\dsh-pet\android-port\build-output\lost_strings_probe.txt', 'w', encoding='utf-8')
for n in needles:
    out.write('=== %s ===\n' % n)
    hits = 0
    for p, t in texts:
        for i, line in enumerate(t.splitlines(), 1):
            if n in line:
                hits += 1
                if hits <= 6:
                    rel = p.replace(root + os.sep, '')
                    out.write('  %s:%d: %s\n' % (rel, i, line.strip()[:150]))
    if hits == 0:
        out.write('  (none)\n')
    out.write('\n')
out.close()
print('done')
