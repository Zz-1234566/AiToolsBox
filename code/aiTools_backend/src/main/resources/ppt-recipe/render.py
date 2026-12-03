"""受控 JSON -> PPTX，按 recipe 排版（3 号主题）。
结构：deck JSON -> 分页规划 -> 每页选 recipe -> 原生渲染
"""
import json, math, sys, copy, os, re
try:
    import tpl_layouts
except Exception:
    tpl_layouts = None
from pptx import Presentation
from pptx.util import Inches, Pt, Emu
from pptx.dml.color import RGBColor
from pptx.enum.text import PP_ALIGN, MSO_ANCHOR, MSO_AUTO_SIZE
from pptx.enum.shapes import MSO_SHAPE, MSO_CONNECTOR
from pptx.oxml.ns import qn

W_PX, H_PX = 1280, 720
PX = 13.333 / W_PX

def rgb(h): 
    h=h.lstrip('#'); return RGBColor(int(h[0:2],16), int(h[2:4],16), int(h[4:6],16))



FIXES = []   # 本轮自动修复记录（结构兜底 / 降级），跑完打印

GRID = 4   # 版面网格：所有坐标吸到 4px，避免 83/85、230/232 这种肉眼可见的对不齐


def _g(v):
    """坐标吸格：细小元素（线条、点）不参与，避免把 1px 规则吸没。"""
    if v is None or v < 6:
        return v
    return float(round(v / GRID) * GRID)

_TITLE_KEYS = ('name', 'phase', 'stage', 'step', 'heading', 'text', 'key', 'what', 'event', 'task', 'item')


# 模型并不总是写 items：这些键都当条目列表用（cards/points 最常见）
_ITEM_KEYS = ('items', 'cards', 'points', 'bullets', 'entries', 'list', 'lines', 'steps', 'rows')


def _pick_items(sl):
    for k in _ITEM_KEYS:
        v = sl.get(k)
        if isinstance(v, list) and v:
            return v
    return None


def normalize_slide(sl):
    """模型偶尔换个字段名（phase/name…）：统一补成 title/desc，别让版式 KeyError。"""
    if not isinstance(sl.get('items'), list) or not sl.get('items'):
        picked = _pick_items(sl)
        if picked is not None:
            sl['items'] = picked
    items = sl.get('items')
    if not isinstance(items, list):
        return sl
    if str(sl.get('type')) == 'table':
        # 模型爱写 rows（首行表头）：先摊成 headers + items[].cells
        if not items and isinstance(sl.get('rows'), list) and sl['rows']:
            rows = sl['rows']
            if all(isinstance(r, list) for r in rows):
                if not sl.get('headers'):
                    sl['headers'] = [str(c) for c in rows[0]]
                items = [{'cells': [str(c) for c in r]} for r in rows[1:]]
                sl['items'] = items
        heads = sl.get('headers') or sl.get('columns')
        if isinstance(heads, list) and heads:
            sl['headers'] = [str(h) for h in heads]
        ncol = len(sl.get('headers') or [])
        for it in items:
            if not isinstance(it, dict) or it.get('cells'):
                continue
            cells = [it.get(k) for k in ('title', 'label', 'desc', 'note', 'value')]
            cells = [('' if c is None else str(c)) for c in cells if c is not None]
            it['cells'] = cells[:ncol] if ncol else cells
    if not items:
        raw = sl.get('text') or sl.get('content') or sl.get('body')
        if isinstance(raw, str) and raw.strip():
            parts = [x.strip(' -•·\t') for x in re.split(r'[\n；;]+', raw) if x.strip(' -•·\t')]
            if len(parts) >= 2:
                sl['items'] = [{'title': x} for x in parts]
                items = sl['items']
    if str(sl.get('type')) == 'table':
        # 单元格可能是数字/None/嵌套列表，统一成字符串；条目本身也可能是 list 或标量
        norm = []
        for it in items:
            if isinstance(it, dict):
                cells = it.get('cells')
                if not isinstance(cells, list) or not cells:
                    cells = [v for k, v in it.items() if k != 'cells']
                it['cells'] = ['' if c is None else str(c) for c in cells]
                norm.append(it)
            elif isinstance(it, (list, tuple)):
                norm.append({'cells': ['' if c is None else str(c) for c in it]})
            else:
                norm.append({'cells': [str(it)]})
        sl['items'] = norm
        if sl.get('headers') is not None and not isinstance(sl['headers'], list):
            sl['headers'] = [str(sl['headers'])]

    for it in items:
        if not isinstance(it, dict):
            continue
        if not it.get('title'):
            for k in _TITLE_KEYS:
                if it.get(k):
                    it['title'] = it[k]
                    break
        if not it.get('label') and it.get('date'):
            it['label'] = it['date']          # 时间线：date 就是轴上的标签
        if not it.get('desc'):
            for k in ('note', 'detail', 'body', 'content', 'description', 'text', 'value'):
                if it.get(k):
                    it['desc'] = it[k]
                    break
        if not it.get('title') and it.get('desc'):
            it['title'] = it['desc']          # 只剩一句话时，别让整页渲染不出来
            it['desc'] = ''
    return sl


def _lum(c):
    def f(v):
        v = v / 255.0
        return v / 12.92 if v <= .03928 else ((v + .055) / 1.055) ** 2.4
    return .2126 * f(c[0]) + .7152 * f(c[1]) + .0722 * f(c[2])


def _ratio(a, b):
    la, lb = _lum(a), _lum(b)
    return (max(la, lb) + .05) / (min(la, lb) + .05)


class Deck:
    def __init__(self, theme, recipes):
        self.t = theme; self.r = recipes
        self.prs = Presentation(); self.prs.slide_width=Inches(13.333); self.prs.slide_height=Inches(7.5)
        self.T = theme['type']; self.C = {k: rgb(v) for k,v in theme['colors'].items()}
        self.F = theme['fonts']; self.L = theme['layout']
        self.STYLE = theme.get('style') or {}
        if 'onblock' not in theme['colors']:
            ink = self.C['ink']
            light_ink = (0.2126 * ink[0] + 0.7152 * ink[1] + 0.0722 * ink[2]) > 128
            self.C['onblock'] = rgb('#111111' if light_ink else '#F2F2F0')
        # 面板色：模板里「卡片底色」和「页面文字色」是两回事，缺省回落到 cream
        if 'panel' in theme['colors']:
            self.C['panel'] = self.C['panel']
        self._blocks = []   # (x,y,w,h,rgb) 画过的色块，按 z 序

    # ---------- primitives ----------
    def _safe_color(self, x, y, w, h, color, pt):
        """字压在什么色块上就用能读的字色：宁可牺牲点缀色，不留隐形文字。"""
        cx, cy = x + w / 2, y + h / 2
        under = None
        for bx, by, bw, bh, rgb in self._blocks:
            if bx <= cx <= bx + bw and by <= cy <= by + bh:
                under = rgb
        if under is None:
            return color
        want = 3.0 if pt >= 18 else 4.5
        cur = self.C.get(color)
        if cur is not None and _ratio(cur, under) >= want:
            return color
        for alt in ('cream', 'onblock', 'panel', 'white', 'ink', 'bg'):
            c = self.C.get(alt)
            if c is not None and _ratio(c, under) >= want:
                return alt
        return color

    def box(self, s, x, y, w, h, txt, pt, color='ink', bold=False, mono=False,
            align=PP_ALIGN.LEFT, op=1.0, spacing=0, anchor=MSO_ANCHOR.TOP, wrap=True):
        color = self._safe_color(x, y, w, h, color, pt)
        # 版面按条数算高度时可能算成负数：PowerPoint 会直接判定文件损坏，必须夹住
        w = max(w, 4.0); h = max(h, 4.0)
        x, y, w, h = _g(x), _g(y), _g(w), _g(h)
        tb = s.shapes.add_textbox(Inches(x*PX), Inches(y*PX), Inches(w*PX), Inches(h*PX))
        tf = tb.text_frame; tf.word_wrap = wrap; tf.auto_size = MSO_AUTO_SIZE.NONE
        tf.margin_left=tf.margin_right=tf.margin_top=tf.margin_bottom=0
        tf.vertical_anchor = anchor
        p = tf.paragraphs[0]; p.alignment = align
        if spacing: p.line_spacing = spacing
        r = p.add_run(); r.text = txt
        f = r.font; f.size = Pt(pt*0.75); f.bold = bold
        f.name = self.F['mono'] if mono else self.F['display']
        f.color.rgb = self.C[color]
        rPr = r._r.get_or_add_rPr()
        ea = rPr.find(qn('a:ea'))
        if ea is None:
            ea = rPr.makeelement(qn('a:ea'), {}); rPr.find(qn('a:latin')).addnext(ea)
        ea_face = self.F.get('display_cjk') or self.F['body']
        ea.set('typeface', (self.F['mono'] if mono else (ea_face if bold else self.F['body'])))
        if op < 1:
            clr = rPr.find(qn('a:solidFill')).find(qn('a:srgbClr'))
            clr.append(clr.makeelement(qn('a:alpha'), {'val': str(int(op*100000))}))
        return tb

    def rect(self, s, x, y, w, h, color, op=1.0, radius=False):
        x, y, w, h = _g(x), _g(y), _g(w), _g(h)
        w = max(w, 1.0); h = max(h, 1.0)
        # 模板风格：卡片底色（panel）、描边、位移阴影、圆角
        paint = 'panel' if (color == 'cream' and 'panel' in self.C) else color
        r = self.STYLE.get('radius', 0) or 0
        use_round = radius or r > 0
        if self.STYLE.get('shadow') and op >= 1.0:
            off = 6
            bg = s.shapes.add_shape(MSO_SHAPE.RECTANGLE, Inches((x+off)*PX), Inches((y+off)*PX),
                                    Inches(w*PX), Inches(h*PX))
            bg.fill.solid(); bg.fill.fore_color.rgb = self.C['ink']
            bg.line.fill.background(); bg.shadow.inherit = False
        shp = s.shapes.add_shape(MSO_SHAPE.ROUNDED_RECTANGLE if use_round else MSO_SHAPE.RECTANGLE,
                                 Inches(x*PX), Inches(y*PX), Inches(w*PX), Inches(h*PX))
        shp.fill.solid(); shp.fill.fore_color.rgb = self.C[paint]
        bw = self.STYLE.get('border', 0) or 0
        if bw > 0:
            shp.line.color.rgb = self.C['ink']; shp.line.width = Pt(bw)
        else:
            shp.line.fill.background()
        shp.shadow.inherit = False
        self._blocks.append((x, y, w, h, self.C[paint]))
        if op < 1:
            srgb = shp.fill.fore_color._xFill.find(qn('a:srgbClr'))
            srgb.append(srgb.makeelement(qn('a:alpha'), {'val': str(int(op*100000))}))
        return shp

    def circle(self, s, x, y, d, color):
        x, y, d = _g(x), _g(y), _g(d)
        shp = s.shapes.add_shape(MSO_SHAPE.OVAL, Inches(x*PX), Inches(y*PX), Inches(d*PX), Inches(d*PX))
        shp.fill.solid(); shp.fill.fore_color.rgb = self.C[color]
        shp.line.fill.background(); shp.shadow.inherit = False
        self._blocks.append((x, y, d, d, self.C[color]))
        return shp

    def hr(self, s, x1, x2, y, color='ink', width=0.75, op=1.0):
        x1, x2, y = _g(x1), _g(x2), _g(y)
        ln = s.shapes.add_connector(MSO_CONNECTOR.STRAIGHT, Inches(x1*PX), Inches(y*PX), Inches(x2*PX), Inches(y*PX))
        ln.line.color.rgb = self.C[color]; ln.line.width = Pt(width)
        return ln

    def new(self):
        return self.prs.slides.add_slide(self.prs.slide_layouts[6])

    @staticmethod
    def fit_pt(text, width_px, base_pt, cjk_ratio=1.0):
        if not text: return base_pt
        floor = base_pt * 0.78
        pts = base_pt
        while pts > floor and len(text) * (pts / 0.75) * cjk_ratio > width_px:
            pts -= 2
        return pts

    def header(self, s, left, right, page, total):
        if getattr(self, '_cont', False) and left:
            left = f"{left}（续）"

        if left and left.strip().isdigit():
            # 模型常只给「01」：自动补成「01 · 章节名」，导航才有效
            tail = (getattr(self, '_section_name', '') or '').strip()
            if tail:
                left = f"{left.strip()} · {tail}"
        self.box(s, self.L['margin_x'], 56, 460, 14, left, self.T['label'], color='cream', op=.92, mono=True)
        self.box(s, 940, 56, 257, 14, right, self.T['label'], color='cream', op=.92, mono=True, align=PP_ALIGN.RIGHT)
        self.box(s, self.L['margin_x'], self.L['footer_y'], 320, 14, "SIG · 智汇工具箱", 10, color='cream', op=.85, mono=True)
        self.box(s, 1080, self.L['footer_y'], 117, 14, f"{page:02d} / {total:02d}", 10, color='cream', op=.85, mono=True, align=PP_ALIGN.RIGHT)

    # ---------- planning ----------
    def plan(self, slides):
        out = []
        for sl in slides:
            t = sl['type']
            if t in ('cover','closing'):
                out.append(sl); continue
            items = sl.get('items', [])
            if t == 'cards':
                chunks = self.chunk(items, 9)
                for i, ch in enumerate(chunks):
                    out.append({**sl, 'items': ch, 'cont': i > 0})
            elif t == 'list':
                chunks = self.chunk(items, 7)
                for i, ch in enumerate(chunks):
                    out.append({**sl, 'items': ch, 'cont': i > 0})
            elif t == 'compare':
                chunks = self.chunk(items, 3)
                for i, ch in enumerate(chunks):
                    out.append({**sl, 'items': ch, 'cont': i > 0})
            elif t == 'timeline':
                chunks = self.chunk(items, 9)
                for i, ch in enumerate(chunks):
                    out.append({**sl, 'items': ch, 'cont': i > 0})
            elif t == 'data':
                chunks = self.chunk(items, 4)
                for i, ch in enumerate(chunks):
                    out.append({**sl, 'items': ch, 'cont': i > 0})
            elif t == 'table':
                chunks = self.chunk(items, 8)
                for i, ch in enumerate(chunks):
                    out.append({**sl, 'items': ch, 'cont': i > 0})
            elif t == 'layers':
                chunks = self.chunk(items, 5)
                for i, ch in enumerate(chunks):
                    out.append({**sl, 'items': ch, 'cont': i > 0})
            else:
                out.append(sl)
        return out

    @staticmethod
    def chunk(items, n):
        """按容量分页，但页数均分，避免最后一页只剩 1 条。"""
        if not items: return [[]]
        pages = math.ceil(len(items) / n)
        per = math.ceil(len(items) / pages) if pages else n
        return [items[i:i+per] for i in range(0, len(items), per)]

    def recipe_for(self, slide):
        t = slide['type']; n = len(slide.get('items', []))
        if t == 'cards':
            for key in (f"cards_{n}", "cards_9"):
                if key in self.r and self.r[key]['capacity']['max'] >= n: return key, self.r[key]
            return "cards_9", self.r['cards_9']
        if t == 'list':   return "list_7", self.r['list_7']
        if t == 'layers': return "layers_5", self.r['layers_5']
        if t == 'compare':
            k = f"compare_{min(max(n,2),3)}"
            return k, self.r[k]
        if t == 'timeline':
            k = 'timeline_h' if n <= 6 else 'timeline_v'
            return k, self.r[k]
        if t == 'table':  return "table_8", self.r['table_8']
        if t == 'data':   return "data_4", self.r['data_4']
        if t == 'quote':  return "quote", self.r['quote']
        return t, self.r.get(t, {})

    # ---------- renderers ----------
    def cover(self, sl, page, total):
        s = self.new()
        split = self.L.get('cover_split', 820)
        self.rect(s, 0, 0, split, 720, 'bg')
        self.rect(s, split, 0, 1280-split, 460, 'blue')
        self.rect(s, split, 460, 1280-split, 260, 'ink')
        self.circle(s, split+110, 250, 240, 'cream')       # 半圆
        for i, hh in enumerate((150, 210, 280, 340)):
            self.rect(s, split+80 + i*78, 640-hh, 44, hh, ['bg','cream','yellow','white'][i])
        self.box(s, 83, 92, 560, 16, sl.get('kicker','// 本科毕业设计'), self.T['label'], color='cream', op=.9, mono=True)
        lines = sl.get('title', '').split('\n')
        tt = lines[0] if lines else ''
        self.box(s, 83, 128, split-110, 120, tt, 92, color='cream', bold=True, spacing=0.95)
        if sl.get('sub'):
            self.box(s, 83, 300, 640, 74, sl['sub'], self.T['body']+1, color='cream', op=.95, spacing=1.5)
        stats = sl.get('stats', [])
        if stats:
            self.hr(s, 83, split-20, 452, 'cream', 1.0, .5)
            cw = 179
            for i, (num, lab) in enumerate(stats[:4]):
                self.box(s, 83 + i*cw, 470, cw-20, 46, str(num), 30, color='cream', bold=True)
                self.box(s, 83 + i*cw, 518, cw-20, 14, lab, self.T['label'], color='cream', op=.85, mono=True)
        meta = sl.get('meta', [])
        if meta:
            for i, (k, v) in enumerate(meta[:4]):
                self.box(s, 83 + i*180, 634, 170, 15, k, 13.5, color='cream', op=.78, mono=True)
                self.box(s, 83 + i*180, 655, 170, 18, v, 14, color='cream', op=.95)
        self.header(s, sl.get('section',''), sl.get('section_right','THESIS PROPOSAL'), page, total)


    # ---------- 配色 ----------
    def fg_on(self, token='bg'):
        """在 ink / cream 之间选对比度更高的那个，避免浅底上写米白字（QA 会判 3.5）"""
        bg = self.C.get(token) if token else self.C.get('bg')
        if bg is None:
            return 'cream'

        def _lum(c):
            def f(v):
                v = v / 255
                return v / 12.92 if v <= 0.03928 else ((v + 0.055) / 1.055) ** 2.4
            return 0.2126 * f(c[0]) + 0.7152 * f(c[1]) + 0.0722 * f(c[2])

        def _ratio(a, b):
            la, lb = _lum(a), _lum(b)
            hi, lo = max(la, lb), min(la, lb)
            return (hi + 0.05) / (lo + 0.05)

        return 'ink' if _ratio(self.C['ink'], bg) >= _ratio(self.C['cream'], bg) else 'cream'

    def closing(self, sl, page, total):
        s = self.new()
        self.rect(s, 0, 0, 1280, 720, 'bg')
        # 底色浅的主题上「米白字」读不清（对比度 3.5）：按背景亮度自动选文字色
        def _lum(c):
            def f(v):
                v = v / 255
                return v / 12.92 if v <= 0.03928 else ((v + 0.055) / 1.055) ** 2.4
            return 0.2126 * f(c[0]) + 0.7152 * f(c[1]) + 0.0722 * f(c[2])

        def _ratio(a, b):
            la, lb = _lum(a), _lum(b)
            hi, lo = max(la, lb), min(la, lb)
            return (hi + 0.05) / (lo + 0.05)

        bg = self.C.get('bg')
        # 直接比两种文字色的对比度，谁高用谁（浅底用墨色、深底用米白，红底这种取墨色更清楚）
        fg = 'ink' if (bg is None or _ratio(self.C['ink'], bg) >= _ratio(self.C['cream'], bg)) else 'cream'
        self.circle(s, 1000, -160, 480, 'blue')
        if (self.STYLE.get('border', 0) or 0) == 0:
            self.rect(s, 0, 600, 1280, 120, 'ink')
        else:
            self.hr(s, 83, 1203, 600, 'cream', 0.8, .5)
        title = sl.get('title','谢谢观看')
        pt = self.fit_pt(title, 1000, 118, .95)
        per_line = max(1, int(1000 / (pt / 0.75)))
        lines = math.ceil(len(title) / per_line)
        th = lines * pt * 1.32
        top = 300 - th / 2
        self.box(s, 83, top, 1050, th + 20, title, pt, color=fg, bold=True, spacing=1.12)
        self.box(s, 87, top + th + 18, 820, 34, sl.get('sub','恳请各位老师批评指正'), 22, color=fg, op=1.0)
        self.box(s, 83, self.L['footer_y'], 320, 14, "SIG · 智汇工具箱", 10, color=fg, op=.85, mono=True)
        self.box(s, 1080, self.L['footer_y'], 117, 14, f"{page:02d} / {total:02d}", 10, color=fg, op=.85, mono=True, align=PP_ALIGN.RIGHT)

    def cards(self, sl, rc, page, total):
        s = self.new()
        self.rect(s, 0, 0, 1280, 720, 'bg')
        self.header_right = sl.get('section_right','CONTENTS')
        ct = sl.get('title','Contents.')
        _cf = self.fg_on('bg')
        h1t = self.fit_pt(ct, 760, self.T['h1'], .92)
        cper = max(1, int(760/(h1t/0.75)))
        clines = max(1, math.ceil(len(ct)/cper))
        cth = clines * h1t * 1.30
        self.box(s, 83, 85, 760, cth+6, ct, h1t, color=_cf, bold=True, spacing=1.1)
        hb = 85 + cth
        if sl.get('sub'):
            self.box(s, 83, hb + 8, 420, 46, sl['sub'], self.T['body']+1, color='cream', op=.9, spacing=1.4)
            hb += 8 + 46
        for i, hh in enumerate((74, 54, 36)):
            self.rect(s, 1160+i*22, 184+(74-hh), 13, hh, 'cream')
        items = sl['items']; n = len(items); cols = rc['cols']; rows = math.ceil(n/cols)
        g_top = max(self.L['grid_top'], hb + 10)
        avail_h = self.L['grid_bottom'] - g_top
        cw = (1200 - (cols-1)*self.L['gap']) / cols
        # 卡片高度铺满可用区：原来封顶 170/210，条目少时整块偏上、下方留白，质检会判「内容不足」
        ch = (avail_h - (rows-1)*self.L['gap']) / rows
        block_h = rows*ch + (rows-1)*self.L['gap']
        gy = g_top
        mx_t = rc['max_chars']['title']; mx_d = rc['max_chars']['desc']
        for k, it in enumerate(items):
            r, c = divmod(k, cols)
            x = 83 + c*(cw + self.L['gap']); y = gy + r*(ch + self.L['gap'])
            t_pt = self.T['h3'] - max(0, len(it['title']) - mx_t) * 1.2
            t_pt = self.fit_pt(it['title'], cw-10, max(14, t_pt), .95)
            d = it.get('desc', '')
            per = max(1, int((cw-8) / (self.T['small']/0.75)))
            dlines = max(1, math.ceil(len(d)/per))
            dh = dlines * self.T['small'] * 1.5
            # 卡片太矮（3 行以上）就不放要点，避免挤成一团
            pts = it.get('points', [])[:3] if ch >= 160 else []
            p_h = len(pts) * 26 + (8 if pts else 0)
            block = 16 + t_pt*1.15 + 8 + dh + p_h
            yy = y + max(10, (ch - block) / 2)
            self.box(s, x, yy, cw, 14, f"{k+1:02d}", self.T['label'], color='cream', op=.8, mono=True)
            yy += 18
            self.box(s, x, yy, cw, t_pt*1.2+6, it['title'], max(14, t_pt), color=_cf, bold=True)
            yy += t_pt*1.15 + 8
            self.box(s, x, yy, cw, dh+6, d, self.T['small'], color='cream', op=.88, spacing=1.45)
            yy += dh
            if pts:
                yy += 8
                self.box(s, x, yy, cw, p_h,
                         "\n".join(f"▪ {p}" for p in pts), self.T['small']-0.5, color='cream', op=.9, spacing=1.7)
            self.hr(s, x, x+cw, y+ch-1, 'cream', 0.75, .5)
        self.header(s, sl.get('section',''), sl.get('section_right','CONTENTS'), page, total)

    def list_rows(self, sl, rc, page, total):
        s = self.new()
        self.rect(s, 0, 0, 1280, 720, 'bg')

        tt = sl.get('title','')
        h1 = self.fit_pt(tt, 820, self.T['h1'], .92)
        per = max(1, int(820/(h1/0.75)))
        th = max(1, math.ceil(len(tt)/per)) * h1 * 1.30
        self.box(s, 83, 85, 820, th+6, tt, h1, color='cream', bold=True, spacing=1.1)
        hb = 85 + th
        if sl.get('sub'):
            self.box(s, 87, hb + 8, 900, 46, sl['sub'], self.T['body']+1, color='cream', op=.9, spacing=1.5)
            hb += 8 + 46
        items = sl['items']; n = len(items)
        top, bottom = max(210, hb + 18), 650
        avail = bottom - top
        # 列表标题至少 18pt（24px）：主题 03 的 cream-on-red 对比度 3.48，
        # 低于 18pt 会按正文 4.5 阈值被 QA 打回。
        tp = max(24, self.T['h3'] + (3 if n <= 4 else (1 if n <= 5 else 0)))
        dp = self.T['small']
        blk = tp*1.3 + 6 + dp*1.5
        cap = 150 if n > 3 else 200
        rh = min(cap, max(blk + 16 if (blk + 16)*n <= avail else 0, avail/max(n,1)))
        y0 = top + max(0, (avail - n*rh)/2)
        for k, it in enumerate(items):
            y = y0 + k*rh
            title = it['title']
            tpp = self.fit_pt(title, 900, tp, .95)
            self.box(s, 83, y+4, 60, 14, f"{k+1:02d}", self.T['label'], color='cream', op=.8, mono=True)
            if rh < 64:
                # 行高不够时标题与说明同排：竖着摞必然压到下一行
                self.box(s, 150, y+2, 560, tpp*1.3+2, title, tpp, color='cream', bold=True, spacing=1.05)
                if it.get('desc'):
                    self.box(s, 730, y+6, 470, dp*1.5+2, it['desc'], dp, color='cream', op=.85,
                             align=PP_ALIGN.RIGHT)
            else:
                self.box(s, 150, y, 950, tpp*1.3+4, title, tpp, color='cream', bold=True, spacing=1.05)
                if it.get('desc'):
                    self.box(s, 150, y + tpp*1.3 + 6, 990, dp*1.5+4, it['desc'], dp, color='cream', op=.85)
            if k < n-1: self.hr(s, 83, 1200, y+rh-10, 'cream', 0.75, .45)
        # 收尾基线：条目少时不让页面下半截空着
        self.hr(s, 83, 1200, min(648, y0 + n*rh - 10), 'cream', 0.75, .45)
        self.header(s, sl.get('section',''), sl.get('section_right','POINTS'), page, total)

    def layers(self, sl, rc, page, total):
        s = self.new()
        self.rect(s, 0, 0, 1280, 720, 'bg')

        tt = sl.get('title','')
        h1 = self.fit_pt(tt, 900, self.T['h1'], .92)
        per = max(1, int(900/(h1/0.75)))
        th = max(1, math.ceil(len(tt)/per)) * h1 * 1.30
        self.box(s, 83, 85, 900, th+6, tt, h1, color='cream', bold=True, spacing=1.1)
        hb = 85 + th
        if sl.get('sub'):
            self.box(s, 87, hb + 8, 780, 46, sl['sub'], self.T['body']+1, color='cream', op=.9, spacing=1.5)
            hb += 8 + 46
        items = sl['items']; n = len(items)
        top, bottom = max(200, hb + 14), 650
        rh = (bottom-top)/max(n,1)
        for k, it in enumerate(items):
            y = top + k*rh
            dark = (k % 2 == 1)
            self.rect(s, 83, y+6, 1120, rh-18, 'ink' if dark else 'cream', op=1.0 if dark else .92)
            fg = 'onblock' if dark else 'cream'
            self.box(s, 100, y+12, 70, 16, f"{k+1:02d}", self.T['label'], color='onblock' if dark else 'cream', bold=True, mono=True)
            self.box(s, 180, y+8, 420, 30, it['title'], self.T['h3']+2, color=fg, bold=True)
            if it.get('desc'): self.box(s, 620, y+12, 560, 24, it['desc'], self.T['small'], color=fg, op=.9)
        self.header(s, sl.get('section',''), sl.get('section_right','ARCHITECTURE'), page, total)


    def section_head(self, s, sl):
        self.rect(s, 0, 0, 1280, 720, 'bg')
        title = sl.get('title','')
        h1 = self.fit_pt(title, 900, self.T['h1'], .92)
        per = max(1, int(900 / (h1/0.75)))
        lines = max(1, math.ceil(len(title)/per))
        th = lines * h1 * 1.30
        self.box(s, 83, 85, 940, th+6, title, h1, color='cream', bold=True, spacing=1.1)
        if sl.get('sub'):
            self.box(s, 87, 85 + th + 8, 780, 46, sl['sub'], self.T['body']+1, color='cream', op=.9, spacing=1.5)
            self._head = 85 + th + 8 + 46
        else:
            self._head = 85 + th + 8

    def compare(self, sl, rc, page, total):
        items = sl.get('items') or []
        if len(items) < 2:
            raise RuntimeError(f"第 {page} 页（compare）至少需要 2 条对比项，当前只有 {len(items)} 条")
        s = self.new(); self.section_head(s, sl)
        n = len(items)
        top, bottom = max(255, self._head + 16), 648
        gap = 30 if n == 2 else 24
        cw = (1200 - (n-1)*gap) / n
        for k, it in enumerate(items):
            x = 83 + k*(cw+gap)
            self.rect(s, x, top, cw, bottom-top, 'ink' if k % 2 else 'cream', op=1.0 if k % 2 else .95)
            fg = 'onblock' if k % 2 else 'cream'
            self.box(s, x+26, top+24, cw-52, 14, f"0{k+1}", self.T['label'], color='onblock' if k % 2 else 'cream', mono=True, bold=True)
            self.box(s, x+26, top+46, cw-52, 34, it['title'], self.T['h3']+4, color=fg, bold=True)
            if it.get('desc'): self.box(s, x+26, top+92, cw-52, 48, it['desc'], self.T['small']+1.5, color=fg, op=.92, spacing=1.5)
            for j, pt_ in enumerate(it.get('points', [])[:4]):
                yy = top+142+j*38
                self.box(s, x+26, yy, 14, 16, "▪", 14, color='onblock' if k % 2 else 'cream', bold=True)
                self.box(s, x+44, yy-2, cw-70, 34, pt_, self.T['small'], color=fg, op=.88, spacing=1.35)
        if sl.get('cut'):
            self.rect(s, 83, 556, 1120, 54, 'ink')
            self.box(s, 108, 572, 1080, 24, sl['cut'], self.T['h3'], color='onblock', bold=True)
        self.header(s, sl.get('section',''), sl.get('section_right','COMPARE'), page, total)

    def timeline(self, sl, rc, page, total):
        s = self.new(); self.section_head(s, sl)
        items = sl['items']; n = len(items)
        _fg = self.fg_on('bg')
        if rc['family'] == 'timeline' and n <= 6:
            y = max(400, self._head + 120)
            self.hr(s, 110, 1190, y, 'cream', 1.5, .6)
            step = (1080) / max(n-1, 1)
            for k, it in enumerate(items):
                x = 110 + k*step
                self.circle(s, x-9, y-9, 18, 'cream')
                self.circle(s, x-4, y-4, 8, 'bg')
                lab, desc = it.get('label',''), it.get('desc','')
                # 日期标签允许两行，字号随长度递减：长标签不再压住下方标题
                lab_pt = self.T['label'] if len(lab) <= 9 else max(10, self.T['label'] - (len(lab) - 9) * 1.1)
                per = max(1, int(140 / (lab_pt / 0.75)))
                lh = max(1, math.ceil(len(lab) / per)) * lab_pt * 1.35
                self.box(s, x-80, y-24-lh, 160, lh+4, lab, lab_pt, color='yellow', mono=True,
                         align=PP_ALIGN.CENTER, bold=True)
                self.box(s, x-90, y+24, 180, 30, it['title'], self.T['small']+3, color=_fg, bold=True, align=PP_ALIGN.CENTER)
                if desc: self.box(s, x-90, y+58, 180, 62, desc, self.T['small'], color=_fg, op=1.0, align=PP_ALIGN.CENTER, spacing=1.35)
            self.hr(s, 83, 1203, 628, 'cream', 1.0, .4)
        else:
            top, bottom = 200, 650
            avail = bottom-top; rh = min(70, avail/max(n,1)); y0 = top+(avail-n*rh)/2
            self.rect(s, 118, top, 2, bottom-top, 'cream', op=.5)
            for k, it in enumerate(items):
                y = y0 + k*rh
                self.circle(s, 112, y+16, 14, 'yellow')
                self.box(s, 150, y+6, 120, 16, it.get('label',''), self.T['label'], color='yellow', mono=True, bold=True)
                self.box(s, 280, y+2, 440, 28, it['title'], self.T['h3']+2, color='cream', bold=True)
                if it.get('desc'): self.box(s, 720, y+6, 470, 22, it['desc'], self.T['small'], color='cream', op=.85)
                if k < n-1: self.hr(s, 150, 1190, y+rh-8, 'cream', 0.5, .3)
        if sl.get('sub2'):
            self.hr(s, 110, 1190, 596, 'cream', 0.75, .4)
            self.box(s, 110, 610, 1080, 24, sl['sub2'], self.T['small'], color='cream', op=.8)
        self.header(s, sl.get('section',''), sl.get('section_right','SCHEDULE'), page, total)

    def table(self, sl, rc, page, total):
        s = self.new(); self.section_head(s, sl)
        items = sl['items']; heads = sl.get('headers', [])
        top = max(240, self._head + 16)
        rows = len(items) + (1 if heads else 0)
        row_h = max(42, min(150 if rows <= 6 else 100, (652 - top) / max(rows, 1)))
        if heads:
            self.rect(s, 83, top, 1120, row_h, 'ink', op=1.0)
            cw = 1120 / len(heads)
            for i, h in enumerate(heads):
                self.box(s, 100+i*cw, top+row_h/2-9, cw-20, 18, '' if h is None else str(h),
                         self.T['label'], color='cream', mono=True, bold=True)
            top += row_h
        first_cells = items[0].get('cells') if items else None
        cw = 1120 / max(len(first_cells) if isinstance(first_cells, list) and first_cells else 1, 1)
        for k, it in enumerate(items):
            y = top + k*row_h
            if k % 2 == 0: self.rect(s, 83, y, 1120, row_h, 'cream', op=.14)
            cells = it.get('cells') if isinstance(it, dict) else None
            for i, cell in enumerate(cells or []):
                self.box(s, 100+i*cw, y+row_h/2-11, cw-24, 22,
                         '' if cell is None else str(cell), self.T['small']+1.5, color='cream',
                         bold=(i == 0), op=1 if i == 0 else .9)
            self.hr(s, 83, 1203, y+row_h, 'cream', 0.5, .35)
        self.header(s, sl.get('section',''), sl.get('section_right','DELIVERABLES'), page, total)

    def data(self, sl, rc, page, total):
        s = self.new(); self.section_head(s, sl)
        items = sl['items']; n = len(items)
        top = max(300, self._head + 70)
        block = 250
        if sl.get('lead'):
            self.box(s, 83, max(200, self._head + 14), 1000, 24, sl['lead'], self.T['body']+1, color='cream', op=.9)
        cw = 1200 / max(n,1)
        for k, it in enumerate(items):
            x = 83 + k*cw
            self.box(s, x, top, cw-30, 90, str(it['value']), 84, color='cream', bold=True)
            if it.get('unit'):
                self.box(s, x+2, top+96, cw-30, 20, it['unit'], self.T['body'], color='cream', op=.9)
            self.hr(s, x, x+cw-40, top+130, 'cream', 1.0, .5)
            self.box(s, x, top+142, cw-30, 18, it.get('label',''), self.T['label'], color='yellow', mono=True, bold=True)
            if it.get('note'):
                self.box(s, x, top+164, cw-30, 44, it['note'], self.T['small'], color='cream', op=.85, spacing=1.35)
        self.hr(s, 83, 1203, 628, 'cream', 1.0, .45)
        if sl.get('footnote'):
            self.box(s, 83, 640, 1120, 22, sl['footnote'], self.T['small'], color='cream', op=.8)
        self.header(s, sl.get('section',''), sl.get('section_right','METRICS'), page, total)

    def quote(self, sl, rc, page, total):
        s = self.new(); self.rect(s, 0, 0, 1280, 720, 'ink')
        self.box(s, 83, 120, 120, 90, "“", 96, color='cream', bold=True, op=.25)
        self.box(s, 110, 210, 1040, 200, sl.get('text',''), 44, color='cream', bold=True, spacing=1.35)
        if sl.get('by'): self.box(s, 114, 440, 600, 20, sl['by'], self.T['body'], color='cream', op=.75, mono=True)
        self.hr(s, 83, 1203, 628, 'cream', 1.0, .4)
        self.header(s, sl.get('section',''), sl.get('section_right','QUOTE'), page, total)

    # ---------- run ----------
    def _guard(self, fn, *args, page=0, kind=''):
        try:
            return fn(*args)
        except KeyError as e:
            raise RuntimeError(f"第 {page} 页（{kind}）数据不完整：缺少字段 {e}") from None
        except ZeroDivisionError:
            raise RuntimeError(f"第 {page} 页（{kind}）没有条目（items 为空），无法排版，请补 2 条以上内容") from None
        except (IndexError, TypeError, AttributeError) as e:
            raise RuntimeError(f"第 {page} 页（{kind}）数据格式不对（{type(e).__name__}），请按该版式要求补齐字段") from None

    def render(self, deck):
        # 先做一遍结构兜底：plan() 会按 type 拆页，字段缺失会在那一步就炸
        for _i, sl in enumerate(deck.get('slides') or [], 1):
            if not isinstance(sl, dict):
                continue
            _orig = str(sl.get('type') or '').strip()
            if _orig not in {'cover', 'closing', 'cards', 'list', 'layers', 'compare',
                             'timeline', 'table', 'data', 'quote'}:
                normalize_slide(sl)
                if sl.get('headers') or sl.get('rows'):
                    sl['type'] = 'table'
                elif sl.get('items'):
                    sl['type'] = 'list'
                else:
                    sl['type'] = 'quote'
                FIXES.append(f"第{_i}页 type「{_orig or '缺失'}」→ {sl['type']}")
        pages = self.plan(deck['slides'])
        total = len(pages)
        for i, sl in enumerate(pages, 1):
            normalize_slide(sl)
            # type 缺失或写了不认识的版式：按内容推断一个，别让 KeyError('type') 把整份打死
            allowed = {'cover', 'closing', 'cards', 'list', 'layers', 'compare',
                       'timeline', 'table', 'data', 'quote'}
            _orig_type = str(sl.get('type') or '').strip()
            if _orig_type not in allowed:
                has_items = bool(sl.get('items'))
                if sl.get('headers') or sl.get('rows'):
                    sl['type'] = 'table'
                elif has_items:
                    sl['type'] = 'list'
                else:
                    sl['type'] = 'quote'
                FIXES.append(f"第{i}页 type「{_orig_type or '缺失'}」→ {sl['type']}")
            # 内容页没有条目时不要直接崩：降级成一页大字引文，保证整份成稿能交付
            if sl['type'] in ('list', 'cards', 'table', 'data', 'layers', 'compare', 'timeline') and not sl.get('items'):
                FIXES.append(f"第{i}页 {sl['type']} 无条目 → 降级为 quote")
                if not sl.get('text'):
                    sl['text'] = str(sl.get('desc') or sl.get('sub') or sl.get('title') or '')
                sl['type'] = 'quote'
            t = sl['type']
            self._cont = bool(sl.get('cont'))
            title = str(sl.get('title') or '').strip()
            self._section_name = re.sub(r'[：:，,。.、\s]+$', '', title)[:10]
            if t == 'cover':
                code = str(self.t.get('tpl') or '').strip()
                fn = getattr(tpl_layouts, 'COVERS', {}).get(code) if tpl_layouts else None
                if fn:
                    s = self.new()
                    self._guard(fn, self, s, sl, i, total, page=i, kind=t)
                else:
                    self._guard(self.cover, sl, i, total, page=i, kind=t)
            elif t == 'closing': self._guard(self.closing, sl, i, total, page=i, kind=t)
            else:
                key, rc = self.recipe_for(sl)
                code = str(self.t.get('tpl') or '').strip()
                hook = {'list': 'render_rows', 'cards': 'render_rows',
                        'data': 'render_data', 'layers': 'render_layers'}.get(t)
                if hook and code in getattr(tpl_layouts, 'FAMILY_INSTALLED', set()):
                    s = self.new()
                    self._guard(getattr(tpl_layouts, hook), self, s, sl, i, total, code, page=i, kind=t)
                    continue
                fn = {'cards':'cards','list':'list_rows','layers':'layers',
                      'compare':'compare','timeline':'timeline','table':'table',
                      'data':'data','quote':'quote'}[t]
                self._guard(getattr(self, fn), sl, rc, i, total, page=i, kind=t)
        out = deck.get('out', 'out.pptx')
        self.prs.save(out); return out, total

def _print_fixes():
    if FIXES:
        print("FIXES=" + json.dumps(FIXES, ensure_ascii=False))


if __name__ == '__main__':
    recipes = json.load(open('recipes.json', encoding='utf-8'))
    deck = json.load(open(sys.argv[1], encoding='utf-8'))
    # 主题由 deck.theme 决定（缺省 03）；找不到就回落到 03，不让渲染因为主题名写错而失败
    theme_id = str(deck.get('theme') or '03').strip()
    theme_path = f'theme-{theme_id}.json'
    if not os.path.exists(theme_path):
        theme_path = 'theme-03.json'
    theme = json.load(open(theme_path, encoding='utf-8'))
    path, n = Deck(theme, recipes).render(deck)
    _print_fixes()
    print(f"PAGES={n}")
    print(f"{path}  pages={n}")
