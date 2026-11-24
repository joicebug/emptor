# -*- coding: utf-8 -*-
import zipfile, os, re, shutil

src = r"D:\Codex\home\visualizations\2026\11\23\01a20797-f046-7022-87ea-2260818f1d73\交易有据-密码学课程汇报-网安重点讲演版.pptx"
out = r"D:\emptor\tools\ppt\unz"
shutil.rmtree(out, ignore_errors=True)
zipfile.ZipFile(src).extractall(out)
media = os.path.join(out, "ppt", "media")
print("MEDIA:", sorted(os.listdir(media)) if os.path.isdir(media) else "none")
x = open(os.path.join(out, "ppt", "theme", "theme1.xml"), encoding="utf-8").read()
print("COLORS", sorted(set(re.findall(r'srgbClr val="([0-9A-Fa-f]{6})"', x))))
print("LATIN", sorted(set(re.findall(r'latin typeface="([^"]*)"', x))))
print("EA", sorted(set(re.findall(r'ea typeface="([^"]*)"', x))))