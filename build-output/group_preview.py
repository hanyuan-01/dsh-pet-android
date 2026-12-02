# Predict the 播放动画 › 随机动作 grouping, so the Kotlin port can be checked
# against it. This mirrors pet/context_menus/shared.py:group_animation_entries.
import json, sys

RESIDUAL = "更多"
MIN_MEMBERS = 3
MAX_KEY_LEN = 4
MIN_ENTRIES = 24


def dash_key(name):
    if "-" not in name:
        return None
    key = name.split("-", 1)[0].strip()
    return key if key and key != RESIDUAL else None


def prefix_key(name, names):
    head = name[:1]
    if not head or head == RESIDUAL:
        return None
    family = [c for c in names if c.startswith(head)]
    if len(family) < MIN_MEMBERS:
        return None
    key = head
    for length in range(2, MAX_KEY_LEN + 1):
        if len(name) < length:
            break
        prefix = name[:length]
        if not all(c.startswith(prefix) for c in family):
            break
        key = prefix
    return key


def group(names):
    names = list(names)
    if len(names) < MIN_ENTRIES:
        return []
    keys = {n: dash_key(n) or prefix_key(n, names) for n in names}
    counts = {}
    for k in keys.values():
        if k:
            counts[k] = counts.get(k, 0) + 1
    families, order, residual = {}, [], []
    for n in names:
        k = keys[n]
        if not k or counts.get(k, 0) < MIN_MEMBERS:
            residual.append(n)
        else:
            if k not in families:
                families[k] = []
                order.append(k)
            families[k].append(n)
    if len(families) + (1 if residual else 0) < 2:
        return []
    out = sorted(((k, families[k]) for k in order), key=lambda kv: -len(kv[1]))
    if residual:
        out.append((RESIDUAL, residual))
    return out


clips = json.load(open(r"D:\dsh-pet\android-port\app\src\main\assets\clips.json", encoding="utf-8"))
acts = [c["name"] for c in clips["clips"] if c["category"] in ("random", "events")]
print("entries:", len(acts))
g = group(acts)
if not g:
    print("NOT GROUPED (flat)")
else:
    total = 0
    for name, members in g:
        total += len(members)
        print(f"{name}  [{len(members)}]")
        for m in members:
            print("    ", m)
    print("total placed:", total, "of", len(acts))
    missing = [a for a in acts if not any(a in m for _, m in g)]
    print("dropped:", missing)
