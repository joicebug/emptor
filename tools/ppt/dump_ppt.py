# -*- coding: utf-8 -*-
"""Dump the text/shape structure of a PPTX for review."""
import sys
from pptx import Presentation
from pptx.util import Emu

src = sys.argv[1]
prs = Presentation(src)
print(f"size: {prs.slide_width} x {prs.slide_height} EMU "
      f"({prs.slide_width/914400:.2f} x {prs.slide_height/914400:.2f} in)")
print(f"slides: {len(prs.slides)}")
print(f"layouts: {[l.name for l in prs.slide_layouts]}")
print("=" * 100)
for i, slide in enumerate(prs.slides, 1):
    print(f"\n### Slide {i}  layout={slide.slide_layout.name}")
    for sh in slide.shapes:
        kind = sh.shape_type
        try:
            box = f"{sh.left/914400:.2f},{sh.top/914400:.2f} {sh.width/914400:.2f}x{sh.height/914400:.2f}"
        except Exception:
            box = "?"
        print(f"  - [{kind}] name={sh.name!r} box={box}")
        if sh.has_text_frame:
            for p in sh.text_frame.paragraphs:
                txt = "".join(r.text for r in p.runs)
                if txt.strip():
                    sizes = {r.font.size.pt for r in p.runs if r.font.size}
                    print(f"      lvl{p.level} sz={sizes} | {txt}")
        if sh.has_table:
            for row in sh.table.rows:
                print("      ROW: " + " | ".join(c.text for c in row.cells))
        if getattr(sh, "image", None) is not None:
            try:
                print(f"      IMAGE {sh.image.size}")
            except Exception:
                pass
    if slide.has_notes_slide:
        nt = slide.notes_slide.notes_text_frame.text
        if nt.strip():
            print(f"  NOTES: {nt}")