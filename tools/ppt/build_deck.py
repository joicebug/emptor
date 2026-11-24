# -*- coding: utf-8 -*-
"""Build the 7-10 minute cryptography-course deck for 交易有据.

Run with the bundled Python:
  python tools/ppt/build_deck.py
"""
import os
from hashlib import sha256
from pathlib import Path

from lxml import etree
from pptx import Presentation
from pptx.dml.color import RGBColor
from pptx.enum.shapes import MSO_CONNECTOR, MSO_SHAPE
from pptx.enum.text import MSO_ANCHOR, MSO_AUTO_SIZE, PP_ALIGN
from pptx.oxml.ns import qn
from pptx.util import Inches, Pt

# --------------------------------------------------------------------------- #
# design tokens
# --------------------------------------------------------------------------- #
NAVY = "102350"
BLUE = "1D45C5"
STEEL = "45587B"
LIME = "DDF54B"
LIME_PALE = "E9F5BD"
BLUE_PALE = "D0DFFF"
BLUE_BG = "F4F7FF"
BLUE_TINT = "ECF1FF"
WHITE = "FFFFFF"
GREEN = "12644E"
RED = "A03B3B"
RED_PALE = "FCE1D9"
LINE = "CEDAF4"
MUTED = "6B7C9E"

FONT = "Microsoft YaHei"
MONO = "Consolas"

SW, SH = 13.333, 7.5
M = 0.83
CW = SW - 2 * M
OUT = Path(r"D:\emptor\output\交易有据-密码学课程汇报-网安重点-8分钟.pptx")
SHOT = Path(r"D:\emptor\tools\ppt\unz\ppt\media\image.png")


def rgb(value: str) -> RGBColor:
    return RGBColor.from_string(value)


def set_ea(run, name: str) -> None:
    rpr = run._r.get_or_add_rPr()
    rpr.set("lang", "zh-CN")
    rpr.set("altLang", "en-US")
    ea = rpr.find(qn("a:ea"))
    if ea is None:
        ea = etree.Element(qn("a:ea"))
        latin = rpr.find(qn("a:latin"))
        if latin is not None:
            latin.addnext(ea)
        else:
            rpr.append(ea)
    ea.set("typeface", name)


def text_block(slide, x, y, w, h, paras, anchor=MSO_ANCHOR.TOP):
    box = slide.shapes.add_textbox(Inches(x), Inches(y), Inches(w), Inches(h))
    tf = box.text_frame
    tf.clear()
    tf.word_wrap = True
    tf.auto_size = MSO_AUTO_SIZE.NONE
    tf.vertical_anchor = anchor
    tf.margin_left = 0
    tf.margin_right = 0
    tf.margin_top = 0
    tf.margin_bottom = 0
    for i, para in enumerate(paras):
        p = tf.paragraphs[0] if i == 0 else tf.add_paragraph()
        p.alignment = para.get("align", PP_ALIGN.LEFT)
        p.line_spacing = para.get("ls", 1.18)
        p.space_before = Pt(para.get("sb", 0))
        p.space_after = Pt(para.get("sa", 0))
        for text, st in para["runs"]:
            run = p.add_run()
            run.text = text
            f = run.font
            f.name = st.get("font", FONT)
            f.size = Pt(st.get("size", 14))
            f.bold = st.get("bold", False)
            f.italic = st.get("italic", False)
            f.color.rgb = rgb(st.get("color", NAVY))
            set_ea(run, f.name)
            if st.get("spc") is not None:
                run._r.get_or_add_rPr().set("spc", str(int(st["spc"] * 100)))
    return box


def para(text, size=14, color=NAVY, bold=False, font=FONT, align=PP_ALIGN.LEFT,
         ls=1.18, sb=0, sa=0, italic=False, spc=None):
    return {
        "runs": [(text, dict(size=size, color=color, bold=bold, font=font,
                             italic=italic, spc=spc))],
        "align": align, "ls": ls, "sb": sb, "sa": sa,
    }


def para_runs(runs, align=PP_ALIGN.LEFT, ls=1.18, sb=0, sa=0):
    return {"runs": runs, "align": align, "ls": ls, "sb": sb, "sa": sa}


def R(text, size=14, color=NAVY, bold=False, font=FONT, italic=False):
    return (text, dict(size=size, color=color, bold=bold, font=font, italic=italic))


def bg(slide, color):
    fill = slide.background.fill
    fill.solid()
    fill.fore_color.rgb = rgb(color)


def no_style(shape):
    """Drop the theme style so LibreOffice does not paint its default shadow."""
    el = shape._element
    style = el.find(qn("p:style"))
    if style is not None:
        el.remove(style)


def rect(slide, x, y, w, h, fill=None, line_color=None, lw=1.0,
         shape=MSO_SHAPE.RECTANGLE, radius=None):
    s = slide.shapes.add_shape(shape, Inches(x), Inches(y), Inches(w), Inches(h))
    no_style(s)
    s.shadow.inherit = False
    if fill:
        s.fill.solid()
        s.fill.fore_color.rgb = rgb(fill)
    else:
        s.fill.background()
    if line_color:
        s.line.color.rgb = rgb(line_color)
        s.line.width = Pt(lw)
    else:
        s.line.fill.background()
    if radius is not None and shape == MSO_SHAPE.ROUNDED_RECTANGLE:
        s.adjustments[0] = radius
    return s


def line(slide, x1, y1, x2, y2, color=LINE, w=0.75):
    c = slide.shapes.add_connector(MSO_CONNECTOR.STRAIGHT, Inches(x1), Inches(y1),
                                   Inches(x2), Inches(y2))
    no_style(c)
    c.line.color.rgb = rgb(color)
    c.line.width = Pt(w)
    c.shadow.inherit = False
    return c


def arrow(slide, x, y, w=0.28, h=0.22, color=BLUE_PALE):
    s = rect(slide, x, y, w, h, fill=color, shape=MSO_SHAPE.RIGHT_ARROW)
    return s


def footer(slide, page, dark=False):
    line(slide, M, 6.88, SW - M, 6.88, color="485B82" if dark else LINE, w=0.7)
    text_block(slide, SW - M - 0.5, 6.97, 0.5, 0.24,
               [para(str(page), size=9.5, color="93B1FF" if dark else BLUE,
                     align=PP_ALIGN.RIGHT, font=MONO)])


def header(slide, eyebrow, title, subtitle=None, page=None, dark=False,
           title_size=33, sub_size=14.5):
    line(slide, M, 0.56, M + 0.40, 0.56, color=LIME if dark else BLUE, w=2.2)
    text_block(slide, M + 0.55, 0.42, CW - 0.55, 0.3,
               [para(eyebrow, size=11, color=LIME if dark else BLUE, bold=True,
                     spc=0.4)])
    text_block(slide, M, 0.76, CW, 0.72,
               [para(title, size=title_size, color=WHITE if dark else NAVY,
                     bold=True, ls=1.02)])
    if subtitle:
        text_block(slide, M + 0.02, 1.50, CW, 0.46,
                   [para(subtitle, size=sub_size, color="D0DFFF" if dark else STEEL,
                         ls=1.25)])
    if page:
        footer(slide, page, dark=dark)


def callout(slide, text, y=5.96, h=0.60, size=15, fill=LIME_PALE,
            color=NAVY, x=M, w=CW):
    rect(slide, x, y, w, h, fill=fill, shape=MSO_SHAPE.ROUNDED_RECTANGLE,
         radius=0.12)
    text_block(slide, x + 0.24, y + 0.05, w - 0.48, h - 0.10,
               [para(text, size=size, color=color, bold=True, ls=1.15)],
               anchor=MSO_ANCHOR.MIDDLE)


def new_slide(prs, bg_color=BLUE_BG):
    s = prs.slides.add_slide(prs.slide_layouts[6])
    bg(s, bg_color)
    return s


def notes(slide, text):
    slide.notes_slide.notes_text_frame.text = text


# --------------------------------------------------------------------------- #
# 1 cover
# --------------------------------------------------------------------------- #
def slide_cover(prs):
    s = new_slide(prs, NAVY)
    line(s, M, 0.83, M + 0.55, 0.83, color=LIME, w=3.2)
    text_block(s, M + 0.78, 0.68, 5.0, 0.32,
               [para("密码学课程汇报", size=13, color=BLUE_PALE, bold=True, spc=0.6)])
    text_block(s, M - 0.02, 1.50, 7.0, 1.35,
               [para("交易有据", size=78, color=WHITE, bold=True, ls=1.0)])
    text_block(s, M + 0.03, 3.02, 6.9, 0.62,
               [para("让买前追问有出处", size=29, color=WHITE, bold=True, ls=1.1)])
    text_block(s, M + 0.03, 3.88, 6.8, 0.40,
               [para("面向全品类的购物决策助手", size=17.5, color=BLUE_PALE)])
    line(s, M + 0.03, 4.55, M + 2.35, 4.55, color="3C61B5", w=1.2)
    text_block(s, M + 0.03, 4.72, 6.3, 0.62,
               [para("不是替用户下结论，是帮他把问题问准。", size=12.5,
                     color="93B1FF", ls=1.3)])
    text_block(s, M + 0.03, 6.62, 6.2, 0.3,
               [para("密码学课程汇报 · 2026 年 11 月", size=10.5, color="93B1FF")])

    # document stack
    rect(s, 8.55, 1.60, 2.95, 3.55, fill="3C61B5", line_color="557CE1", lw=1.0,
         shape=MSO_SHAPE.ROUNDED_RECTANGLE, radius=0.05)
    rect(s, 9.08, 2.00, 2.95, 3.55, fill="122E72", line_color="557CE1", lw=1.0,
         shape=MSO_SHAPE.ROUNDED_RECTANGLE, radius=0.05)
    rect(s, 9.61, 2.40, 2.95, 3.55, fill="21448B", line_color="6289EB", lw=1.1,
         shape=MSO_SHAPE.ROUNDED_RECTANGLE, radius=0.05)
    # bookmark
    rect(s, 9.88, 2.40, 0.09, 0.78, fill=LIME)
    # document lines
    widths = [2.12, 1.72, 2.02, 1.46]
    for i, wd in enumerate(widths):
        line(s, 10.10, 2.98 + i * 0.42, 10.10 + wd, 2.98 + i * 0.42,
             color="93B1FF", w=1.5)
    # focus circle
    ring = s.shapes.add_shape(MSO_SHAPE.OVAL, Inches(11.42), Inches(4.62),
                              Inches(0.86), Inches(0.86))
    no_style(ring)
    ring.shadow.inherit = False
    ring.fill.background()
    ring.line.color.rgb = rgb("93B1FF")
    ring.line.width = Pt(2.0)
    rect(s, 11.60, 4.80, 0.50, 0.50, fill=LIME, shape=MSO_SHAPE.OVAL)
    text_block(s, 8.75, 6.15, 3.7, 0.3,
               [para("材料 · 出处 · 问法", size=10, color="93B1FF", spc=0.8)])

    notes(s, "【20 秒】各位老师、同学好。我汇报的项目叫“交易有据”，一句话：让买前的追问有出处。"
             "这次按四部分讲，重点在第三部分——网络安全设计。")
    return s


# --------------------------------------------------------------------------- #
# 2 contents
# --------------------------------------------------------------------------- #
def slide_toc(prs):
    s = new_slide(prs)
    header(s, "目录 · CONTENTS", "今天讲什么", "四部分，约 8 分钟；第三部分是重点，占一半时间。", page=2)
    rows = [
        ("01", "为什么做", "三个公开案例：条款都写了，但都要对到自己这一单", "1 分钟"),
        ("02", "是什么、怎么用", "四步流程，加一笔净水器订单", "2 分钟"),
        ("03", "网络安全设计", "四道防线：材料、出站、结论、凭证", "4 分钟"),
        ("04", "总结", "买家带走什么", "1 分钟"),
    ]
    y0, rh, gap = 2.18, 0.94, 0.10
    for i, (num, title, desc, tm) in enumerate(rows):
        y = y0 + i * (rh + gap)
        hi = i == 2
        if hi:
            rect(s, M, y, CW, rh, fill=LIME_PALE, shape=MSO_SHAPE.ROUNDED_RECTANGLE,
                 radius=0.10)
            rect(s, M, y, 0.08, rh, fill=NAVY)
        text_block(s, M + 0.22, y + 0.20, 0.6, 0.38,
                   [para(num, size=17, color=NAVY if hi else BLUE, bold=True, font=MONO)])
        text_block(s, M + 0.88, y + 0.13, 3.5, 0.42,
                   [para(title, size=19.5, color=NAVY, bold=True)])
        text_block(s, 4.55, y + 0.24, 5.4, 0.40,
                   [para(desc, size=12.2, color=STEEL)])
        if hi:
            rect(s, 9.55, y + 0.27, 0.62, 0.32, fill=NAVY, shape=MSO_SHAPE.ROUNDED_RECTANGLE,
                 radius=0.5)
            text_block(s, 9.55, y + 0.29, 0.62, 0.28,
                       [para("重点", size=8.5, color=LIME, bold=True, align=PP_ALIGN.CENTER)],
                       anchor=MSO_ANCHOR.MIDDLE)
        text_block(s, 11.05, y + 0.24, 1.30, 0.40,
                   [para(tm, size=11.5, color=BLUE if not hi else NAVY, bold=hi,
                         align=PP_ALIGN.RIGHT)])
        if not hi:
            line(s, M + 0.22, y + rh - 0.02, SW - M - 0.10, y + rh - 0.02, color=LINE)

    line(s, M, 6.35, SW - M, 6.35, color=LINE, w=0.7)
    text_block(s, M, 6.46, CW, 0.3,
               [para("附录：实测复现与来源 · 不计入讲解时间", size=10.2, color=MUTED)])
    notes(s, "【25 秒】先看目录。四部分：为什么做、是什么怎么用、网络安全设计、总结。"
             "第三部分是重点，四分钟，占一半时间；前面两部分只搭框架，不展开细节。")
    return s


# --------------------------------------------------------------------------- #
# 3 market
# --------------------------------------------------------------------------- #
def slide_market(prs):
    s = new_slide(prs)
    header(s, "01 · 为什么做", "条款都写了，为什么还要问？",
           "我们翻了三个公开页面：信息都在，但都要对到自己这一单。", page=3)
    # table header
    hy = 2.16
    text_block(s, M, hy, 2.1, 0.3, [para("场景", size=10.2, color=STEEL, bold=True)])
    text_block(s, 3.18, hy, 4.6, 0.3, [para("页面写了什么", size=10.2, color=STEEL, bold=True)])
    text_block(s, 8.02, hy, 4.5, 0.3, [para("还要确认什么", size=10.2, color=STEEL, bold=True)])
    line(s, M, hy + 0.32, SW - M, hy + 0.32, color="AFC2E8", w=1.0)

    rows = [
        ("小米净水器 1A", "家电安装",
         "商品页写「¥1,799 包安装」，\n安装说明又写「上门安装另收费」",
         "安装费到底含在总价里，还是到现场再加？"),
        ("京东价保", "价格保护",
         "价保规则写「下单后 N 天内可申请」",
         "这单从哪一天起算，今天还在不在窗口内？"),
        ("美团团购", "本地生活",
         "有效期、预约、退款各有一段规则",
         "约不到时间时，能不能退、退多少？"),
    ]
    ry, rh = 2.56, 1.02
    for i, (name, cat, wrote, ask) in enumerate(rows):
        y = ry + i * rh
        text_block(s, M, y + 0.10, 2.1, 0.32,
                   [para(name, size=14.5, color=NAVY, bold=True)])
        text_block(s, M, y + 0.44, 2.1, 0.26,
                   [para(cat, size=9.5, color=MUTED)])
        text_block(s, 3.18, y + 0.12, 4.55, 0.75,
                   [para(wrote, size=12.2, color=STEEL, ls=1.32)])
        text_block(s, 8.02, y + 0.12, 4.42, 0.75,
                   [para(ask, size=12.5, color=NAVY, bold=True, ls=1.32)])
        line(s, M, y + rh - 0.04, SW - M, y + rh - 0.04, color=LINE)

    text_block(s, M, 5.70, CW, 0.28,
               [para("来源：mi.com 商品页 · 京东帮助中心 · 美团规则中心（链接见附录）",
                     size=9.0, color=MUTED)])
    callout(s, "共同点：规则是通用的，订单是具体的；缺的那一步，得有人替买家问出来。",
            y=5.98, size=14.5)
    notes(s, "【50 秒】为什么做？我们翻了三个公开页面。小米净水器页写 1,799 包安装，安装说明又写上门另收费；"
             "京东价保规则写了 N 天，但没说这单从哪天算；美团团购的有效期、预约、退款各有一段规则。"
             "共同点是：条款是通用的，订单是具体的。买家缺的不是信息，是把信息对到自己这单的那一步。这就是项目的起点。")
    return s


# --------------------------------------------------------------------------- #
# 4 what / four steps
# --------------------------------------------------------------------------- #
def slide_what(prs):
    s = new_slide(prs)
    header(s, "02 · 项目是什么", "把「看不懂的条款」变成「问得出口的问题」",
           "四步：导入材料 → 抽取原文 → 规则核对 → 生成问法。", page=4)
    steps = [
        ("01", "导入材料", "商品页、聊天截图、报价单，原样收进来。"),
        ("02", "抽取原文", "每条信息保留出处，能点回原文。"),
        ("03", "核对说法", "金额、日期、条款用规则复算，找冲突、缺失、偏差。"),
        ("04", "给出问法", "输出「还没确认的事」和一句可直接发送的话。"),
    ]
    w, gap, y, h = 2.72, 0.24, 2.26, 1.98
    for i, (num, title, desc) in enumerate(steps):
        x = M + i * (w + gap)
        rect(s, x, y, w, h, fill=WHITE, line_color=LINE, lw=0.9,
             shape=MSO_SHAPE.ROUNDED_RECTANGLE, radius=0.06)
        text_block(s, x + 0.20, y + 0.16, 0.6, 0.28,
                   [para(num, size=10, color=BLUE, bold=True, font=MONO)])
        text_block(s, x + 0.20, y + 0.46, w - 0.40, 0.36,
                   [para(title, size=16.5, color=NAVY, bold=True)])
        text_block(s, x + 0.20, y + 0.92, w - 0.40, 1.0,
                   [para(desc, size=11.6, color=STEEL, ls=1.35)])
        if i < 3:
            arrow(s, x + w + 0.04, y + h / 2 - 0.11, 0.16, 0.22)

    # role split
    by = 4.52
    rect(s, M, by, CW, 0.64, fill=WHITE, line_color=LINE, lw=0.9,
         shape=MSO_SHAPE.ROUNDED_RECTANGLE, radius=0.10)
    text_block(s, M + 0.24, by + 0.05, 2.7, 0.54,
               [para_runs([R("模型", 12.5, BLUE, True), R("　找线索", 12.5, STEEL)])],
               anchor=MSO_ANCHOR.MIDDLE)
    arrow(s, 3.72, by + 0.21, 0.26, 0.22, color=BLUE_PALE)
    text_block(s, 4.15, by + 0.05, 7.9, 0.54,
               [para_runs([R("程序", 12.5, BLUE, True),
                           R("　验原文 · 复算金额日期 · 出结论；模型原文不直接展示", 12.5, STEEL)])],
               anchor=MSO_ANCHOR.MIDDLE)
    callout(s, "输出不是「买不买」，而是「还有哪几件事没确认」。", y=5.55, size=15)
    notes(s, "【55 秒】项目是什么？四步：导入材料、抽取原文、规则核对、给出问法。"
             "关键分工是：模型只负责找线索，程序负责验原文、复算金额日期、出结论。"
             "我们不替用户判断买不买，只告诉他还有哪几件事没确认。")
    return s


# --------------------------------------------------------------------------- #
# 5 example
# --------------------------------------------------------------------------- #
def slide_example(prs):
    s = new_slide(prs)
    header(s, "02 · 有什么用", "一笔净水器订单，最后只留下一句话",
           "三份材料说法不一致；系统不替用户判对错，只把没对齐的那一点拎出来。", page=5)
    mats = [
        ("商品页", "¥1,799，包安装", NAVY),
        ("安装说明", "上门安装另收费", RED),
        ("聊天记录", "安装费：空着", STEEL),
    ]
    cy, ch, gap = 2.24, 1.02, 0.14
    for i, (label, text, color) in enumerate(mats):
        y = cy + i * (ch + gap)
        rect(s, M, y, 3.42, ch, fill=WHITE, line_color=LINE, lw=0.9,
             shape=MSO_SHAPE.ROUNDED_RECTANGLE, radius=0.08)
        text_block(s, M + 0.20, y + 0.13, 3.0, 0.26,
                   [para(label, size=9.5, color=BLUE, bold=True)])
        text_block(s, M + 0.20, y + 0.43, 3.0, 0.36,
                   [para(text, size=14.5, color=color, bold=True)])

    # confirm card
    mx, my, mw, mh = 4.55, cy, 3.72, 3.34
    rect(s, mx, my, mw, mh, fill=WHITE, line_color=BLUE_PALE, lw=1.4,
         shape=MSO_SHAPE.ROUNDED_RECTANGLE, radius=0.06)
    text_block(s, mx + 0.26, my + 0.20, 2.0, 0.28,
               [para("待确认", size=10.5, color=BLUE, bold=True, spc=0.6)])
    text_block(s, mx + 0.26, my + 0.58, mw - 0.50, 1.55,
               [para("安装费含在\n1,799 里吗？", size=21.5, color=NAVY, bold=True, ls=1.25)])
    line(s, mx + 0.26, my + 2.55, mx + mw - 0.26, my + 2.55, color=LINE)
    text_block(s, mx + 0.26, my + 2.72, mw - 0.50, 0.36,
               [para("3 份材料 · 2 处说法 · 1 处空白", size=9.5, color=MUTED)])

    # message card
    qx, qw = 8.53, 3.97
    rect(s, qx, my, qw, mh, fill=NAVY, shape=MSO_SHAPE.ROUNDED_RECTANGLE, radius=0.06)
    text_block(s, qx + 0.26, my + 0.20, 2.6, 0.28,
               [para("可直接发送", size=10.5, color=LIME, bold=True, spc=0.6)])
    text_block(s, qx + 0.26, my + 0.62, qw - 0.52, 2.15,
               [para("您好，页面写 1,799 包安装，安装说明又写上门另收费。"
                     "请问 1,799 是否已包含上门安装？",
                     size=13.2, color=WHITE, ls=1.55)])
    text_block(s, qx + 0.26, my + 2.92, qw - 0.52, 0.28,
               [para("可复制 · 可修改", size=9.0, color="93B1FF")])

    callout(s, "不替用户吵架，只让他问得具体、可回答。", y=5.84, size=15)
    notes(s, "【40 秒】举个例子。商品页说 1,799 包安装，安装说明说上门另收费，聊天里安装费空着。"
             "系统把这三条并排，指出“安装费是否含在 1,799 里”没对齐，再生成一句可以直接发出去的话。"
             "用户拿到的是可追问的抓手，不是买不买的结论。")
    return s


# --------------------------------------------------------------------------- #
# 6 section 03
# --------------------------------------------------------------------------- #
def slide_section(prs):
    s = new_slide(prs, NAVY)
    line(s, M, 0.83, M + 0.60, 0.83, color=LIME, w=3.2)
    text_block(s, M + 0.82, 0.68, 5.0, 0.34,
               [para("第 03 部分 · 重点", size=13, color=LIME, bold=True, spc=0.8)])
    rect(s, 11.35, 0.66, 0.92, 0.36, fill=LIME, shape=MSO_SHAPE.ROUNDED_RECTANGLE,
         radius=0.5)
    text_block(s, 11.35, 0.68, 0.92, 0.32,
               [para("重点", size=10, color=NAVY, bold=True, align=PP_ALIGN.CENTER)],
               anchor=MSO_ANCHOR.MIDDLE)
    text_block(s, M, 1.48, 9.0, 1.05,
               [para("网络安全设计", size=54, color=WHITE, bold=True, ls=1.0)])
    text_block(s, M + 0.03, 2.62, 8.2, 0.95,
               [para("一条从材料到模型的链路：\n哪里可能被换、被看、被编？", size=19,
                     color=BLUE_PALE, ls=1.35)])
    line(s, M, 4.05, 8.6, 4.05, color="3C61B5", w=1.0)
    text_block(s, M, 4.22, 8.0, 0.35,
               [para("4 分钟 · 先看威胁模型，再逐道防线看实现。", size=11.5,
                     color="93B1FF")])
    # giant 03
    text_block(s, 9.25, 3.35, 3.6, 2.7,
               [para("03", size=150, color="24427F", bold=True, font=MONO,
                     align=PP_ALIGN.CENTER)], anchor=MSO_ANCHOR.BOTTOM)
    rect(s, 9.18, 3.55, 0.07, 2.05, fill=LIME)
    notes(s, "【10 秒】下面进入第三部分，也是这次汇报的重点：网络安全设计。"
             "看一条材料从进手机到出结论，哪里可能被换、被看、被编。")
    return s


# --------------------------------------------------------------------------- #
# 7 threat model matrix
# --------------------------------------------------------------------------- #
def slide_overview(prs):
    s = new_slide(prs)
    header(s, "03 · 网络安全设计", "先问：这条链路上，什么不能被信任？",
           "四类资产、四种风险、四道防线；每一道都能落到一段代码。", page=7,
           title_size=31)
    cols = [(M, 2.0), (2.92, 3.10), (6.24, 4.40), (10.86, 1.60)]
    heads = ["资产 / 环节", "不信任什么", "程序怎么挡", "用到的机制"]
    for (x, w), h in zip(cols, heads):
        text_block(s, x, 2.14, w, 0.28,
                   [para(h, size=9.8, color=STEEL, bold=True)])
    line(s, M, 2.45, SW - M, 2.45, color="AFC2E8", w=1.0)

    rows = [
        ("01", "材料文件", "被替换、被重复提交",
         "入库重算 SHA-256，与声明比对；同会话同摘要去重", "SHA-256", BLUE),
        ("02", "发给模型的内容", "手机号、邮箱、订单号跟着出门",
         "等长遮盖 → 发前复扫 → 仍命中就拒发", "TLS", BLUE),
        ("03", "模型给出的结论", "编造、改写、越权给坐标",
         "严格子串 + 否定词 + 双出处 + 规则复算", "规则校验", STEEL),
        ("04", "模型 API Key", "从 APK 或明文配置里被提取",
         "Keystore 不可导出密钥；AES-GCM 加密落盘", "AES-256-GCM", BLUE),
    ]
    ry, rh = 2.55, 0.88
    for i, (num, asset, risk, ctrl, crypto, ccol) in enumerate(rows):
        y = ry + i * rh
        text_block(s, M, y + 0.10, 0.42, 0.24,
                   [para(num, size=9.0, color=BLUE, bold=True, font=MONO)])
        text_block(s, M + 0.42, y + 0.08, 1.52, 0.30,
                   [para(asset, size=13.6, color=NAVY, bold=True)])
        text_block(s, 2.92, y + 0.12, 3.02, 0.62,
                   [para(risk, size=11.8, color=STEEL, ls=1.28)])
        text_block(s, 6.24, y + 0.12, 4.30, 0.62,
                   [para(ctrl, size=11.8, color=NAVY, ls=1.28)])
        text_block(s, 10.86, y + 0.12, 1.60, 0.62,
                   [para(crypto, size=11.2, color=ccol, bold=True, ls=1.2)])
        line(s, M, y + rh - 0.03, SW - M, y + rh - 0.03, color=LINE)

    text_block(s, M, 6.28, CW, 0.30,
               [para("不是所有问题都靠密码学：材料、传输、凭证用密码学；结论靠「最小化 + 规则」。",
                     size=10.5, color=MUTED)])
    notes(s, "【30 秒】先给威胁模型。四类资产：材料文件、发给模型的内容、模型给出的结论、API Key。"
             "对应四种风险：被替换、隐私出门、编造改写、凭证被提取。四道防线：SHA-256、遮盖加 TLS、"
             "严格子串加规则、Keystore 加 AES-GCM。下面逐道看。")
    return s


# --------------------------------------------------------------------------- #
# 8 SHA-256 fingerprint
# --------------------------------------------------------------------------- #
def slide_sha(prs):
    s = new_slide(prs)
    header(s, "03 · 防线① 材料完整性", "每份材料，先算一枚指纹",
           "SHA-256 把任意长度字节压成 256 位；入库时重算，和声明比对。", page=8)
    steps = [
        ("1", "读原始字节", "8 KB 缓冲流式读；单文件上限 20 MB，超限直接拒绝。"),
        ("2", "算 SHA-256", "64 轮压缩，输出 32 字节；同一字节序列永远同一结果。"),
        ("3", "写盘后重算", "与 bundle 声明比对；不一致抛 E_HASH_MISMATCH，材料不入库。"),
    ]
    sy, sh = 2.22, 1.06
    for i, (num, title, desc) in enumerate(steps):
        y = sy + i * sh
        circ = s.shapes.add_shape(MSO_SHAPE.OVAL, Inches(M), Inches(y + 0.02),
                                  Inches(0.34), Inches(0.34))
        no_style(circ)
        circ.shadow.inherit = False
        circ.fill.solid()
        circ.fill.fore_color.rgb = rgb(BLUE)
        circ.line.fill.background()
        text_block(s, M, y + 0.02, 0.34, 0.34,
                   [para(num, size=10.5, color=WHITE, bold=True, align=PP_ALIGN.CENTER)],
                   anchor=MSO_ANCHOR.MIDDLE)
        if i < 2:
            line(s, M + 0.17, y + 0.39, M + 0.17, y + sh + 0.01, color=BLUE_PALE, w=1.2)
        text_block(s, M + 0.54, y - 0.01, 5.05, 0.30,
                   [para(title, size=14.5, color=NAVY, bold=True)])
        text_block(s, M + 0.54, y + 0.32, 5.05, 0.60,
                   [para(desc, size=11.4, color=STEEL, ls=1.32)])

    text_block(s, M, 5.48, 5.7, 0.55,
               [para("摘要只回答「字节变没变」；要判断「是不是原来的材料」，还得有一份可信的参考摘要。",
                     size=9.8, color=STEEL, ls=1.3, italic=True)])

    # screenshot
    px, py, pw = 6.55, 2.18, 5.45
    ph = pw / 1.4614
    pic = s.shapes.add_picture(str(SHOT), Inches(px), Inches(py), width=Inches(pw))
    pic.line.color.rgb = rgb(LINE)
    pic.line.width = Pt(0.9)
    text_block(s, px, py + ph + 0.05, pw, 0.24,
               [para("Android 15 模拟器：同一会话三次提交，清单里只留两条。",
                     size=8.8, color=MUTED)])

    callout(s, "同会话同摘要只留一条；跨会话不判重——同一张截图在另一笔交易里，仍是一份新材料。",
            y=6.22, size=13.2)
    notes(s, "【50 秒】第一道，材料完整性。SHA-256 把任意长度字节压成 256 位摘要，8 KB 流式读，"
             "单文件上限 20 MB；写盘后再算一遍，和 bundle 声明比对，不一致就 E_HASH_MISMATCH 拒收。"
             "同会话同摘要只留一条，三次提交变两条；跨会话不判重。"
             "注意边界：摘要只证明字节变没变，要判断是不是原来的材料，得有可信参考摘要。")
    return s


# --------------------------------------------------------------------------- #
# 9 avalanche (dark)
# --------------------------------------------------------------------------- #
def slide_avalanche(prs):
    s = new_slide(prs, NAVY)
    header(s, "03 · 防线① 扩散实验", "改一个字，摘要会变多少？",
           "同一段 57 B 测试文本：改一个字，113/256 位翻转；只加一个换行，129/256 位。",
           page=9, dark=True, title_size=34)
    cols = [(M, 2.75), (3.55, 0.95), (4.62, 4.45), (9.12, 3.30)]
    heads = ["输入", "字节", "SHA-256（前 16 位）", "与原文不同的位"]
    for (x, w), h in zip(cols, heads):
        text_block(s, x, 2.36, w, 0.28,
                   [para(h, size=9.8, color="93B1FF", bold=True)])
    line(s, M, 2.67, SW - M, 2.67, color="3C61B5", w=1.0)

    rows = [
        ("原文", "57", "6155289452c9c0af", "—", "D0DFFF"),
        ("改一个字（到 → 预）", "57", "fea5a848c7db639d", "113 / 256", LIME),
        ("加一个换行（LF）", "58", "8adafe0d46956790", "129 / 256", LIME),
    ]
    ry, rh = 2.82, 0.80
    for i, (label, nbytes, h, bits, color) in enumerate(rows):
        y = ry + i * rh
        text_block(s, M, y + 0.14, 2.65, 0.32,
                   [para(label, size=12.0, color="D0DFFF", bold=(i > 0))])
        text_block(s, 3.55, y + 0.14, 0.85, 0.32,
                   [para(nbytes, size=12.0, color="D0DFFF", font=MONO)])
        text_block(s, 4.62, y + 0.12, 4.35, 0.34,
                   [para(h + "…", size=12.2, color=WHITE, font=MONO)])
        text_block(s, 9.12, y + 0.09, 3.20, 0.40,
                   [para(bits, size=17.5 if i > 0 else 14, color=color, bold=True,
                         font=MONO)])
        line(s, M, y + rh - 0.04, SW - M, y + rh - 0.04, color="2A4C8F")

    chips = [("抗原像", "2^256"), ("抗第二原像", "2^256"), ("抗碰撞", "2^128")]
    cw_, gap, cy = 3.62, 0.24, 5.40
    for i, (label, val) in enumerate(chips):
        x = M + i * (cw_ + gap)
        rect(s, x, cy, cw_, 0.50, fill="1A3566", line_color="2A4C8F", lw=0.8,
             shape=MSO_SHAPE.ROUNDED_RECTANGLE, radius=0.16)
        text_block(s, x + 0.18, cy + 0.03, cw_ - 0.36, 0.44,
                   [para_runs([R(label + "  ", 10.5, "93B1FF"),
                               R(val, 12.5, "D0DFFF", True, MONO)])],
                   anchor=MSO_ANCHOR.MIDDLE)

    callout(s, "理想随机约 128/256 位；这就是雪崩效应——改一点，无法预测改哪里。",
            y=6.08, h=0.56, size=13.2, fill=LIME, color=NAVY)
    text_block(s, M, 6.72, CW, 0.24,
               [para("逐位异或后数 1 的个数；脚本与完整摘要见附录。", size=9.0,
                     color="93B1FF")])
    notes(s, "【35 秒】为什么改一点就能发现？这段 57 B 的测试文本，改一个字，256 位里 113 位翻转；"
             "只加一个换行，129 位翻转。理想随机约 128 位，这就是雪崩效应。"
             "它带来抗原像 2 的 256 次方、抗碰撞 2 的 128 次方；想悄悄换材料，没法让摘要保持不变。")
    return s


# --------------------------------------------------------------------------- #
# 10 outbound masking
# --------------------------------------------------------------------------- #
def slide_outbound(prs):
    s = new_slide(prs)
    header(s, "03 · 防线② 出站最小化", "发给模型之前，先把不该出门的留下",
           "遮盖是规则，复扫是底线；传输加密解决「路上」，不解决「对面能看到」。", page=10,
           title_size=31)
    # raw panel
    px, py, pw, ph = M, 2.18, 4.30, 1.95
    rect(s, px, py, pw, ph, fill=WHITE, line_color=LINE, lw=0.9,
         shape=MSO_SHAPE.ROUNDED_RECTANGLE, radius=0.05)
    text_block(s, px + 0.20, py + 0.13, 2.8, 0.26,
               [para("设备内原文", size=9.5, color=BLUE, bold=True, spc=0.4)])
    raw = [("买家：", "王先生"), ("手机：", "138 0013 8000"),
           ("邮箱：", "wang@example.com"), ("订单：", "202611230001")]
    for i, (label, val) in enumerate(raw):
        text_block(s, px + 0.20, py + 0.48 + i * 0.34, pw - 0.40, 0.30,
                   [para_runs([R(label, 11.2, MUTED), R(val, 11.2, RED, True)])])

    # masked panel
    qx, qw = 5.35, 4.30
    rect(s, qx, py, qw, ph, fill=WHITE, line_color=BLUE_PALE, lw=1.2,
         shape=MSO_SHAPE.ROUNDED_RECTANGLE, radius=0.05)
    text_block(s, qx + 0.20, py + 0.13, 3.2, 0.26,
               [para("准备出站（只送遮盖后的 View）", size=9.5, color=BLUE, bold=True, spc=0.4)])
    masked = [("买家：", "王先生"), ("手机：", "███ ████ ████"),
              ("邮箱：", "████@████████"), ("订单：", "████████████")]
    for i, (label, val) in enumerate(masked):
        text_block(s, qx + 0.20, py + 0.48 + i * 0.34, qw - 0.40, 0.30,
                   [para_runs([R(label, 11.2, MUTED), R(val, 11.2, BLUE, True)])])
    arrow(s, 4.76, py + 0.86, 0.42, 0.24, color=BLUE_PALE)

    # three rules
    cards = [
        ("遮什么", "手机号、身份证、银行卡、邮箱、订单号；替换成等长 █，引用偏移不变。"),
        ("不遮什么", "姓名、地址、商品内容——它们是结论依据，由用户决定送不送。"),
        ("发前复扫", "整段 JSON 再扫一遍；仍命中就 E_MASK_INCOMPLETE，拒绝发送。"),
    ]
    cw_, gap, cy, ch = 3.72, 0.24, 4.36, 1.10
    for i, (title, body) in enumerate(cards):
        x = M + i * (cw_ + gap)
        rect(s, x, cy, cw_, ch, fill=WHITE, line_color=LINE, lw=0.8,
             shape=MSO_SHAPE.ROUNDED_RECTANGLE, radius=0.06)
        text_block(s, x + 0.18, cy + 0.10, cw_ - 0.36, 0.26,
                   [para(title, size=11.5, color=BLUE, bold=True)])
        text_block(s, x + 0.18, cy + 0.38, cw_ - 0.36, 0.66,
                   [para(body, size=10.2, color=STEEL, ls=1.28)])

    callout(s, "TLS 认证服务端并加密（现代 Android 优先 1.3）；但服务端仍见明文——关键在少发。",
            y=5.72, h=0.58, size=12.6)
    notes(s, "【45 秒】第二道，出站最小化。发模型前先遮：手机号、身份证、银行卡、邮箱、订单号，"
             "替换成等长方块，长度不变，引用偏移就不会错。姓名、地址、商品内容不遮，它们是结论依据，"
             "由用户决定送不送。发送前整段 JSON 再扫一遍，仍命中就拒发。"
             "传输走 HTTPS，现代 Android 优先协商 TLS 1.3；TLS 认证服务端、加密，1.3 下还有前向保密；"
             "但服务端仍看到明文，所以关键还是少发。")
    return s


# --------------------------------------------------------------------------- #
# 11 model output verification
# --------------------------------------------------------------------------- #
def slide_verify(prs):
    s = new_slide(prs)
    header(s, "03 · 防线③ 结论可信", "模型只给线索，结论由代码判",
           "模型输出一律当不可信输入：先找得到原文，再谈结论。", page=11)
    rules = [
        ("01", "不信改写", "NFKC + 去空白/零宽后严格子串；不用编辑距离。"),
        ("02", "不信坐标", "box 必须落在承载引用的条目内；TEXT 不许带坐标。"),
        ("03", "不信结论", "矛盾要两处不同来源；金额、日期由规则复算。"),
    ]
    ry, rh = 2.20, 1.04
    for i, (num, title, desc) in enumerate(rules):
        y = ry + i * rh
        text_block(s, M, y + 0.04, 0.50, 0.28,
                   [para(num, size=9.5, color=BLUE, bold=True, font=MONO)])
        text_block(s, M + 0.52, y + 0.00, 5.6, 0.32,
                   [para(title, size=15.5, color=NAVY, bold=True)])
        text_block(s, M + 0.52, y + 0.34, 5.55, 0.58,
                   [para(desc, size=11.6, color=STEEL, ls=1.30)])
        line(s, M, y + rh - 0.10, 6.35, y + rh - 0.10, color=LINE)

    # example card
    ex, ey, ew, eh = 6.95, 2.18, 5.55, 3.42
    rect(s, ex, ey, ew, eh, fill=WHITE, line_color=LINE, lw=0.9,
         shape=MSO_SHAPE.ROUNDED_RECTANGLE, radius=0.05)
    text_block(s, ex + 0.24, ey + 0.16, ew - 0.48, 0.28,
               [para("两条会被丢掉的输出", size=10.2, color=BLUE, bold=True)])
    examples = [
        ("模型写「上门费另收」", "原文是「上门安装另收费」", "不是严格子串 → 丢弃"),
        ("模型写「包邮」", "原文是「不包邮」", "否定词紧邻 → 排除"),
    ]
    for i, (model, origin, verdict) in enumerate(examples):
        y = ey + 0.55 + i * 1.40
        text_block(s, ex + 0.24, y, 0.28, 0.28,
                   [para("×", size=16, color=RED, bold=True)])
        text_block(s, ex + 0.56, y - 0.02, ew - 0.80, 0.30,
                   [para(model, size=11.4, color=NAVY, bold=True)])
        text_block(s, ex + 0.56, y + 0.32, ew - 0.80, 0.30,
                   [para(origin, size=11.0, color=STEEL)])
        text_block(s, ex + 0.56, y + 0.62, ew - 0.80, 0.30,
                   [para(verdict, size=10.5, color=RED, bold=True)])
        if i == 0:
            line(s, ex + 0.24, ey + 1.62, ex + ew - 0.24, ey + 1.62, color=LINE)

    callout(s, "对不上就丢弃并计数；模型给的等级不采信，等级按出处反推。", y=5.86, size=13.5)
    notes(s, "【45 秒】第三道，模型输出。模型输出一律当不可信输入：NFKC 去空白后严格子串，"
             "不用编辑距离，因为“包邮”和“不包邮”只差一个字；命中点前紧邻否定词就排除；"
             "坐标必须落在宿主条目里；矛盾必须两处不同来源；金额日期用规则复算；对不上就丢弃并计数。"
             "模型给什么等级我们不看，等级按出处反推。")
    return s


# --------------------------------------------------------------------------- #
# 12 web citations
# --------------------------------------------------------------------------- #
def slide_web(prs):
    s = new_slide(prs)
    header(s, "03 · 防线③ 网页出处", "只去白名单，每一跳都查",
           "网页是外部输入：限协议、限域名、限跳转、限大小，再留一份快照。", page=12,
           title_size=31)
    checks = [
        ("协议", "引用只认 https；抓取器只放行 http/https。"),
        ("域名", "后缀匹配 + 点边界：sony.com.cn 不覆盖 sony.com.cn.evil.com。"),
        ("跳转", "关自动重定向，手动最多 3 跳；每一跳都复查白名单。"),
        ("体积", "≤ 512 KB；只收 text/html、text/plain、xhtml。"),
        ("快照", "D 侧对原始字节算 SHA-256；引文必须在快照正文里。"),
    ]
    ry, rh = 2.20, 0.66
    for i, (label, desc) in enumerate(checks):
        y = ry + i * rh
        rect(s, M, y + 0.04, 0.72, 0.34, fill=BLUE, shape=MSO_SHAPE.ROUNDED_RECTANGLE,
             radius=0.4)
        text_block(s, M, y + 0.05, 0.72, 0.32,
                   [para(label, size=8.8, color=WHITE, bold=True, align=PP_ALIGN.CENTER)],
                   anchor=MSO_ANCHOR.MIDDLE)
        text_block(s, M + 0.92, y + 0.06, 6.35, 0.50,
                   [para(desc, size=11.5, color=NAVY, ls=1.28)])
        line(s, M, y + rh - 0.08, 7.55, y + rh - 0.08, color=LINE)

    # boundary card
    ex, ey, ew, eh = 8.05, 2.18, 4.45, 3.10
    rect(s, ex, ey, ew, eh, fill=WHITE, line_color=LINE, lw=0.9,
         shape=MSO_SHAPE.ROUNDED_RECTANGLE, radius=0.05)
    text_block(s, ex + 0.24, ey + 0.16, ew - 0.48, 0.28,
               [para("边界写清楚", size=10.2, color=BLUE, bold=True)])
    bullets = [
        "白名单为空 → DENY_ALL，一律拒绝",
        "名单由人维护，模型不能生成",
        "快照哈希由 D 算，模型不能填",
        "抓取失败 → 不出网页结论",
    ]
    for i, b in enumerate(bullets):
        text_block(s, ex + 0.24, ey + 0.58 + i * 0.58, 0.20, 0.28,
                   [para("·", size=16, color=LIME, bold=True)])
        text_block(s, ex + 0.50, ey + 0.58 + i * 0.58, ew - 0.74, 0.52,
                   [para(b, size=11.0, color=STEEL, ls=1.25)])

    callout(s, "网页引用四件套：https、白名单、抓取记录、快照哈希；缺一件就不展示。",
            y=5.78, h=0.58, size=13.0)
    notes(s, "【25 秒】网页出处再加一层：引用只认 https，域名白名单按点边界匹配，"
             "sony.com.cn 不覆盖 sony.com.cn.evil.com；关掉自动重定向，手动跟每一跳，最多 3 跳，"
             "每跳都查；512 KB 上限；快照哈希由我们自己算，模型不能填；引文必须在快照正文里。"
             "白名单为空就 DENY_ALL，抓取失败就不出网页结论。")
    return s


# --------------------------------------------------------------------------- #
# 13 API key
# --------------------------------------------------------------------------- #
def slide_key(prs):
    s = new_slide(prs)
    header(s, "03 · 防线④ 接入凭证", "API Key 改运行期配置",
           "配置用 Android Keystore 的 AES-256-GCM 保护；密钥不落地，密文才落地。",
           page=13, title_size=33)
    boxes = [
        ("运行时配置", "baseUrl · apiKey · model", WHITE, LINE, NAVY),
        ("Android Keystore", "AES-256 密钥\n别名 emptor.model.config\n密钥不可导出", BLUE_TINT, BLUE_PALE, NAVY),
        ("本地存储", "base64(IV) : base64(密文 + 128 位 tag)", WHITE, LINE, NAVY),
    ]
    bw, gap, by, bh = 3.52, 0.30, 2.20, 1.18
    for i, (title, body, fill, lc, tc) in enumerate(boxes):
        x = M + i * (bw + gap)
        rect(s, x, by, bw, bh, fill=fill, line_color=lc, lw=1.1,
             shape=MSO_SHAPE.ROUNDED_RECTANGLE, radius=0.06)
        text_block(s, x + 0.22, by + 0.14, bw - 0.44, 0.28,
                   [para(title, size=12.0, color=BLUE if i == 1 else STEEL, bold=True)])
        text_block(s, x + 0.22, by + 0.48, bw - 0.44, 0.62,
                   [para(body, size=10.2, color=tc, ls=1.28)])
        if i < 2:
            arrow(s, x + bw + 0.04, by + bh / 2 - 0.11, 0.22, 0.22)

    # GCM panel
    gy = 3.78
    line(s, M, gy, 6.55, gy, color=LINE, w=0.8)
    text_block(s, M, gy + 0.16, 5.7, 0.30,
               [para("GCM 一次加密同时给出", size=12.0, color=NAVY, bold=True)])
    chips = ["机密性", "完整性", "认证"]
    for i, c in enumerate(chips):
        x = M + i * 1.42
        rect(s, x, gy + 0.60, 1.26, 0.42, fill=BLUE_TINT, line_color=BLUE_PALE, lw=0.8,
             shape=MSO_SHAPE.ROUNDED_RECTANGLE, radius=0.28)
        text_block(s, x, gy + 0.61, 1.26, 0.40,
                   [para(c, size=10.2, color=NAVY, bold=True, align=PP_ALIGN.CENTER)],
                   anchor=MSO_ANCHOR.MIDDLE)
    text_block(s, M, gy + 1.12, 5.9, 0.86,
               [para("随机 IV；IV 重用会同时毁掉机密性和认证。", size=10.0, color=RED,
                     ls=1.25, sa=3),
                para("选 GCM 而不是 CBC：AEAD 一次给机密性 + 完整性；CBC 还要额外 MAC。",
                     size=9.8, color=STEEL, ls=1.28)])

    # failure panel
    fx = 7.05
    line(s, fx, gy, SW - M, gy, color=LINE, w=0.8)
    text_block(s, fx, gy + 0.16, 4.9, 0.30,
               [para("失败路径", size=12.0, color=NAVY, bold=True)])
    text_block(s, fx, gy + 0.58, 5.25, 0.95,
               [para("解密异常 → 清空 model_config_v1 → 回退 BuildConfig，不崩。",
                     size=11.5, color=STEEL, ls=1.35)])
    text_block(s, fx, gy + 1.30, 5.25, 0.55,
               [para("设置页待接入；当前逻辑已在引擎分支实现。", size=10.2, color=MUTED)])

    callout(s, "边界：保护落盘配置，不防 root 和内存取证；不要把「加密」说成「绝对安全」。",
            y=5.98, h=0.58, size=12.6)
    notes(s, "【30 秒】第四道，凭证。API Key 改成运行期配置，换 key 不用重新打包："
             "配置用 Android Keystore 里 256 位不可导出密钥加密，AES/GCM/NoPadding，128 位认证标签，"
             "每次随机 IV，存 base64(IV):base64(密文)。解密失败就清空并回退 BuildConfig，不崩。"
             "边界：它保护落盘配置，不防 root 和内存取证；设置页还没接。")
    return s


# --------------------------------------------------------------------------- #
# 14 summary
# --------------------------------------------------------------------------- #
def slide_summary(prs):
    s = new_slide(prs)
    header(s, "04 · 总结", "买家带走什么", "不是一句「能不能买」，而是三样能继续行动的东西。",
           page=14, title_size=34)
    items = [
        ("01", "一张待确认清单", "按重要性排序；每条都能点回原文。"),
        ("02", "一句可发送的问法", "具体到金额、日期、范围；对方能直接回答。"),
        ("03", "一份可重算的底稿", "材料摘要 + 出处；需要时能复核同一份材料。"),
    ]
    cw_, gap, cy, ch = 3.72, 0.24, 2.24, 2.30
    for i, (num, title, desc) in enumerate(items):
        x = M + i * (cw_ + gap)
        rect(s, x, cy, cw_, ch, fill=WHITE, line_color=LINE, lw=0.9,
             shape=MSO_SHAPE.ROUNDED_RECTANGLE, radius=0.05)
        text_block(s, x + 0.26, cy + 0.22, 0.6, 0.30,
                   [para(num, size=10.5, color=BLUE, bold=True, font=MONO)])
        text_block(s, x + 0.26, cy + 0.62, cw_ - 0.52, 0.62,
                   [para(title, size=17.0, color=NAVY, bold=True, ls=1.15)])
        text_block(s, x + 0.26, cy + 1.32, cw_ - 0.52, 0.80,
                   [para(desc, size=11.3, color=STEEL, ls=1.38)])

    text_block(s, M, 4.72, CW, 0.30,
               [para("边界：不下整笔交易安全结论 · 不做法律定性 · 不做鉴伪", size=10.0,
                     color=MUTED)])

    rect(s, M, 5.18, CW, 1.02, fill=NAVY, shape=MSO_SHAPE.ROUNDED_RECTANGLE, radius=0.08)
    text_block(s, M + 0.36, 5.24, 8.3, 0.88,
               [para("工具不替用户下结论，只帮他把问题问准。", size=19.5, color=WHITE,
                     bold=True)], anchor=MSO_ANCHOR.MIDDLE)
    text_block(s, 9.30, 5.30, 3.05, 0.80,
               [para("下一步\n设置页接入 · 更多品类", size=9.8, color="93B1FF", ls=1.35)],
               anchor=MSO_ANCHOR.MIDDLE)
    notes(s, "【35 秒】总结。买家带走三样：一张按重要性排序、能点回原文的待确认清单；"
             "一句可以直接发出去的话；一份可重算的材料底稿。我们不做整笔交易的安全结论，"
             "也不做法律定性；只帮用户把问题问准。下一步是设置页接入和更多品类。")
    return s


# --------------------------------------------------------------------------- #
# 15 appendix
# --------------------------------------------------------------------------- #
def slide_appendix(prs):
    s = new_slide(prs)
    header(s, "附录 · APPENDIX", "实测范围与复现", "讲解不计时；这里只放可核对的口径。",
           page=15, title_size=31)
    cols = [
        ("Android 实测", [
            "d-engine 5206981",
            "文字 / 图片导入、原文查看、同会话去重",
            "三次提交 → 清单只留两条",
            "调试包不带模型凭证；确认点为课堂示例",
        ]),
        ("SHA-256 复现", [
            "57 B 样例；改一字 113/256 位，加 LF 129/256 位",
            "脚本：hashlib.sha256 + bit_count",
            "对照 NIST FIPS 180-4",
        ]),
        ("来源", [
            "github.com/joicebug/emptor",
            "mi.com/water1a",
            "help.jd.com/user/issue/291-4537.html",
            "rules-center.meituan.com",
            "NIST FIPS 180-4 · RFC 8446",
            "项目约定（docs/plan）",
        ]),
    ]
    cw_, gap, cy, ch = 3.72, 0.24, 2.20, 2.20
    for i, (title, lines) in enumerate(cols):
        x = M + i * (cw_ + gap)
        rect(s, x, cy, cw_, ch, fill=WHITE, line_color=LINE, lw=0.9,
             shape=MSO_SHAPE.ROUNDED_RECTANGLE, radius=0.05)
        text_block(s, x + 0.22, cy + 0.16, cw_ - 0.44, 0.28,
                   [para(title, size=11.2, color=BLUE, bold=True)])
        paras = []
        for j, ln in enumerate(lines):
            paras.append(para(ln, size=9.6 if i != 2 else 9.0, color=STEEL, ls=1.30,
                              sa=4 if i != 2 else 2,
                              font=MONO if i == 2 else FONT))
        text_block(s, x + 0.22, cy + 0.54, cw_ - 0.44, ch - 0.64, paras)

    line(s, M, 4.94, SW - M, 4.94, color=LINE, w=0.8)
    text_block(s, M, 5.04, CW, 0.28,
               [para("完整摘要（前 16 位）：6155289452c9c0af · fea5a848c7db639d · 8adafe0d46956790",
                     size=9.2, color=MUTED, font=MONO)])
    text_block(s, M, 5.36, CW, 0.26,
               [para("github.com/joicebug/emptor · main c70553a · d-engine 5206981",
                     size=9.0, color=MUTED, font=MONO)])
    text_block(s, M, 5.70, CW, 0.26,
               [para("复现顺序：原始字节 → SHA-256 → 逐位异或 → 数 1 的个数", size=9.2,
                     color=MUTED)])
    text_block(s, M, 6.10, CW, 0.40,
               [para("本页只列口径；演示中的订单、姓名、邮箱均为课堂样例，不对应真实用户。",
                     size=9.5, color=MUTED)])
    notes(s, "附录。实测范围：d-engine 5206981，文字和图片导入、原文查看、同会话去重都跑通；"
             "调试包不带模型凭证，所以确认点用课堂示例。SHA-256 复现：57 B 样例，改一个字 113/256 位，"
             "加换行 129/256 位；脚本和完整摘要在备注。来源：mi.com、京东帮助中心、美团规则中心、"
             "NIST FIPS 180-4、RFC 8446、项目约定。")
    return s


# --------------------------------------------------------------------------- #
def main():
    prs = Presentation()
    prs.slide_width = Inches(SW)
    prs.slide_height = Inches(SH)
    cp = prs.core_properties
    cp.title = "交易有据 · 密码学课程汇报"
    cp.subject = "网络安全设计重点"
    cp.author = "交易有据"
    cp.last_modified_by = "交易有据"

    slide_cover(prs)
    slide_toc(prs)
    slide_market(prs)
    slide_what(prs)
    slide_example(prs)
    slide_section(prs)
    slide_overview(prs)
    slide_sha(prs)
    slide_avalanche(prs)
    slide_outbound(prs)
    slide_verify(prs)
    slide_web(prs)
    slide_key(prs)
    slide_summary(prs)
    slide_appendix(prs)

    OUT.parent.mkdir(parents=True, exist_ok=True)
    prs.save(str(OUT))
    print("saved", OUT)
    print("slides", len(prs.slides))


if __name__ == "__main__":
    main()