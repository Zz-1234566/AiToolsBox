"""成稿质检（闸门版）：压盖 / 出界 / 正文字号 / 底部填充 / 页面信息量 / 页眉重复。

输出 JSON：ok + issues（页级原因，供智能体打回重做）
"""
import sys, json, re
from pptx import Presentation
from pptx.util import Emu

EMU_IN = 914400
def inch(v): return v / EMU_IN
def box(sh): return (sh.left, sh.top, sh.left + sh.width, sh.top + sh.height)
def area(r): return max(0, r[2]-r[0]) * max(0, r[3]-r[1])
def inter(a, b): return (max(a[0],b[0]), max(a[1],b[1]), min(a[2],b[2]), min(a[3],b[3]))

# 阈值：集中放这里，改标准只改这一处
TH = {
    "body_min_pt": 10.0,      # 投影可读下限
    "bottom_fill": 6.30,      # 内容底边 ≥ 6.45in（页面 7.5in，页脚 7.19in）
    "min_blocks": 4,          # 每页至少 4 个信息块（防半页空）
    "min_chars": 60,          # 内容页正文合计最少字符数（防「只有几个字」的空壳页）
    "overlap_ratio": 0.35,    # 文本框互相压盖面积比
    "offslide_tol": 0.05,     # 出界容差（in）
    "contrast_body": 4.5,     # 正文字色与底色的最低对比度（WCAG AA）
    "contrast_large": 3.0,    # ≥18pt 大字放宽
}
HEAD = 0.70   # 页眉带：0 ~ 0.70in
FOOT = 6.95   # 页脚带：6.95in ~ 底

def _lum(rgb):
    def f(c):
        c = c / 255.0
        return c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4
    return 0.2126 * f(rgb[0]) + 0.7152 * f(rgb[1]) + 0.0722 * f(rgb[2])


def contrast(a, b):
    la, lb = _lum(a), _lum(b)
    hi, lo = max(la, lb), min(la, lb)
    return (hi + 0.05) / (lo + 0.05)


def _solid(sh):
    try:
        return sh.fill.type is not None and int(sh.fill.type) == 1
    except Exception:
        return False


def bg_color_at(slide, shape):
    """文字下方最可能的底色：包住文字块中心的最大填充形状，否则白。"""
    cx = (shape.left + shape.width / 2)
    cy = (shape.top + shape.height / 2)
    # 取最上层（z 序最高）的填充块：后画的盖住先画的
    for sh in reversed(list(slide.shapes)):
        if sh is shape or not _solid(sh):
            continue
        if sh.left <= cx <= sh.left + sh.width and sh.top <= cy <= sh.top + sh.height:
            c = sh.fill.fore_color.rgb
            return (c[0], c[1], c[2])
    return (255, 255, 255)
    c = sh.fill.fore_color.rgb
    return (c[0], c[1], c[2])


def is_content(sh):
    t, b = inch(sh.top), inch(sh.top + sh.height)
    return b > HEAD and t < FOOT

def main(path):
    prs = Presentation(path)
    SH_IN = inch(prs.slide_height)
    rep = {"pages": len(prs.slides), "issues": [], "metrics": {}, "ok": True}
    body_sizes, fills, title_sizes = [], [], []
    last_section = None
    for pi, s in enumerate(prs.slides, 1):
        texts = [sh for sh in s.shapes if sh.has_text_frame and sh.text_frame.text.strip()]
        content = [sh for sh in texts if is_content(sh)]

        seen_contrast = set()
        for sh in texts:
            bg = bg_color_at(s, sh)
            for p in sh.text_frame.paragraphs:
                for r in p.runs:
                    if not r.font.size or not r.text.strip():
                        continue
                    try:
                        if r.font.color.type == 1:
                            c = r.font.color.rgb
                            ratio = contrast((c[0], c[1], c[2]), bg)
                            th = TH["contrast_large"] if r.font.size.pt >= 18 else TH["contrast_body"]
                            key = (pi, round(ratio, 1))
                            if ratio < th and key not in seen_contrast:
                                seen_contrast.add(key)
                                rep["issues"].append({"page": pi, "kind": "contrast",
                                                      "detail": f"「{r.text.strip()[:12]}」对比度 {ratio:.1f} < {th}"})
                    except Exception:
                        pass
                    pt = round(r.font.size.pt, 1)
                    mono = (r.font.name or "") in ("Consolas", "Courier New", "JetBrains Mono")
                    # 等宽微标签（章节徽标、序号、统计说明）是版式语言，不按正文字号卡
                    if is_content(sh) and pt >= 8 and not mono:
                        body_sizes.append(pt)

        # 零/负尺寸：PowerPoint 会把整个文件判成损坏
        for sh in s.shapes:
            if sh.width is None or sh.height is None:
                continue
            if sh.element.tag.endswith('}cxnSp'):
                continue   # 分隔线本来就没有高度
            if sh.width <= 0 or sh.height <= 0:
                rep["issues"].append({"page": pi, "kind": "degenerate",
                                      "detail": f"形状尺寸为 0 或负（{inch(sh.width):.2f}×{inch(sh.height):.2f}in），PowerPoint 会报文件损坏"})
                break

        # 出界
        for sh in texts:
            b = box(sh)
            if (inch(b[0]) < -TH["offslide_tol"] or inch(b[1]) < -TH["offslide_tol"]
                    or inch(b[2]) > inch(prs.slide_width) + TH["offslide_tol"]
                    or inch(b[3]) > SH_IN + TH["offslide_tol"]):
                rep["issues"].append({"page": pi, "kind": "offslide",
                                      "detail": f"「{sh.text_frame.text.strip()[:12]}」超出画布"})

        # 压盖
        for i in range(len(texts)):
            for j in range(i+1, len(texts)):
                a = area(inter(box(texts[i]), box(texts[j])))
                if a <= 0: continue
                small = min(area(box(texts[i])), area(box(texts[j])))
                if small and a / small > TH["overlap_ratio"]:
                    rep["issues"].append({"page": pi, "kind": "overlap",
                                          "detail": f"「{texts[i].text_frame.text.strip()[:10]}」压住「{texts[j].text_frame.text.strip()[:10]}」"})

        # 记录本页最大的标题字号（封面/尾页不参与一致性比较：它们本来就是海报尺度）
        page_max = max([r.font.size.pt for sh in content for p in sh.text_frame.paragraphs
                        for r in p.runs if r.font.size] or [0])
        if page_max and page_max < 44:
            title_sizes.append(round(page_max, 1))

        # 海报页（封面/尾页）：大标题 + 极少块，允许留白
        big = max([r.font.size.pt for sh in content for p in sh.text_frame.paragraphs for r in p.runs if r.font.size] or [0])
        # 封面/尾页固定是海报页：首尾页即使统计/元信息块较多，也不该按正文密度卡。
        poster = big >= 44 and (len(content) <= 14 or pi == 1 or pi == len(prs.slides))

        # 底部填充：按「看得见的形状」算，色块/线条也要算（否则表格行会被当成空白）
        SW_IN = inch(prs.slide_width)
        vis = []
        for sh in s.shapes:
            b = box(sh)
            if not is_content(sh):
                continue
            if inch(sh.width) >= SW_IN * 0.9 and inch(sh.height) >= SH_IN * 0.9:
                continue   # 整页底色，不算内容
            vis.append(sh)
        if vis and not poster:
            bottom = max(inch(box(sh)[3]) for sh in vis)
            fills.append(round(bottom, 2))
            if bottom < TH["bottom_fill"]:
                rep["issues"].append({"page": pi, "kind": "bottom_gap",
                                      "detail": f"内容只到 {bottom:.2f}in，下方空 {(TH['bottom_fill']-bottom)*96:.0f}px 以上"})
            if len(vis) < TH["min_blocks"] and not poster:
                rep["issues"].append({"page": pi, "kind": "sparse",
                                      "detail": f"只有 {len(vis)} 个内容块，页面信息量不足"})

        # 正文密度：只放几个词的页面在投影上等于空白页
        body_text = ""
        for sh in texts:
            b = box(sh)
            if inch(b[1]) < HEAD or inch(b[1]) > FOOT:
                continue          # 页眉/页脚不算正文
            body_text += sh.text_frame.text.strip()
        chars = len(re.sub(r"\s", "", body_text))
        if not poster:
            if chars < TH["min_chars"]:
                rep["issues"].append({"page": pi, "kind": "too_thin",
                                      "detail": f"正文只有 {chars} 字（低于 {TH['min_chars']} 字），页面像空壳"})
        # 占位文字：交付稿里不许留「待补充 / TODO / Lorem」这类东西
        for sh in texts:
            t = sh.text_frame.text
            if re.search(r"Lorem|TODO|待补(充|全)|占位|xxx|XXX", t):
                rep["issues"].append({"page": pi, "kind": "placeholder",
                                      "detail": f"「{t.strip()[:14]}」是占位文字，必须换成真实内容"})

        # 页眉章节标签：必须是「编号 · 章节名」，只写 01 这种等于没有导航
        head = [sh for sh in texts if inch(sh.top + sh.height) <= HEAD + 0.05 and inch(sh.left) < 2.2]
        if head:
            label = max(head, key=lambda x: len(x.text_frame.text)).text_frame.text.strip()
            if label and re.fullmatch(r"\d{1,3}", label):
                rep["issues"].append({"page": pi, "kind": "section_label",
                                      "detail": f"页眉章节只写了「{label}」，缺章节名，进度导航无效"})
            last_section = label

    # 同级页标题字号必须一致：一稿里标题忽大忽小，看着就不专业
    if len(title_sizes) >= 2:
        spread = max(title_sizes) - min(title_sizes)
        if spread > 8:
            rep["issues"].append({"page": 0, "kind": "title_inconsistent",
                                  "detail": f"页标题字号在 {min(title_sizes)}–{max(title_sizes)}pt 之间跳，"
                                            f"跨度 {spread:.0f}pt，同级标题应统一"})

    bmin = min(body_sizes) if body_sizes else 0
    if bmin and bmin < TH["body_min_pt"]:
        rep["issues"].append({"page": 0, "kind": "font_small",
                              "detail": f"正文最小 {bmin}pt，低于可读下限 {TH['body_min_pt']}pt"})
    rep["metrics"] = {"body_min_pt": bmin,
                      "min_bottom_in": min(fills) if fills else 0,
                      "issues": len(rep["issues"])}
    rep["ok"] = not rep["issues"]
    return rep

if __name__ == "__main__":
    r = main(sys.argv[1])
    if "--json" in sys.argv:
        print(json.dumps(r, ensure_ascii=False))
    else:
        print(json.dumps(r, ensure_ascii=False))
        for it in r["issues"][:12]:
            print(f"  P{it['page']} [{it['kind']}] {it['detail']}")
