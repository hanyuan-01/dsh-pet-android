# -*- coding: utf-8 -*-
"""Dump the desktop menu tree (ids, types, order) from modern-default-v1.json."""
import io
import json

p = r'D:\dsh-pet\dsh-pet-standalone-webm-chat\_internal\pet\menu_templates\modern-default-v1.json'
out = r'D:\dsh-pet\android-port\build-output\desktop_menu_tree.txt'

d = json.load(io.open(p, encoding='utf-8'))
lines = []


def walk(nodes, depth=0):
    for n in nodes:
        pad = "  " * depth
        t = n.get("type")
        i = n.get("id")
        lab = n.get("label")
        lines.append("%s%s %s%s" % (pad, t, i, (" label=" + lab) if lab else ""))
        if n.get("children"):
            walk(n["children"], depth + 1)


walk(d["nodes"])
io.open(out, "w", encoding="utf-8").write("\n".join(lines))
print("nodes: %d" % len(lines))
