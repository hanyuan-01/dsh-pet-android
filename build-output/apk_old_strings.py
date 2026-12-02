# -*- coding: utf-8 -*-
"""
从「恢复前的原始 Release APK」里直接解析 DEX 字符串表，作为源码恢复完整性的
独立证据。

为什么需要它：
  build-output/lost_check.py 比对的是 *debug* APK 的 DEX，而
  build-output/dex_escaped.txt / dex_strings.txt 这两份 dump 是从哪一份包抽的、
  抽的时候源码是否已经损坏，无法自证。原始 Release APK 的 SHA-256 可复算
  （157BDEB79A0561CF22DCDA5F1546947FED1B20469C3595FEFD239F5F85F10C7B），
  它才是「恢复前」的独立证据。

做法：
  不用 dexdump（-d 只打印反汇编，不打印字符串表），直接按 DEX 格式解析：
    header: string_ids_size @ 0x38, string_ids_off @ 0x3C
    string_id[i] = 4 字节小端 -> string_data_item 的偏移
    string_data_item = uleb128(utf16_size) + MUTF-8 字节 + 0x00

输出 JSON 而不是按行文本：字符串里可能含换行，按行写会被拆断。
"""
import json
import struct
import zipfile

APK = r'D:\dsh-pet\android-port\build-output\DSH-Pet-android-v1.0.0-release.apk'
OUT = r'D:\dsh-pet\android-port\build-output\apk_old_strings.json'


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
    """MUTF-8 把 BMP 外的字符（emoji 等）存成两个 UTF-16 代理项。
    Python 的 str 允许孤立代理项，但写 UTF-8 时会报错，所以先合并回真实码点。"""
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


def main():
    with zipfile.ZipFile(APK) as z:
        names = sorted(n for n in z.namelist()
                       if n.startswith('classes') and n.endswith('.dex'))
        allv = []
        for n in names:
            got = dex_strings(z.read(n))
            print(n, len(got))
            allv.extend(got)
    uniq = sorted(set(allv))
    with open(OUT, 'w', encoding='utf-8') as f:
        json.dump(uniq, f, ensure_ascii=False)
    print('total', len(allv), 'unique', len(uniq))


if __name__ == '__main__':
    main()
