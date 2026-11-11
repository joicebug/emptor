#!/usr/bin/env python3
"""把 View 里的 item 画成占位截图，供 A 验高亮位置。

用法:
    python tools/make_fixture_images.py

只对 kind 为 IMAGE / A11Y_TREE 的 View 出图；TEXT 没有坐标，跳过。
产出写到 contracts/fixtures/used-camera/images/<material_id>.png。
"""
from __future__ import annotations

import json
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
FIX = ROOT / "contracts" / "fixtures" / "used-camera"
OUT = FIX / "images"
FONT_CANDIDATES = [
    r"C:\Windows\Fonts\msyh.ttc",
    r"C:\Windows\Fonts\msyhl.ttc",
    r"C:\Windows\Fonts\simhei.ttf",
    r"C:\Windows\Fonts\simsun.ttc",
]


def pick_font(size: int) -> ImageFont.FreeTypeFont:
    for path in FONT_CANDIDATES:
        if Path(path).exists():
            return ImageFont.truetype(path, size)
    return ImageFont.load_default()


def draw_view(view: dict) -> Image.Image:
    w, h = int(view["width"]), int(view["height"])
    img = Image.new("RGB", (w, h), (244, 245, 247))
    d = ImageDraw.Draw(img)

    # 顶部状态条 + 页面标题位，让截图看起来像手机
    d.rectangle([0, 0, w, 88], fill=(255, 255, 255))
    d.text((32, 30), f'{view["material_id"]} · {view["kind"]}', font=pick_font(34), fill=(90, 90, 95))

    for item in view["items"]:
        box = item.get("box")
        if box is None:
            continue
        x1, y1, x2, y2 = (box[0] / 100 * w, box[1] / 100 * h, box[2] / 100 * w, box[3] / 100 * h)
        d.rectangle([x1, y1, x2, y2], fill=(255, 255, 255), outline=(210, 210, 215), width=2)
        size = max(18, min(44, int((y2 - y1) * 0.55)))
        font = pick_font(size)
        text = item["text"]
        while d.textlength(text, font=font) > (x2 - x1 - 16) and size > 16:
            size -= 2
            font = pick_font(size)
        align = item.get("align", "LEFT")
        tw = d.textlength(text, font=font)
        tx = x1 + 8
        if align == "RIGHT":
            tx = x2 - tw - 8
        elif align == "CENTER":
            tx = x1 + (x2 - x1 - tw) / 2
        d.text((tx, y1 + (y2 - y1 - size) / 2 - 2), text, font=font, fill=(35, 35, 40))

    return img


def main() -> int:
    OUT.mkdir(parents=True, exist_ok=True)
    n = 0
    for view_path in sorted((FIX / "views").glob("*.view.json")):
        view = json.loads(view_path.read_text(encoding="utf-8"))
        if view["kind"] == "TEXT":
            print(f"skip {view_path.name} (TEXT 没有坐标)")
            continue
        target = OUT / f'{view["material_id"]}.png'
        draw_view(view).save(target, "PNG")
        print(f"wrote {target.relative_to(ROOT)}")
        n += 1
    print(f"done, {n} image(s)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())