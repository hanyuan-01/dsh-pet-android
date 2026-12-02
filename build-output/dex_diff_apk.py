# -*- coding: utf-8 -*-
"""
DEX 字符串差异：原始 Release APK vs 当前源码重新编译的 APK。

为什么要这样比：
  直接在源码文本里搜字符串会被三件事干扰——
    1) 源码里的 "\\n" 在运行时是真正的换行符；
    2) Kotlin 会把相邻的常量字面量在编译期拼接成一个；
    3) 字符串模板 "${...}" 在运行时才成形。
  走一次编译器，这些差异自动消失，比较的是「真正进了 DEX 的字符串」。

为什么用 debug 包去比 release 包：
  debug 变体只会比 release 多出东西（BuildConfig.DEBUG 分支、调试日志），
  正常情况下是 release 的超集。所以「旧 release 有、新 debug 没有」的字符串
  一定是真的丢了，不会被误判。

输入：
  build-output/DSH-Pet-android-v1.0.0-release.apk   原始包（SHA-256 见下）
  app/build/outputs/apk/debug/app-debug.apk         当前源码重编的包
输出：
  build-output/dex_diff_report.txt
"""
import json
import re
import struct
import zipfile

OLD = r'D:\dsh-pet\android-port\build-output\DSH-Pet-android-v1.0.0-release.apk'
NEW = r'D:\dsh-pet\android-port\app\build\outputs\apk\debug\app-debug.apk'
OUT = r'D:\dsh-pet\android-port\build-output\dex_diff_report.txt'
OUT_JSON = r'D:\dsh-pet\android-port\build-output\dex_diff.json'

CJK = re.compile(r'[\u4e00-\u9fff]')


def uleb128(b, o):
    r = 0
    s = 0
    while True:
        x = b[o]
        o += 1
        r |= (x & 0x7F) << s
        if not x & 0x80:
            return r, o
        s += 7


def mutf8(raw):
    out = []
    i = 0
    n = len(raw)
    while i < n:
        c = raw[i]
        if c < 0x80:
            out.append(chr(c))
            i += 1
        elif c & 0xE0 == 0xC0:
            out.append(chr(((c & 0x1F) << 6) | (raw[i + 1] & 0x3F)))
            i += 2
        elif c & 0xF0 == 0xE0:
            out.append(chr(((c & 0x0F) << 12) | ((raw[i + 1] & 0x3F) << 6) | (raw[i + 2] & 0x3F)))
            i += 3
        else:
            i += 1
    return ''.join(out)


def join_surrogates(s):
    return s.encode('utf-16', 'surrogatepass').decode('utf-16', 'replace')


def dex_strings(data):
    size, off = struct.unpack_from('<II', data, 0x38)
    vals = []
    for i in range(size):
        (soff,) = struct.unpack_from('<I', data, off + i * 4)
        _, p = uleb128(data, soff)
        end = data.index(b'\x00', p)
        vals.append(join_surrogates(mutf8(data[p:end])))
    return vals


def apk_strings(path):
    out = []
    with zipfile.ZipFile(path) as z:
        for n in sorted(x for x in z.namelist()
                        if x.startswith('classes') and x.endswith('.dex')):
            out.extend(dex_strings(z.read(n)))
    return set(out)


def main():
    old = apk_strings(OLD)
    new = apk_strings(NEW)
    lost = sorted(s for s in old - new if CJK.search(s))
    added = sorted(s for s in new - old if CJK.search(s))

    with open(OUT_JSON, 'w', encoding='utf-8') as f:
        json.dump({'lost': lost, 'added': added}, f, ensure_ascii=False, indent=1)

    with open(OUT, 'w', encoding='utf-8') as f:
        f.write('# DEX 字符串差异（原始 Release APK vs 当前源码重编的 debug 包）\n\n')
        f.write('原始包 : build-output/DSH-Pet-android-v1.0.0-release.apk\n')
        f.write('SHA-256: 157BDEB79A0561CF22DCDA5F1546947FED1B20469C3595FEFD239F5F85F10C7B\n')
        f.write('新包   : app/build/outputs/apk/debug/app-debug.apk（本次从当前源码重编）\n\n')
        f.write(f'原始包字符串总数 : {len(old)}\n')
        f.write(f'新包字符串总数   : {len(new)}\n')
        f.write(f'旧有新无（中文） : {len(lost)}\n')
        f.write(f'新有旧无（中文） : {len(added)}\n\n')
        f.write('## 旧有新无 —— 需要逐条解释\n\n')
        if lost:
            for s in lost:
                f.write(repr(s) + '\n')
        else:
            f.write('（无）\n')
        f.write('\n## 新有旧无 —— 恢复期间新增或改写的文案\n\n')
        for s in added:
            f.write(repr(s) + '\n')

    print('old', len(old), 'new', len(new), 'lost', len(lost), 'added', len(added))


if __name__ == '__main__':
    main()
