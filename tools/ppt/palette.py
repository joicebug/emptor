# -*- coding: utf-8 -*-
import os, re, collections

root = r"D:\emptor\tools\ppt\unz\ppt\slides"
colors = collections.Counter()
fonts = collections.Counter()
sizes = collections.Counter()
for name in sorted(os.listdir(root)):
    if not name.endswith(".xml"):
        continue
    x = open(os.path.join(root, name), encoding="utf-8").read()
    colors.update(re.findall(r'srgbClr val="([0-9A-Fa-f]{6})"', x))
    fonts.update(re.findall(r'typeface="([^"]+)"', x))
    sizes.update(re.findall(r'sz="(\d+)"', x))
print("COLORS")
for k, v in colors.most_common():
    print(f"  #{k}  {v}")
print("FONTS", fonts.most_common(10))
print("SIZES", sorted(((int(k) / 100, v) for k, v in sizes.items()), key=lambda t: -t[1])[:20])