"""给「拆出来的模板 HTML」打角色，并按内容重新填充，产出可编辑 pptx 的 HTML。

两种用法：
    python fill.py roles  template.html annotated.html        # 只打角色，看看版式骨架
    python fill.py fill   template.html content.json out.html # 按内容填字（再交给 html2pptx.py）

角色（写进 data-role）：
    title / subtitle / item / metric / label / footer / body
填字规则：标题、副标题直接替换；条目按模板里条目块的样式复制/删除；
数字块按指标数填；模板页数不够就按最接近的一页复用。
"""
import json
import re
import sys

SECTION_RE = re.compile(r'<section class="slide".*?</section>', re.S)
SHAPE_RE = re.compile(r'<div class="shp [^"]*"[^>]*>', re.S)
TEXT_DIV_RE = re.compile(r'(<div class="shp txt"[^>]*>)(.*?)(</div>)', re.S)
P_RE = re.compile(r'<p style="([^"]*)">(.*?)</p>', re.S)


def attrs_of(tag):
    return {k: v for k, v in re.findall(r'data-([a-z]+)="([^"]*)"', tag)}


def blocks(section_html):
    """解析一页里的文字块：坐标/字号/文本"""
    out = []
    for m in TEXT_DIV_RE.finditer(section_html):
        tag = m.group(1)
        a = attrs_of(tag)
        paras = P_RE.findall(m.group(2))
        if not paras:
            continue
        texts = [t for _, t in paras]
        styles = [s for s, _ in paras]
        pt = float(a.get('pt') or 14)
        out.append({
            'start': m.start(), 'end': m.end(),
            'x': float(a.get('x', 0)), 'y': float(a.get('y', 0)),
            'w': float(a.get('w', 0)), 'h': float(a.get('h', 0)),
            'pt': pt, 'align': a.get('align', 'left'),
            'texts': texts, 'styles': styles, 'html': m.group(0),
            'role': a.get('role'),
        })
    return out


def annotate(section_html, page_h=720.0):
    """按字号/位置/重复性判定角色"""
    bs = blocks(section_html)
    if not bs:
        return section_html, []
    used = set()

    def mark(blk, role):
        used.add(id(blk))
        blk['role'] = role

    # 1) 标题：上半页里「够宽」的最大字号（窄的大数字是序号/指标，不是标题）
    wide = [b for b in bs if b['w'] >= 300]
    cand = [b for b in wide if b['y'] < page_h * 0.45]
    title = None
    if cand:
        title = max(cand, key=lambda b: (b['pt'], -b['y']))
        mark(title, 'title')
        # 2) 副标题：标题正下方、字号在标题 40%~85% 之间的一块
        below = [b for b in bs if id(b) not in used
                 and 0 < b['y'] - title['y'] < 140
                 and title['pt'] * 0.28 <= b['pt'] <= title['pt'] * 0.9
                 and b['w'] >= 200]
        if below:
            mark(min(below, key=lambda b: b['y']), 'subtitle')

    # 3) 页脚/页码：最底部的小字
    for b in bs:
        if b['y'] > page_h * 0.90 and b['pt'] <= 11:
            mark(b, 'footer')

    # 4) 指标：纯数字/数字+单位的短文本
    for b in bs:
        if id(b) in used:
            continue
        t = ''.join(b['texts']).strip()
        if re.fullmatch(r'[\d.,]+%?', t) or (re.fullmatch(r'[\d.,]+\s*\S{1,3}', t) and len(t) <= 6):
            mark(b, 'metric')

    # 5) 其余：按字号分组，出现次数 >=2 的组视为条目块
    rest = [b for b in bs if id(b) not in used]
    groups = {}
    for b in rest:
        groups.setdefault(round(b['pt']), []).append(b)
    for pt, group in sorted(groups.items(), key=lambda kv: -len(kv[1])):
        if len(group) >= 2:
            for b in group:
                mark(b, 'item')
            break
    # 6) 剩下的：小字号算标签，其它算正文
    for b in bs:
        if id(b) in used:
            continue
        mark(b, 'label' if b['pt'] <= 9.5 else 'body')

    # 写回 data-role
    out = section_html
    for b in sorted(bs, key=lambda x: -x['start']):
        tag = SHAPE_RE.search(b['html']).group(0)
        new_tag = tag[:-1] + f' data-role="{b.get("role", "body")}">'
        out = out[:b['start']] + b['html'].replace(tag, new_tag, 1) + out[b['end']:]
    return out, bs


def esc(t):
    return (t or '').replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;')


def replace_text(block_html, new_texts):
    """把块里的段落文字换掉：保持第一段样式，多段按行输出"""
    tag = SHAPE_RE.search(block_html).group(0)
    inner = block_html[len(tag):-len('</div>')]
    paras = P_RE.findall(inner)
    if not paras:
        return block_html
    style = paras[0][0]
    if len(new_texts) > 1:
        body = ''.join(f'<p style="{style}">{esc(t)}</p>' for t in new_texts)
    else:
        body = f'<p style="{style}">{esc(new_texts[0])}</p>'
    return tag + body + '</div>'


def fill(template_html, content):
    """content: {"slides":[{"type":"cover","title":..,"sub":..,"items":[..]}]}"""
    sections = SECTION_RE.findall(template_html)
    annotated = [annotate(s)[0] for s in sections]

    def roles_in(i):
        return [b for b in blocks(annotated[i]) if b.get('role')]

    used = set()

    def pick(kind, need_items=0):
        """挑结构最合适、还没用过的一页；都用过了就复用最好的一页"""
        cands = []
        for i in range(len(annotated)):
            rs = roles_in(i)
            items = len([b for b in rs if b['role'] == 'item'])
            has_title = any(b['role'] == 'title' for b in rs)
            if kind == 'cover':
                ok = has_title and items == 0
                score = (ok, -i)
            else:
                ok = has_title and items > 0
                score = (ok, min(items, need_items or items), -i)
            cands.append((i, score, i in used))
        cands.sort(key=lambda c: (c[2], c[1]), reverse=False)   # 先用没使用过的
        best = max(cands, key=lambda c: (c[1], not c[2]))
        used.add(best[0])
        return best[0]

    out_sections = []
    total_pages = len(content['slides'])
    for page_no, sl in enumerate(content['slides'], 1):
        kind = sl.get('type', 'list')
        if kind == 'cover':
            idx = 0
            used.add(0)
        elif kind == 'closing':
            idx = len(annotated) - 1
            used.add(idx)
        else:
            idx = pick('list', len(sl.get('items') or []))
        sec = annotated[idx]
        rl = roles_in(idx)
        items = sl.get('items') or []
        item_blocks = [b for b in rl if b['role'] == 'item']
        metric_blocks = [b for b in rl if b['role'] == 'metric']

        # 条目比模板块多：复制最后一块，按行距往下排
        extra = ''
        if item_blocks and len(items) > len(item_blocks):
            last = item_blocks[-1]
            dy = (last['y'] - item_blocks[-2]['y']) if len(item_blocks) >= 2 else last['h'] + 12
            for n in range(len(items) - len(item_blocks)):
                clone = re.sub(r'data-y="([\d.]+)"',
                               lambda m: 'data-y="%.1f"' % (float(m.group(1)) + dy * (n + 1)),
                               last['html'], count=1)
                extra += replace_text(clone, [items[len(item_blocks) + n]])

        # 从后往前替换（偏移以 annotated 为准）
        for b in sorted(rl, key=lambda x: -x['start']):
            role = b['role']
            if role == 'title' and sl.get('title'):
                new = replace_text(b['html'], [sl['title']])
            elif role == 'subtitle' and sl.get('sub'):
                new = replace_text(b['html'], [sl['sub']])
            elif role == 'item' and item_blocks:
                k = item_blocks.index(b)
                new = replace_text(b['html'], [items[k]]) if k < len(items) else ''
            elif role == 'body':
                # 模板里同一行的附加说明（旧内容）：不换掉就会留着上一版的话
                new = ''
            elif role == 'footer':
                new = b['html']
                for old in b['texts']:
                    m = re.search(r'(\d{1,3})\s*/\s*(\d{1,3})', old)
                    if m:
                        new = new.replace(old, '%02d / %02d' % (page_no, total_pages))
                if new == b['html']:
                    continue
            elif role == 'label':
                # 模板自己的章节导航（02 · 研究背景 / // 痛点）不能留到新稿里
                txt = ''.join(b['texts'])
                if '·' in txt or txt.strip().startswith('//') or re.fullmatch(r'\d{1,2}', txt.strip()):
                    new = replace_text(b['html'], [sl.get('section', '')]) if sl.get('section') else ''
                else:
                    continue
            elif role == 'metric' and sl.get('metrics'):
                k = metric_blocks.index(b)
                new = replace_text(b['html'], [sl['metrics'][k]]) if k < len(sl['metrics']) else ''
            else:
                continue
            sec = sec[:b['start']] + new + sec[b['end']:]
        out_sections.append(sec + extra)

    head = template_html[:template_html.index('<body>') + 6]
    return head + '\n'.join(out_sections) + '</body></html>'


def main():
    mode = sys.argv[1]
    src = sys.argv[2]
    html = open(src, encoding='utf-8').read()
    if mode == 'roles':
        sections = SECTION_RE.findall(html)
        out = []
        counts = {}
        for s in sections:
            a, bs = annotate(s)
            out.append(a)
            for b in bs:
                counts[b.get('role')] = counts.get(b.get('role'), 0) + 1
        open(sys.argv[3], 'w', encoding='utf-8').write(
            html[:html.index('<body>') + 6] + '\n'.join(out) + '</body></html>')
        print('roles:', counts)
    else:
        content = json.load(open(sys.argv[3], encoding='utf-8'))
        open(sys.argv[4], 'w', encoding='utf-8').write(fill(html, content))
        print('filled ->', sys.argv[4])


if __name__ == '__main__':
    main()
