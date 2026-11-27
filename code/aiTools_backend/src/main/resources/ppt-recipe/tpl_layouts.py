# -*- coding: utf-8 -*-
"""15 套模板的独立构图（封面 + 卡片页 + 列表页）。
每个函数直接拿 Deck 的绘制原语，坐标是 1280x720 画布。
"""
import math
from pptx.enum.text import PP_ALIGN

def _t(d, sl, key, default=''):
    return str(sl.get(key) or default)

def cover_1(d, s, sl, page, total):
    """粗野海报：亮底、白框标题、底部分格统计条"""
    d.rect(s, 0, 0, 1280, 720, 'bg')
    d.box(s, 60, 70, 520, 14, _t(d, sl, 'kicker', '// 开题报告'), d.T['label'], color='cream', mono=True)
    d.box(s, 56, 120, 760, 110, _t(d, sl, 'title'), 92, color='cream', bold=True)
    d.hr(s, 60, 640, 250, 'ink', 3)
    d.box(s, 60, 268, 620, 40, _t(d, sl, 'sub'), d.T['body'] + 4, color='cream')
    stats = sl.get('stats') or []
    w = 1160 / max(len(stats), 1)
    for i, (num, lab) in enumerate(stats[:4]):
        x = 60 + i * w
        d.rect(s, x, 560, w - 16, 96, 'ink')
        d.box(s, x + 16, 578, w - 48, 44, str(num), 34, color='panel', bold=True)
        d.box(s, x + 16, 624, w - 48, 18, lab, d.T['label'], color='panel', mono=True)
    d.header(s, sl.get('section', ''), sl.get('section_right', ''), page, total)

def cover_2(d, s, sl, page, total):
    """技术手册：黑底细线，标题居中偏上，四列竖排数字"""
    d.rect(s, 0, 0, 1280, 720, 'bg')
    d.hr(s, 60, 1220, 96, 'cream', 0.75, .35)
    d.box(s, 60, 70, 600, 16, _t(d, sl, 'kicker', 'FILE 01'), d.T['label'], color='cream', mono=True, op=.7)
    d.box(s, 60, 200, 1160, 90, _t(d, sl, 'title'), 84, color='cream', bold=False)
    d.box(s, 62, 320, 900, 40, _t(d, sl, 'sub'), d.T['body'] + 6, color='cream', op=.75)
    d.hr(s, 60, 1220, 470, 'cream', 0.5, .25)
    stats = sl.get('stats') or []
    for i, (num, lab) in enumerate(stats[:4]):
        x = 60 + i * 300
        d.box(s, x, 500, 260, 60, str(num), 52, color='cream')
        d.box(s, x, 566, 260, 18, lab, d.T['label'], color='cream', mono=True, op=.6)
    d.header(s, sl.get('section', ''), sl.get('section_right', ''), page, total)

def cover_3(d, s, sl, page, total):
    """品牌年报：左红右蓝黑色块 + 叠字 + 右下彩柱"""
    d.rect(s, 0, 0, 780, 720, 'bg')
    d.rect(s, 780, 0, 500, 420, 'blue')
    d.rect(s, 780, 420, 500, 300, 'ink')
    d.box(s, 60, 120, 700, 60, _t(d, sl, 'title'), 96, color='cream', bold=True)
    d.box(s, 62, 240, 660, 80, _t(d, sl, 'sub'), d.T['body'] + 6, color='cream', spacing=1.5)
    for i, (num, lab) in enumerate((sl.get('stats') or [])[:4]):
        x = 60 + i * 150
        d.box(s, x, 470, 130, 48, str(num), 36, color='cream', bold=True)
        d.box(s, x, 522, 130, 16, lab, d.T['label'], color='cream', mono=True, op=.8)
    for i, hh in enumerate((90, 150, 210)):
        d.rect(s, 900 + i * 90, 640 - hh, 46, hh, ['yellow', 'cream', 'blue'][i])
    d.header(s, sl.get('section', ''), sl.get('section_right', ''), page, total)

def cover_4(d, s, sl, page, total):
    """科技：左侧标题，右侧轨道球体"""
    d.rect(s, 0, 0, 1280, 720, 'bg')
    for r in (300, 220, 140):
        shp = s.shapes.add_shape(1, 0, 0, 0, 0)  # placeholder, replaced below
        shp._element.getparent().remove(shp._element)
    d.circle(s, 820, 130, 460, 'ink')
    d.circle(s, 1000, 300, 120, 'blue')
    for i in range(3):
        d.hr(s, 760, 1260, 250 + i * 70, 'blue', 0.75, .35)
    d.box(s, 60, 110, 640, 16, _t(d, sl, 'kicker'), d.T['label'], color='cream', mono=True, op=.7)
    d.box(s, 60, 150, 660, 110, _t(d, sl, 'title'), 84, color='cream', bold=True)
    d.box(s, 62, 290, 640, 70, _t(d, sl, 'sub'), d.T['body'] + 4, color='cream', op=.85, spacing=1.5)
    stats = sl.get('stats') or []
    for i, (num, lab) in enumerate(stats[:4]):
        x = 60 + i * 150
        d.box(s, x, 560, 130, 40, str(num), 30, color='blue', bold=True)
        d.box(s, x, 604, 130, 16, lab, d.T['label'], color='cream', mono=True)
    d.header(s, sl.get('section', ''), sl.get('section_right', ''), page, total)

def cover_7(d, s, sl, page, total):
    """黄黑对开：左侧大标题 + 斜箭头，右侧竖排大编号"""
    d.rect(s, 0, 0, 640, 720, 'bg')
    d.rect(s, 640, 0, 640, 720, 'ink')
    d.box(s, 56, 200, 540, 90, _t(d, sl, 'title'), 76, color='cream', bold=True)
    d.box(s, 58, 310, 500, 60, _t(d, sl, 'sub'), d.T['body'] + 4, color='cream')
    for i in range(3):
        d.hr(s, 300 + i * 60, 400 + i * 60, 470 - i * 40, 'blue', 4)
    for i, (num, lab) in enumerate((sl.get('stats') or [])[:4]):
        y = 120 + i * 140
        d.box(s, 700, y, 520, 70, str(num), 64, color='blue', bold=True)
        d.box(s, 704, y + 72, 520, 18, lab, d.T['label'], color='cream', mono=True, op=.7)
    d.header(s, sl.get('section', ''), sl.get('section_right', ''), page, total)

def cover_10(d, s, sl, page, total):
    """插画风：大色块天空/地面 + 中央白卡"""
    d.rect(s, 0, 0, 1280, 720, 'bg')
    d.rect(s, 0, 520, 1280, 200, 'ink')
    d.rect(s, 190, 130, 900, 400, 'panel', radius=True)
    d.box(s, 240, 196, 800, 84, _t(d, sl, 'title'), 56, color='cream', bold=True, align=PP_ALIGN.CENTER)
    d.box(s, 240, 292, 800, 40, _t(d, sl, 'sub'), 20, color='cream', op=.85, align=PP_ALIGN.CENTER)
    d.hr(s, 420, 860, 348, 'cream', 0.8, .3)
    stats = sl.get('stats') or []
    for i, (num, lab) in enumerate(stats[:4]):
        x = 260 + i * 200
        d.box(s, x, 372, 170, 40, str(num), 30, color='cream', bold=True, align=PP_ALIGN.CENTER)
        d.box(s, x, 418, 170, 18, lab, d.T['label'], color='cream', mono=True, align=PP_ALIGN.CENTER)
    d.circle(s, 120, 60, 90, 'blue')
    d.circle(s, 1100, 400, 70, 'yellow')
    d.header(s, sl.get('section', ''), sl.get('section_right', ''), page, total)

def cover_13(d, s, sl, page, total):
    """居中标题 + 光晕 + 右侧浮动数据卡"""
    d.rect(s, 0, 0, 1280, 720, 'bg')
    d.circle(s, 900, -180, 460, 'blue')
    d.circle(s, 60, 470, 300, 'ink')
    d.rect(s, 0, 470, 1280, 250, 'bg')
    d.box(s, 120, 250, 820, 80, _t(d, sl, 'title'), 64, color='cream', bold=False, align=PP_ALIGN.CENTER)
    d.box(s, 120, 340, 820, 40, _t(d, sl, 'sub'), d.T['body'] + 2, color='cream', op=.8, align=PP_ALIGN.CENTER)
    d.rect(s, 900, 180, 260, 300, 'cream', radius=True)
    stats = sl.get('stats') or []
    for i, (num, lab) in enumerate(stats[:4]):
        d.box(s, 920, 210 + i * 66, 220, 34, f"{num}  {lab}", 22, color='cream', bold=(i == 0))
    d.header(s, sl.get('section', ''), sl.get('section_right', ''), page, total)

def cover_17(d, s, sl, page, total):
    """纸感清单：左侧细线列表，右侧四色竖块"""
    d.rect(s, 0, 0, 1280, 720, 'bg')
    d.box(s, 60, 100, 620, 80, _t(d, sl, 'title'), 52, color='cream', bold=True)
    d.box(s, 62, 190, 560, 40, _t(d, sl, 'sub'), d.T['body'], color='cream', op=.8)
    for i in range(4):
        y = 300 + i * 78
        d.hr(s, 60, 700, y, 'cream', 0.5, .25)
        d.box(s, 60, y + 8, 620, 22, f"0{i+1}  " + (_t(d, sl, 'section', 'RESEARCH')), d.T['small'], color='cream', op=.85)
    for i, c in enumerate(['blue', 'yellow', 'ink', 'cream']):
        d.rect(s, 800 + i * 110, 120, 92, 540, c)
    d.header(s, sl.get('section', ''), sl.get('section_right', ''), page, total)

def cover_21(d, s, sl, page, total):
    """大字斜排 + 金色横带"""
    d.rect(s, 0, 0, 1280, 720, 'bg')
    d.rect(s, 60, 170, 1160, 16, 'blue')
    d.box(s, 56, 210, 1100, 120, _t(d, sl, 'title'), 96, color='cream', bold=True)
    d.box(s, 60, 350, 900, 50, _t(d, sl, 'sub'), d.T['body'] + 8, color='blue')
    d.rect(s, 0, 470, 1280, 90, 'blue', op=.18)
    for i, (num, lab) in enumerate((sl.get('stats') or [])[:4]):
        d.box(s, 90 + i * 290, 492, 250, 46, f"{num} {lab}", 26, color='cream', bold=True)
    d.header(s, sl.get('section', ''), sl.get('section_right', ''), page, total)

def cover_25(d, s, sl, page, total):
    """极简黑：左上标题 + 右侧巨大数字 + 底部细条"""
    d.rect(s, 0, 0, 1280, 720, 'bg')
    d.box(s, 60, 96, 700, 90, _t(d, sl, 'title'), 72, color='cream', bold=True)
    d.box(s, 62, 200, 620, 34, _t(d, sl, 'sub'), d.T['body'], color='cream', op=.7)
    stats = sl.get('stats') or []
    big = str(stats[0][0]) if stats else ''
    if big:
        d.box(s, 860, 180, 360, 220, big, 190, color='cream', bold=True)
        d.box(s, 872, 400, 340, 24, str(stats[0][1]) if len(stats[0]) > 1 else '', 20,
              color='cream', bold=True)
    d.box(s, 872, 430, 340, 18, _t(d, sl, 'section', 'SIG'), d.T['label'], color='cream', mono=True, op=.5)
    for i, (num, lab) in enumerate((sl.get('stats') or [])[:4]):
        x = 60 + i * 140
        d.box(s, x, 600, 120, 40, str(num), 30, color='cream')
        d.box(s, x, 646, 120, 16, lab, d.T['label'], color='cream', mono=True, op=.5)
    d.hr(s, 60, 1220, 560, 'cream', 0.5, .2)
    d.header(s, sl.get('section', ''), sl.get('section_right', ''), page, total)

def cover_28(d, s, sl, page, total):
    """点阵球体：右侧点阵圆，左下标题"""
    d.rect(s, 0, 0, 1280, 720, 'bg')
    # 点阵只留疏松的轮廓（约 24 个点）：装饰是为了让位给标题，不是铺满整屏
    cx, cy, R = 900, 330, 200
    import math
    for gy in range(-R, R + 1, 76):
        for gx in range(-R, R + 1, 76):
            if gx * gx + gy * gy <= R * R:
                d.circle(s, cx + gx - 5, cy + gy - 5, 10, 'blue')
    d.box(s, 60, 430, 700, 90, _t(d, sl, 'title'), 76, color='cream', bold=True)
    d.box(s, 62, 530, 620, 40, _t(d, sl, 'sub'), d.T['body'], color='cream', op=.7)
    d.header(s, sl.get('section', ''), sl.get('section_right', ''), page, total)

def cover_32(d, s, sl, page, total):
    """米白纸 + 右侧深色卡带光晕字"""
    d.rect(s, 0, 0, 1280, 720, 'bg')
    d.box(s, 70, 130, 620, 80, _t(d, sl, 'title'), 56, color='cream', bold=False)
    d.hr(s, 72, 620, 230, 'cream', 0.75, .5)
    d.box(s, 72, 250, 560, 60, _t(d, sl, 'sub'), d.T['body'] + 2, color='cream', op=.8, spacing=1.6)
    d.rect(s, 760, 90, 440, 540, 'ink', radius=True)
    d.circle(s, 880, 230, 200, 'blue')
    d.box(s, 860, 300, 240, 60, "SIG", 44, color='cream', bold=True, align=PP_ALIGN.CENTER)
    d.box(s, 790, 560, 380, 20, _t(d, sl, 'kicker'), d.T['label'], color='cream', mono=True, op=.5)
    d.header(s, sl.get('section', ''), sl.get('section_right', ''), page, total)

def cover_36(d, s, sl, page, total):
    """浅蓝 + 右侧深卡带线框立方体"""
    d.rect(s, 0, 0, 1280, 720, 'bg')
    d.box(s, 60, 90, 640, 90, _t(d, sl, 'title'), 72, color='cream', bold=True)
    d.box(s, 62, 195, 560, 44, _t(d, sl, 'sub'), d.T['body'] + 4, color='cream', op=.85)
    d.rect(s, 760, 70, 460, 560, 'ink', radius=True)
    cx, cy, sz = 990, 300, 120
    for dx in (-sz // 2, sz // 2):
        for i in range(4):
            d.hr(s, cx + dx - sz // 2, cx + dx + sz // 2, cy - sz // 2 + i * (sz / 3), 'blue', 0.75, .6)
    for i in range(4):
        d.hr(s, cx - sz, cx + sz, cy - sz // 2 + i * (sz / 3), 'blue', 0.75, .6)
    for i, (num, lab) in enumerate((sl.get('stats') or [])[:4]):
        x = 60 + i * 170
        d.box(s, x, 560, 150, 40, str(num), 30, color='cream', bold=True)
        d.box(s, x, 604, 150, 16, lab, d.T['label'], color='cream', mono=True)
    d.header(s, sl.get('section', ''), sl.get('section_right', ''), page, total)

def cover_40(d, s, sl, page, total):
    """黑底 + 描边大标题 + 金色横带 + 圆环"""
    d.rect(s, 0, 0, 1280, 720, 'bg')
    d.box(s, 60, 90, 1160, 90, _t(d, sl, 'kicker'), 54, color='cream', bold=True)
    d.rect(s, 0, 190, 1280, 190, 'yellow')
    d.circle(s, 540, 210, 150, 'ink')
    d.circle(s, 585, 255, 60, 'bg')
    d.box(s, 60, 400, 1160, 90, _t(d, sl, 'title'), 76, color='cream', bold=True)
    d.box(s, 62, 500, 900, 34, _t(d, sl, 'sub'), d.T['body'], color='cream', op=.75)
    d.hr(s, 60, 1220, 580, 'cream', 0.5, .3)
    d.header(s, sl.get('section', ''), sl.get('section_right', ''), page, total)

def cover_44(d, s, sl, page, total):
    """白底 + 右侧紫色花朵"""
    d.rect(s, 0, 0, 1280, 720, 'bg')
    d.box(s, 66, 140, 620, 80, _t(d, sl, 'title'), 54, color='cream', bold=True)
    d.box(s, 68, 240, 560, 40, _t(d, sl, 'sub'), d.T['body'] + 2, color='cream', op=.8)
    import math
    # 一朵花就够当记忆点：花瓣收小、留白变大，别让装饰压过标题
    cx, cy = 950, 320
    for k in range(5):
        ang = math.pi * 2 * k / 5
        px = cx + int(math.cos(ang) * 72) - 46
        py = cy + int(math.sin(ang) * 72) - 46
        d.circle(s, px, py, 92, 'blue')
    d.circle(s, cx - 24, cy - 24, 48, 'yellow')
    d.hr(s, 68, 620, 560, 'cream', 0.5, .25)
    d.hr(s, 68, 1210, 650, 'cream', 0.5, .25)
    d.box(s, 68, 660, 900, 18, _t(d, sl, 'kicker', '01 / 10'), d.T['label'], color='cream', mono=True, op=.5)
    d.header(s, sl.get('section', ''), sl.get('section_right', ''), page, total)

COVERS = {
    '1': cover_1, '2': cover_2, '3': cover_3, '4': cover_4, '7': cover_7,
    '10': cover_10, '13': cover_13, '17': cover_17, '21': cover_21, '25': cover_25,
    '28': cover_28, '32': cover_32, '36': cover_36, '40': cover_40, '44': cover_44,
}

def render_cover(d, s, sl, page, total):
    code = str((d.t.get('tpl') or '')).strip()
    fn = COVERS.get(code)
    if fn:
        fn(d, s, sl, page, total)
        return True
    return False


# ==================== 正文版式：5 个族 ====================
def _head(d, s, sl, page, total, right=''):
    d.rect(s, 0, 0, 1280, 720, 'bg')
    title = _t(d, sl, 'title')
    # 标题尺度跟通用版式统一（都用 h1 + 同样的收缩规则），否则同一份稿里标题忽大忽小
    h1 = d.fit_pt(title, 900, d.T['h1'], .92)
    per = max(1, int(900 / (h1 / 0.75)))
    lines = max(1, math.ceil(len(title) / per)) if title else 1
    th = lines * h1 * 1.30
    d.box(s, 83, 78, 900, th + 6, title, h1, color='cream', bold=True, spacing=1.08)
    d._head_bottom = 84 + th
    if sl.get('sub'):
        d.box(s, 85, d._head_bottom + 10, 820, 26, sl['sub'], d.T['small'] + 2, color='cream', op=.8)
        d._head_bottom += 34
    d.header(s, sl.get('section', ''), sl.get('section_right', right), page, total)

def _rows_A(d, s, items, top=210, bottom=650):
    """A 技术清单：左侧序号，标题与描述同排，细线分隔"""
    n = len(items)
    top = max(200, getattr(d, '_head_bottom', 118) + 26)
    rh = min((bottom - top) / max(n, 1), 92)
    if n * rh < bottom - top - 40:
        rh = (bottom - top) / max(n, 1)
    for k, it in enumerate(items):
        y = top + k * rh
        d.box(s, 83, y + 6, 60, 18, f"{k+1:02d}", d.T['label'], color='blue', mono=True, bold=True)
        d.box(s, 165, y + 2, 620, 26, it['title'], d.T['h3'] + 2, color='cream', bold=True)
        if it.get('desc'):
            d.box(s, 810, y + 6, 390, 24, it['desc'], d.T['small'], color='cream', op=.75,
                  align=PP_ALIGN.RIGHT)
        d.hr(s, 83, 1203, y + rh - 8, 'cream', 0.5, .25)

def _rows_B(d, s, items, top=205, bottom=650):
    """B 海报序号：巨大序号 + 右侧文字，强调节奏"""
    n = len(items); rh = (bottom - top) / max(n, 1)
    for k, it in enumerate(items):
        y = top + k * rh
        d.box(s, 83, y - 6, 120, rh * .8, f"{k+1}", min(72, rh * .95), color='blue', bold=True)
        if rh < 70:
            # 条数多、行高被压扁时改成「标题左、说明右」同一行
            d.box(s, 230, y + 4, 520, 30, it['title'], d.T['h3'] + 2, color='cream', bold=True)
            if it.get('desc'):
                d.box(s, 770, y + 10, 430, 26, it['desc'], d.T['small'], color='cream', op=.8,
                      align=PP_ALIGN.RIGHT)
        else:
            d.box(s, 230, y + 10, 620, 30, it['title'], d.T['h3'] + 4, color='cream', bold=True)
            if it.get('desc'):
                d.box(s, 232, y + 44, 700, 30, it['desc'], d.T['small'], color='cream', op=.8)
        d.hr(s, 230, 1203, y + rh - 10, 'cream', 0.5, .22)

def _rows_C(d, s, items, top=200, bottom=652):
    """C 网格卡：带顶部色条的卡片，2~3 列"""
    n = len(items); cols = 2 if n <= 4 else 3
    rows = math.ceil(n / cols)
    gap = 22
    cw = (1120 - (cols - 1) * gap) / cols
    ch = (bottom - top - (rows - 1) * gap) / max(rows, 1)
    for k, it in enumerate(items):
        r, c = divmod(k, cols)
        x = 83 + c * (cw + gap); y = top + r * (ch + gap)
        d.rect(s, x, y, cw, ch, 'panel', radius=True)
        d.rect(s, x, y, cw, 8, 'blue' if k % 2 == 0 else 'yellow')
        d.box(s, x + 22, y + 26, cw - 44, 26, it['title'], d.T['h3'], color='cream', bold=True)
        if it.get('desc'):
            d.box(s, x + 22, y + 62, cw - 44, ch - 88, it['desc'], d.T['small'], color='cream', op=.8,
                  spacing=1.4)

def _rows_D(d, s, items, top=196, bottom=652):
    """D 通栏条带：交替深浅整行，适合架构/流程"""
    n = len(items); rh = (bottom - top) / max(n, 1)
    y0 = top
    for k, it in enumerate(items):
        y = top + k * rh
        dark = (k % 2 == 1)
        d.rect(s, 70, y + 3, 1140, rh - 8, 'ink' if dark else 'panel',
               op=1.0, radius=True)
        fg = 'panel' if dark else 'cream'
        d.box(s, 96, y + 14, 70, 18, f"{k+1:02d}", d.T['label'], color=fg, mono=True, bold=True)
        d.box(s, 180, y + 10, 460, 30, it['title'], d.T['h3'] + 2, color=fg, bold=True)
        if it.get('desc'):
            d.box(s, 660, y + 16, 520, 26, it['desc'], d.T['small'], color=fg, op=.85)
    d.hr(s, 70, 1210, min(bottom, y0 + n * rh - 4), 'cream', 0.8, .3)

def _rows_E(d, s, items, top=190, bottom=652):
    """E 左索引：左侧章节索引栏，右侧内容块"""
    n = len(items)
    for k in range(n):
        y = top + k * 52
        d.box(s, 83, y, 200, 22, f"0{k+1}", d.T['small'], color='cream', op=.45, mono=True)
        if k < n - 1:
            d.hr(s, 83, 283, y + 40, 'cream', 0.5, .18)
    rh = (bottom - top) / max(n, 1)
    for k, it in enumerate(items):
        y = top + k * rh
        d.box(s, 330, y + 6, 860, 30, it['title'], d.T['h3'] + 4, color='cream', bold=True)
        if it.get('desc'):
            d.box(s, 332, y + 44, 820, rh - 60, it['desc'], d.T['small'], color='cream', op=.8,
                  spacing=1.45)

FAMILY = {
    '1': 'B', '2': 'A', '3': 'C', '4': 'C', '7': 'B', '10': 'D', '13': 'E',
    '17': 'A', '21': 'B', '25': 'B', '28': 'D', '32': 'A', '36': 'D', '40': 'D', '44': 'E',
}
ROWS = {'A': _rows_A, 'B': _rows_B, 'C': _rows_C, 'D': _rows_D, 'E': _rows_E}

def render_rows(d, s, sl, page, total, code):
    fam = FAMILY.get(str(code))
    if not fam:
        return False
    _head(d, s, sl, page, total, 'POINTS')
    ROWS[fam](d, s, sl['items'], top=max(196, getattr(d, '_head_bottom', 120) + 20))
    return True

# ---------------- 数据页：5 族 ----------------


def _data_A(d, s, items, top=236, bottom=648, x0=83, x1=1203):
    """技术表：等宽栏，顶部细线 + 大数字 + 说明"""
    n = len(items); cw = (x1 - x0) / max(n, 1)
    for k, it in enumerate(items):
        x = x0 + k * cw
        d.hr(s, x, x + cw - 28, top - 12, 'cream', 0.8, .45)
        d.box(s, x, top, cw - 28, 74, it.get('value', ''), 54, color='blue', bold=True)
        d.box(s, x, top + 78, cw - 28, 21, it.get('unit', ''), d.T['label'],
              color='cream', mono=True, op=.75)
        d.box(s, x, top + 100, cw - 28, 21, it.get('label', ''), d.T['label'],
              color='cream', mono=True, bold=True)
        if it.get('note'):
            d.box(s, x, top + 124, cw - 28, 62, it['note'], 14, color='cream', op=.75, spacing=1.35)
    d.hr(s, x0, x1, bottom, 'cream', 0.8, .35)


def _data_B(d, s, items, top=228, bottom=648, x0=83, x1=1203):
    """海报数字：巨号数字 + 侧标"""
    n = len(items)
    one_row = n <= 3
    rows = 1 if one_row else 2
    cols = n if one_row else math.ceil(n / 2)
    cw = (x1 - x0) / max(cols, 1); rh = (bottom - top) / rows
    for k, it in enumerate(items):
        r, c = divmod(k, cols)
        x = x0 + c * cw; y = top + r * rh
        d.rect(s, x, y + 30, 14, 14, 'blue')
        d.box(s, x + 26, y, cw - 56, 96, it.get('value', ''), 92, color='blue', bold=True)
        d.box(s, x + 26, y + 92, cw - 56, 26, it.get('label', ''), 20, color='cream', bold=True)
        if it.get('note'):
            d.box(s, x + 26, y + 124, cw - 66, 46, it['note'], 14, color='cream', op=.72, spacing=1.3)


def _data_C(d, s, items, top=226, bottom=650, x0=83, x1=1203):
    """指标卡：带顶部色条的卡片网格"""
    n = len(items); cols = 2 if n <= 4 else 3
    rows = math.ceil(n / cols); gap = 20
    cw = ((x1 - x0) - (cols - 1) * gap) / cols
    ch = min(210, ((bottom - top) - (rows - 1) * gap) / max(rows, 1))
    ch = max(96, (int(ch) // 4) * 4)          # 吸到 4px 网格，免得卡片高度和文字高度打架
    for k, it in enumerate(items):
        r, c = divmod(k, cols)
        x = x0 + c * (cw + gap); y = top + r * (ch + gap)
        d.rect(s, x, y, cw, ch, 'panel', radius=True)
        d.rect(s, x, y, cw, 6, 'blue' if k % 2 == 0 else 'yellow')
        d.box(s, x + 22, y + 18, cw * .6, 78, it.get('value', ''), 52, color='blue', bold=True)
        d.box(s, x + 22, y + 96, cw - 44, 24, it.get('label', ''), 16, color='cream', bold=True)
        if it.get('note'):
            d.box(s, x + 22, y + 124, cw - 44, max(ch - 140, 22), it['note'], 14, color='cream',
                  op=.72, spacing=1.3)


def _data_D(d, s, items, top=216, bottom=650, x0=70, x1=1210):
    """通栏指标：左大数右说明，行线分隔"""
    n = len(items); rh = (bottom - top) / max(n, 1)
    for k, it in enumerate(items):
        y = top + k * rh
        d.rect(s, x0, y + 2, x1 - x0, rh - 8, 'ink' if k % 2 else 'panel', op=1.0, radius=True)
        fg = 'panel' if k % 2 else 'cream'
        d.box(s, x0 + 26, y + rh * .18, 190, rh * .55, it.get('value', ''), 58, color=fg, bold=True)
        d.box(s, x0 + 230, y + rh * .22, 300, 26, it.get('label', ''), 21, color=fg, bold=True)
        if it.get('note'):
            d.box(s, x0 + 540, y + rh * .25, 590, 28, it['note'], 14.5, color=fg, op=.85)
    d.hr(s, x0, x1, bottom, 'cream', 0.8, .3)


def _data_E(d, s, items, top=222, bottom=648, x0=83, x1=1203):
    """索引式指标：左侧编号栏，右侧数值 + 注解"""
    n = len(items)
    rh = (bottom - top) / max(n, 1)
    for k, it in enumerate(items):
        y = top + k * rh
        d.box(s, x0, y + 8, 60, 20, f"0{k+1}", d.T['label'], color='cream', mono=True, op=.55)
        d.box(s, 320, y + 2, 220, 56, it.get('value', ''), 44, color='blue', bold=True)
        d.box(s, 560, y + 8, 240, 22, it.get('label', ''), 21, color='cream', bold=True)
        if it.get('note'):
            d.box(s, 560, y + 34, 640, 22, it['note'], 14.5, color='cream', op=.75)
        d.hr(s, 320, x1, y + rh - 10, 'cream', 0.5, .22)


DATA = {'A': _data_A, 'B': _data_B, 'C': _data_C, 'D': _data_D, 'E': _data_E}


def render_data(d, s, sl, page, total, code):
    fam = FAMILY.get(str(code))
    if not fam:
        return False
    _head(d, s, sl, page, total, 'METRICS')
    y = getattr(d, '_head_bottom', 176) + 8
    if sl.get('lead'):
        d.box(s, 85, y, 1000, 26, sl['lead'], 14.5, color='cream', op=.72)
        y += 32
    DATA[fam](d, s, sl['items'], top=max(206, y + 10))
    if sl.get('footnote'):
        d.box(s, 85, 660, 1000, 20, sl['footnote'], 14, color='cream', op=.6)
    return True


# ---------------- 架构页：5 族 ----------------


def _layers_A(d, s, items, top=200, bottom=650, x0=83, x1=1203):
    """技术清单：编号 + 层名 + 右侧说明，细线分隔"""
    n = len(items); rh = (bottom - top) / max(n, 1)
    for k, it in enumerate(items):
        y = top + k * rh
        d.box(s, x0, y + 8, 60, 20, f"0{k+1}", d.T['label'], color='cream', mono=True, op=.6)
        d.box(s, 165, y + 4, 300, 28, it['title'], 26, color='cream', bold=True)
        if it.get('desc'):
            d.box(s, 490, y + 10, 700, 26, it['desc'], 14.5, color='cream', op=.78)
        d.hr(s, x0, x1, y + rh - 8, 'cream', 0.5, .28)


def _layers_B(d, s, items, top=200, bottom=650, x0=70, x1=1210):
    """彩色横条：每层一条，色带轮转"""
    n = len(items); rh = (bottom - top) / max(n, 1)
    cycle = ['blue', 'ink', 'panel']
    for k, it in enumerate(items):
        y = top + k * rh
        c = cycle[k % 3]
        d.rect(s, x0, y + 2, x1 - x0, rh - 10, c, op=1.0, radius=True)
        fg = 'panel' if c == 'ink' else 'cream'
        d.box(s, x0 + 26, y + 10, 60, 20, f"0{k+1}", d.T['label'], color=fg, mono=True, op=.6)
        d.box(s, x0 + 96, y + 6, 280, 30, it['title'], 28, color=fg, bold=True)
        if it.get('desc'):
            d.box(s, x0 + 400, y + 12, 700, 26, it['desc'], 14.5, color=fg, op=.8)


def _layers_C(d, s, items, top=198, bottom=650, x0=83, x1=1203):
    """卡片堆叠：每层一张卡，左侧色块"""
    n = len(items); gap = 10
    rh = ((bottom - top) - (n - 1) * gap) / max(n, 1)
    for k, it in enumerate(items):
        y = top + k * (rh + gap)
        d.rect(s, x0, y, x1 - x0, rh, 'panel', radius=True)
        d.rect(s, x0, y, 8, rh, 'blue' if k % 2 == 0 else 'yellow')
        d.box(s, x0 + 30, y + rh * .2, 60, 20, f"0{k+1}", d.T['label'], color='cream', mono=True, op=.55)
        d.box(s, x0 + 100, y + rh * .18, 300, 28, it['title'], 26, color='cream', bold=True)
        if it.get('desc'):
            d.box(s, x0 + 430, y + rh * .24, 660, 26, it['desc'], 14.5, color='cream', op=.78)


def _layers_D(d, s, items, top=196, bottom=652, x0=70, x1=1210):
    """全宽条带：深浅交替，层名 + 右侧说明"""
    n = len(items); rh = (bottom - top) / max(n, 1)
    for k, it in enumerate(items):
        y = top + k * rh
        dark = (k % 2 == 1)
        d.rect(s, x0, y + 3, x1 - x0, rh - 8, 'ink' if dark else 'panel', op=1.0, radius=True)
        fg = 'panel' if dark else 'cream'
        d.box(s, x0 + 26, y + 14, 60, 20, f"0{k+1}", d.T['label'], color=fg, mono=True, op=.6)
        d.box(s, x0 + 110, y + 10, 320, 30, it['title'], 28, color=fg, bold=True)
        if it.get('desc'):
            d.box(s, x0 + 470, y + 16, 640, 26, it['desc'], 14.5, color=fg, op=.82,
                  align=PP_ALIGN.RIGHT)
    d.hr(s, x0, x1, bottom, 'cream', 0.8, .3)


def _layers_E(d, s, items, top=196, bottom=650, x0=83, x1=1203):
    """左右分栏：左侧层名索引，右侧说明"""
    n = len(items); rh = (bottom - top) / max(n, 1)
    for k, it in enumerate(items):
        y = top + k * rh
        d.box(s, x0, y + 8, 40, 20, f"0{k+1}", d.T['label'], color='cream', mono=True, op=.5)
        d.box(s, x0 + 46, y + 4, 240, 30, it['title'], 26,
              color='cream', bold=True, op=1.0 if k == 0 else .55)
        if k < n - 1:
            d.hr(s, x0, 360, y + rh - 8, 'cream', 0.5, .18)
    d.rect(s, 380, top - 6, 1, bottom - top + 6, 'cream', op=.2)
    for k, it in enumerate(items):
        y = top + k * rh
        if it.get('desc'):
            d.box(s, 410, y + 6, 760, rh - 16, it['desc'], 15, color='cream', op=.8 if k else 1.0,
                  spacing=1.4)


LAYERS = {'A': _layers_A, 'B': _layers_B, 'C': _layers_C, 'D': _layers_D, 'E': _layers_E}


def render_layers(d, s, sl, page, total, code):
    fam = FAMILY.get(str(code))
    if not fam:
        return False
    _head(d, s, sl, page, total, 'ARCHITECTURE')
    LAYERS[fam](d, s, sl['items'], top=max(190, getattr(d, '_head_bottom', 120) + 18))
    return True


FAMILY_INSTALLED = {'1', '2', '3', '4', '7', '10', '13', '17', '21', '25', '28', '32', '36', '40', '44'}
