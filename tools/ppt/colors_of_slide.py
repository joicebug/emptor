# -*- coding: utf-8 -*-
import os, re
from lxml import etree

base = r"D:\emptor\tools\ppt\unz\ppt\slides"
ns = {
    "a": "http://schemas.openxmlformats.org/drawingml/2006/main",
    "p": "http://schemas.openxmlformats.org/presentationml/2006/main",
}
for sn in ("slide1.xml", "slide3.xml", "slide8.xml"):
    print("=" * 20, sn)
    tree = etree.parse(os.path.join(base, sn))
    for sp in tree.iter("{%s}sp" % ns["p"]):
        name = sp.find(".//p:cNvPr", ns)
        label = name.get("name") if name is not None else "?"
        solid = sp.find(".//a:solidFill/a:srgbClr", ns)
        ln = sp.find(".//a:ln/a:solidFill/a:srgbClr", ns)
        alpha = sp.find(".//a:solidFill/a:srgbClr/a:alpha", ns)
        print(f"{label!r:24} fill={solid.get('val') if solid is not None else None}"
              f" alpha={alpha.get('val') if alpha is not None else None}"
              f" line={ln.get('val') if ln is not None else None}")