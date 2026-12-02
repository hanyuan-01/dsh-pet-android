# -*- coding: utf-8 -*-
"""
把「原始 Release APK 的 DEX 字符串」和「当前源码里的字符串字面量」做差集，
用来回答一个具体问题：恢复后的源码，有没有丢掉原始包里真实存在过的文案？

比较口径（很关键）：
  APK 字符串表里有大量工具链产物（类描述符、方法签名、R8 元数据、协程/JSON 库
  的格式串），它们本来就不该出现在源码里。所以这里只看「含 CJK 的字符串」，
  并且只把「整串能在源码里找到」算作命中。
  含 CJK 的字符串几乎都来自源码里的 UI 文案、TTS 台词、日志标签。

输入：
  build-output/apk_old_strings.json    —— 原始 Release APK 的 DEX 字符串
输出：
  build-output/apk_vs_source.txt       —— 差集报告
"""
import json
import os
import re

OLD = r'D:\dsh-pet\android-port\build-output\apk_old_strings.json'
SRC = r'D:\dsh-pet\android-port\app\src\main\java'
ASSETS = r'D:\dsh-pet\android-port\app\src\main\assets\data'
OUT = r'D:\dsh-pet\android-port\build-output\apk_vs_source.txt'

CJK = re.compile(r'[\u4e00-\u9fff]')


def source_text():
    buf = []
    for root, _, files in os.walk(SRC):
        for fn in files:
            if fn.endswith('.kt'):
                with open(os.path.join(root, fn), encoding='utf-8', errors='replace') as f:
                    buf.append(f.read())
    # 数据文件里的中文（语录、节日名、签文）也算「源码里能找到」
    for fn in os.listdir(ASSETS):
        p = os.path.join(ASSETS, fn)
        if os.path.isfile(p):
            with open(p, encoding='utf-8', errors='replace') as f:
                buf.append(f.read())
    return '\n'.join(buf)


def main():
    with open(OLD, encoding='utf-8') as f:
        old = json.load(f)
    src = source_text()

    ui = [s for s in old if CJK.search(s)]
    missing = [s for s in ui if s not in src]
    present = len(ui) - len(missing)

    with open(OUT, 'w', encoding='utf-8') as f:
        f.write('# 原始 Release APK 的 DEX 字符串 vs 当前源码\n\n')
        f.write('原始 APK : build-output/DSH-Pet-android-v1.0.0-release.apk\n')
        f.write('SHA-256  : 157BDEB79A0561CF22DCDA5F1546947FED1B20469C3595FEFD239F5F85F10C7B\n\n')
        f.write(f'APK 字符串总数        : {len(old)}\n')
        f.write(f'其中含中文的          : {len(ui)}\n')
        f.write(f'源码里能找到          : {present}\n')
        f.write(f'源码里找不到          : {len(missing)}\n\n')
        if missing:
            f.write('## 源码里找不到的中文字符串\n\n')
            for s in sorted(missing):
                f.write(repr(s) + '\n')
        else:
            f.write('## 结论\n\n原始 APK 里每一个含中文的字符串，都能在当前源码中找到。\n')

    print('apk strings', len(old))
    print('cjk', len(ui))
    print('missing', len(missing))


if __name__ == '__main__':
    main()
