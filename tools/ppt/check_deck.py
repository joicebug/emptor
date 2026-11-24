# -*- coding: utf-8 -*-
"""Sanity checks for the generated deck: slide count, shape bounds, notes."""
import sys
from pathlib import Path

from pptx import Presentation
from pptx.util import Emu

path = Path(sys.argv[1])
prs = Presentation(str(path))
W, H = prs.slide_width, prs.slide_height
print(f"file={path.name} slides={len(prs.slides)} size={W/914400:.3f}x{H/914400:.3f}in")

issues = []
for i, slide in enumerate(prs.slides, 1):
    for sh in slide.shapes:
        if sh.left is None or sh.top is None:
            continue
        l, t = sh.left, sh.top
        r = l + (sh.width or 0)
        b = t + (sh.height or 0)
        if l < -10000 or t < -10000 or r > W + 10000 or b > H + 10000:
            issues.append(f"p{i} out-of-bounds {sh.shape_type} name={sh.name!r} "
                          f"l={l/914400:.2f} t={t/914400:.2f} r={r/914400:.2f} b={b/914400:.2f}")
    notes = slide.notes_slide.notes_text_frame.text if slide.has_notes_slide else ""
    print(f"  p{i:02d} shapes={len(slide.shapes):2d} notes={len(notes):3d}ch")

if issues:
    print("ISSUES:")
    for x in issues:
        print(" ", x)
    sys.exit(1)
print("OK: all shapes within slide bounds")