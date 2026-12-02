import re
import sys

root = r"D:\dsh-pet\android-port\app\src\main\java\com\dshpet"
mm = open(root + r"\ui\MenuModel.kt", encoding="utf-8").read()
ids = re.findall(r'Item\(\s*"([a-z_0-9]+)"', mm)
ps = open(root + r"\service\PetService.kt", encoding="utf-8").read()
handled = set()
for m in re.finditer(r'"([a-z_0-9]+)"((?:\s*,\s*"[a-z_0-9]+")*)\s*->', ps):
    handled.add(m.group(1))
    for extra in re.findall(r'"([a-z_0-9]+)"', m.group(2)):
        handled.add(extra)
missing = [i for i in ids if i not in handled]
print("menu ids:", len(ids))
print("handled:", len(handled))
print("MISSING:", missing)
