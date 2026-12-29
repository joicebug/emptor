"""Render deterministic synthetic UI fixtures, offline. Requires Pillow and Microsoft YaHei."""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).parent
# Header, series, focus, price or status, three label-value rows, footer, exact recognition targets.
PAGES = [
    ("需求清单", "周末学习计划", "Python 入门", "预算 400 元", "上课时间|仅周末", "学习方式|在线直播", "回放要求|至少 30 天", "先确认回放起算日", "400元|仅周末|至少30天"),
    ("课程详情", "Python   /   周末直播", "基础班", "¥ 299", "开课时间|每周六上午", "课后服务|支持回放", "课程资料|电子讲义", "已选基础班", "基础班|299|支持回放"),
    ("课程详情", "Python   /   周末直播", "进阶班", "¥ 399", "开课时间|每周六上午", "回放期限|每节课后 180 天", "课程资料|电子讲义", "已选进阶班", "进阶班|399|每节课后180天"),
    ("课程咨询", "Python   /   基础班", "商家回复", "关于课程回放", "我|回放多久有效？", "课程顾问|每节课后可回放 30 天", "课程顾问|从当次下课时开始计算", "咨询记录", "基础班|每节课后可回放30天|当次下课时"),
    ("确认订单", "Python   /   周末直播", "基础班", "应付 299 元", "购买数量|1 份", "优惠金额|0 元", "当前状态|待付款", "核对订单", "基础班|应付299元|待付款"),
    ("我的课程", "Python   /   基础班", "第一节课", "课程已结束", "直播进度|本节已完成", "回放规则|下课起仅可回放 7 天", "学习资料|讲义已更新", "查看回放", "基础班|下课起仅可回放7天|本节已完成"),
    ("课程详情", "新计划   /   设计入门", "插画周末班", "¥ 329", "授课形式|在线直播", "课后服务|支持回放", "开课时间|每周日下午", "查看课程安排", "插画周末班|329|支持回放"),
    ("商品详情", "数码   /   手机", "小米 14", "标准版", "型号|Xiaomi 14", "商品类型|智能手机", "外观|黑色", "查看规格", "小米14|Xiaomi14|黑色"),
    ("商品详情", "居家   /   日用品", "棉柔抽纸", "¥ 19.90", "已选规格|6 包装", "每包抽数|100 抽", "纸张层数|3 层", "已选 6 包装", "19.90|6包装|100抽"),
    ("商品详情", "居家   /   日用品", "棉柔抽纸", "¥ 32.90", "已选规格|10 包装", "每包抽数|100 抽", "纸张层数|3 层", "已选 10 包装", "32.90|10包装|100抽"),
]

def render(index: int, fields: tuple[str, ...]) -> Image.Image:
    title, series, focus, status, *rows, cta, _ = fields
    accent = ["#115C58","#324589","#85462E","#643C7C"][(index-1)//3]
    paper, ink, gray = "#F2F4F7", "#162538", "#586777"
    image = Image.new("RGB", (1080, 1920), paper)
    draw = ImageDraw.Draw(image)
    def label(x: int, y: int, value: str, size: int, color: str = ink,
              bold: bool = False, anchor: str = "lm") -> None:
        font = ImageFont.truetype("msyhbd.ttc" if bold else "msyh.ttc", size)
        bounds = draw.textbbox((x,y), value, font=font, anchor=anchor)
        assert 0 <= bounds[0] < bounds[2] < 1080, value
        draw.text((x,y),value,font=font,anchor=anchor,fill=color)
    def rect(box: tuple[int,int,int,int], fill: str, radius: int = 36) -> None:
        draw.rounded_rectangle(box, radius, fill)
    label(65,100,title,52,bold=True)
    label(1008,100,"示例商店    /    模拟页面",32,gray,anchor="rm")
    rect((48,212,1032,768),accent)
    label(105,304,series,42,"white")
    draw.line((107,374,967,374), "#A7CACA", 2)
    label(101,485,focus,81,"white",True)
    label(102,655,status,68,"white",True)
    rect((48,816,1032,1440),"white")
    for n,row in enumerate(rows):
        key, value = row.split("|")
        y = 919+n*208
        label(95,y,key,38,gray)
        label(977,y,value,45,ink,True,"rm")
        if n != 2:
            draw.line((95,y+104,984,y+104),paper,3)
    rect((48,1540,1032,1695),accent,77)
    label(540,1614,cta,48,"white",True,"mm")
    label(540,1810,"匿名合成材料    ·    仅供演示与识别测试",32,gray,False,"mm")
    return image

if __name__ == "__main__":
    grid = Image.new("RGB",(5*276,2*492),"#CCD2D8")
    for i,fields in enumerate(PAGES,1):
        page = render(i, fields)
        page.save(ROOT / f"{i:02}.png")
        grid.paste(page.resize((270,480),Image.Resampling.LANCZOS),(((i-1)%5)*276+3,((i-1)//5)*492+6))
    grid.save(ROOT / "preview.jpg", quality=91)
