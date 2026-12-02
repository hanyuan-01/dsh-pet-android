# -*- coding: utf-8 -*-
"""Find golden_spin / edge_probe / agent_cost semantics in the desktop code."""
import glob
import io
import os

root = r'D:\dsh-pet\_extract\dis2'
keys = ['golden_spin', 'edge_probe', 'agent_cost']

hits = {k: [] for k in keys}
for p in glob.glob(os.path.join(root, '*.txt')):
    t = io.open(p, encoding='utf-8', errors='replace').read()
    for k in keys:
        if k in t:
            hits[k].append(os.path.basename(p))

for k in keys:
    print(k, '->', hits[k])
