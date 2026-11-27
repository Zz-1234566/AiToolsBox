"""把 pptx2html.py 产出的 HTML 重建回 pptx（版式重建：形状/坐标/颜色/字号/对齐）。

用法：
    python html2pptx.py in.html out.pptx

这份 pptx 就是「用户模板的版式」：结构、位置、配色与上传文件一致，
文字只是原样回填；后续把文字按角色（标题/条目/数字）替换即可出稿。
"""
import base64
import re
import sys
from html.parser import HTMLParser

from pptx import Presentation
from pptx.dml.color import RGBColor
from pptx.enum.shapes import MSO_SHAPE
from pptx.enum.text import PP_ALIGN
from pptx.util import Emu, Pt

PX_EMU = 9525


def emu(v):
    return Emu(int(round(float(v) * PX_EMU)))


def color(hex_str):
    h = hex_str.lstrip('#')
    return RGBColor(int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16))


def parse_style(s):
    out = {}
    for part in (s or '').split(';'):
        if ':' in part:
            k, v = part.split(':', 1)
            out[k.strip()] = v.strip()
    return out


class SlideParser(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.slides = []          # [{page, shapes:[...]}]
        self.cur_slide = None
        self.cur_shape = None
        self.cur_para = None

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        cls = a.get('class', '')
        if tag == 'section' and 'slide' in cls:
            self.cur_slide = {'page': a.get('data-page'), 'shapes': []}
            self.slides.append(self.cur_slide)
        elif tag == 'div' and 'shp' in cls and self.cur_slide is not None:
            self.cur_shape = {
                'kind': a.get('data-kind', 'rect'),
                'x': float(a.get('data-x', 0)), 'y': float(a.get('data-y', 0)),
                'w': float(a.get('data-w', 0)), 'h': float(a.get('data-h', 0)),
                'fill': a.get('data-fill'), 'line': a.get('data-line'),
                'alpha': int(a.get('data-alpha', 100)),
                'paras': [],
            }
            self.cur_slide['shapes'].append(self.cur_shape)
        elif tag == 'img' and self.cur_shape is not None:
            self.cur_shape['src'] = a.get('src', '')
        elif tag == 'p' and self.cur_shape is not None:
            st = parse_style(a.get('style', ''))
            self.cur_para = {
                'style': st,
                'text': '',
            }
            self.cur_shape['paras'].append(self.cur_para)

    def handle_data(self, data):
        if self.cur_para is not None:
            self.cur_para['text'] += data

    def handle_endtag(self, tag):
        if tag == 'p':
            self.cur_para = None
        elif tag == 'div':
            if self.cur_shape is not None and not self.cur_shape.get('paras'):
                pass
            # 形状结束（嵌套 div 不深，直接清空）
            if self.cur_shape is not None and self.cur_shape.get('paras') is not None:
                self.cur_shape = None
        elif tag == 'section':
            self.cur_shape = None


def build(html_text, out_path):
    p = SlideParser()
    p.feed(html_text)
    prs = Presentation()
    prs.slide_width = Emu(int(1279.97 * PX_EMU))
    prs.slide_height = Emu(int(720 * PX_EMU))
    blank = prs.slide_layouts[6]

    for sl in p.slides:
        slide = prs.slides.add_slide(blank)
        for sh in sl['shapes']:
            kind = sh['kind']
            if kind == 'pic' and sh.get('src'):
                try:
                    b64 = sh['src'].split(',', 1)[1]
                    slide.shapes.add_picture(_bytes(b64), emu(sh['x']), emu(sh['y']),
                                             emu(sh['w']), emu(sh['h']))
                except Exception:
                    continue
                continue

            if kind == 'text' or sh['paras']:
                box = slide.shapes.add_textbox(emu(sh['x']), emu(sh['y']), emu(sh['w']), emu(sh['h']))
                tf = box.text_frame
                tf.word_wrap = True
                tf.margin_left = tf.margin_right = tf.margin_top = tf.margin_bottom = 0
                first = True
                for para in sh['paras']:
                    st = para['style']
                    pg = tf.paragraphs[0] if first else tf.add_paragraph()
                    first = False
                    align = st.get('text-align')
                    if align in ('left', 'center', 'right', 'justify'):
                        pg.alignment = {'left': PP_ALIGN.LEFT, 'center': PP_ALIGN.CENTER,
                                        'right': PP_ALIGN.RIGHT, 'justify': PP_ALIGN.JUSTIFY}[align]
                    if st.get('line-height'):
                        try:
                            pg.line_spacing = float(st['line-height'])
                        except ValueError:
                            pass
                    run = pg.add_run()
                    run.text = para['text']
                    f = run.font
                    size = st.get('font-size', '').replace('pt', '')
                    if size:
                        try:
                            f.size = Pt(float(size))
                        except ValueError:
                            pass
                    if st.get('font-weight') in ('700', 'bold'):
                        f.bold = True
                    if st.get('color'):
                        try:
                            f.color.rgb = color(st['color'])
                        except Exception:
                            pass
                continue

            shape_type = MSO_SHAPE.OVAL if kind == 'oval' else MSO_SHAPE.RECTANGLE
            sp = slide.shapes.add_shape(shape_type, emu(sh['x']), emu(sh['y']),
                                        emu(max(sh['w'], 1)), emu(max(sh['h'], 1)))
            if sh['fill']:
                sp.fill.solid()
                sp.fill.fore_color.rgb = color(sh['fill'])
                if sh.get('alpha', 100) < 100:
                    from pptx.oxml.ns import qn
                    srgb = sp.fill.fore_color._xFill.find(qn('a:srgbClr'))
                    if srgb is not None:
                        el = srgb.makeelement(qn('a:alpha'), {'val': str(int(sh['alpha'] * 1000))})
                        srgb.append(el)
            else:
                sp.fill.background()
            if sh['line']:
                c, w = sh['line'].split(':')
                sp.line.color.rgb = color(c)
                sp.line.width = Pt(float(w))
            else:
                sp.line.fill.background()
            sp.shadow.inherit = False

    prs.save(out_path)
    return len(p.slides)


def _bytes(b64):
    import io
    return io.BytesIO(base64.b64decode(b64))


def main():
    src, dst = sys.argv[1], sys.argv[2]
    with open(src, encoding='utf-8') as f:
        n = build(f.read(), dst)
    print(f'wrote {dst}  pages={n}')


if __name__ == '__main__':
    main()
