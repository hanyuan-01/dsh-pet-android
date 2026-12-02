# -*- coding: utf-8 -*-
"""Dump the bodies of the menu builders for the missing actions."""
import io
import re

p = r'D:\dsh-pet\_extract\dis2\pet.context_menus.registry.txt'
t = io.open(p, encoding='utf-8', errors='replace').read()

for name in ['_build_voice_chime_now', '_flag_toggle_spec', '_build_voice_chime_toggle',
             '_build_festival_toggle', '_build_festival_now', '_build_divination_draw',
             '_build_quark', '_build_github']:
    print("=" * 70)
    print(name)
    i = t.find(name + "(")
    if i < 0:
        print("  not found")
        continue
    print(t[i:i + 900])
