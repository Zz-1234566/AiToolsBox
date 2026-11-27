"""把 .pptx 拆成 HTML（每页一个 section，形状按坐标/文字/颜色/字号还原）。

用法：
    python pptx2html.py in.pptx out.html

产物是绝对定位的 HTML：这块 HTML 就是「模板的结构描述」，
下一步由 html2pptx.py 按它重建 pptx 版式（图形几何无损，文字可重新灌）。
"""
import base64
import html
import sys

from pptx import Presentation
from pptx.enum.shapes import MSO_SHAPE_TYPE
from pptx.enum.text import PP_ALIGN

EMU_PX = 9525          # 1px = 9525 EMU（96dpi）
ALIGN = {PP_ALIGN.LEFT: 'left', PP_ALIGN.CENTER: 'center', PP_ALIGN.RIGHT: 'right',
         PP_ALIGN.JUSTIFY: 'justify'}


def px(emu):
    return round(emu / EMU_PX, 2)


def rgb_of(color, default=None):
    try:
        if color and color.type == 1:
            c = color.rgb
            return '#%02X%02X%02X' % (c[0], c[1], c[2])
    except Exception:
        pass
    return default


def fill_of(sh):
    try:
        if sh.fill.type == 1:
            return rgb_of(sh.fill.fore_color)
    except Exception:
        pass
    return None


def alpha_of(sh):
    """填充透明度（python-pptx 不直接给，得读 XML 里的 a:alpha）"""
    try:
        srgb = sh.fill.fore_color._xFill.find(
            '{http://schemas.openxmlformats.org/drawingml/2006/main}srgbClr')
        if srgb is None:
            return 100
        a = srgb.find('{http://schemas.openxmlformats.org/drawingml/2006/main}alpha')
        return round(int(a.get('val')) / 1000) if a is not None else 100
    except Exception:
        return 100


def rgba(hex_str, alpha=100):
    h = hex_str.lstrip('#')
    r, g, b = int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16)
    return f'rgba({r},{g},{b},{alpha / 100:.2f})'


def line_of(sh):
    try:
        if sh.line.color and sh.line.color.type == 1:
            w = round(sh.line.width.pt, 2) if sh.line.width else 1
            return rgb_of(sh.line.color), w
    except Exception:
        pass
    return None


def text_runs(sh):
    """一句话一段：返回 [(文本, 字号pt, 是否粗体, 颜色, 对齐, 行距)]"""
    out = []
    for p in sh.text_frame.paragraphs:
        t = ''.join(r.text for r in p.runs)
        if not t.strip():
            continue
        sizes = [r.font.size.pt for r in p.runs if r.font.size]
        bolds = [bool(r.font.bold) for r in p.runs if r.font.bold]
        colors = [rgb_of(r.font.color) for r in p.runs if r.font.color]
        colors = [c for c in colors if c]
        out.append({
            'text': t,
            'pt': max(sizes) if sizes else 14,
            'bold': any(bolds),
            'color': colors[0] if colors else None,
            'align': ALIGN.get(p.alignment, 'left'),
            'spacing': p.line_spacing if isinstance(p.line_spacing, float) else None,
        })
    return out


def esc(v):
    return html.escape(str(v), quote=True)


def slide_html(index, slide, total):
    parts = [f'<section class="slide" data-page="{index}" data-total="{total}">']
    for sh in slide.shapes:
        x, y = px(sh.left or 0), px(sh.top or 0)
        w, h = px(sh.width or 0), px(sh.height or 0)
        if w <= 0 and h <= 0:
            continue
        base = f'data-x="{x}" data-y="{y}" data-w="{w}" data-h="{h}"'

        if sh.shape_type == MSO_SHAPE_TYPE.PICTURE:
            try:
                blob = sh.image.blob
                ext = sh.image.ext or 'png'
                b64 = base64.b64encode(blob).decode()
            except Exception:
                continue
            parts.append(f'<div class="shp pic" {base} data-kind="pic">'
                         f'<img src="data:image/{ext};base64,{b64}" '
                         f'style="width:{w}px;height:{h}px"></div>')
            continue

        if sh.has_text_frame and sh.text_frame.text.strip():
            runs = text_runs(sh)
            first = runs[0] if runs else {'pt': 14, 'align': 'left'}
            spans = []
            for r in runs:
                style = [f'font-size:{r["pt"]}pt']
                if r['bold']:
                    style.append('font-weight:700')
                if r['color']:
                    style.append(f'color:{r["color"]}')
                if r['spacing']:
                    style.append(f'line-height:{r["spacing"]}')
                spans.append(f'<p style="{";".join(style)};text-align:{r["align"]}">'
                             f'{esc(r["text"])}</p>')
            parts.append(f'<div class="shp txt" {base} data-kind="text" '
                         f'data-align="{first["align"]}" data-pt="{first["pt"]}">'
                         + ''.join(spans) + '</div>')
            continue

        fill = fill_of(sh)
        alpha = alpha_of(sh) if fill else 100
        ln = line_of(sh)
        kind = 'oval' if 'OVAL' in str(getattr(sh, 'auto_shape_type', '')) else 'rect'
        style = []
        if fill:
            style.append(f'background:{rgba(fill, alpha)}' if alpha < 100 else f'background:{fill}')
        if ln:
            style.append(f'border:{ln[1]}pt solid {ln[0]}')
        attrs = [base, f'data-kind="{kind}"']
        if fill:
            attrs.append(f'data-fill="{fill}"')
        if alpha < 100:
            attrs.append(f'data-alpha="{alpha}"')
        if ln:
            attrs.append(f'data-line="{ln[0]}:{ln[1]}"')
        parts.append(f'<div class="shp {kind}" {" ".join(attrs)} '
                     f'style="{";".join(style) or "background:transparent"}"></div>')

    parts.append('</section>')
    return '\n'.join(parts)


def main():
    src, dst = sys.argv[1], sys.argv[2]
    prs = Presentation(src)
    w = px(prs.slide_width)
    h = px(prs.slide_height)
    total = len(prs.slides)
    sections = [slide_html(i, s, total) for i, s in enumerate(prs.slides, 1)]
    doc = f"""<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8">
<title>template</title>
<style>
  body {{ margin:0; background:#f0f0f0; font-family:"Microsoft YaHei","Helvetica Neue",sans-serif; }}
  .slide {{ position:relative; width:{w}px; height:{h}px; margin:16px auto; overflow:hidden;
            background:#fff; box-shadow:0 2px 12px rgba(0,0,0,.12); }}
  .shp {{ position:absolute; box-sizing:border-box; }}
  .txt p {{ margin:0; white-space:pre-wrap; }}
  .pic img {{ display:block; object-fit:cover; }}
</style></head>
<body>
{''.join(sections)}
</body></html>"""
    with open(dst, 'w', encoding='utf-8') as f:
        f.write(doc)
    print(f'wrote {dst}  pages={total}  size={w}x{h}')


if __name__ == '__main__':
    main()
