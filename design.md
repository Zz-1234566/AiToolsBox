# DESIGN.md — Paper & Sticker（纸张贴纸风）

> 来源：`https://designed-to-scale.vercel.app`（System Design 互动课程站）
> 提取方式：实测 DOM 计算样式 + 截图比对，非猜测
> 用途：作为 AI 生成 UI 的风格规范（Google Stitch 的 DESIGN.md 思路）
> 版本：1.0 / 2026-11-27

---

## 1. 名称与定位

- **名称**：Paper & Sticker（纸感贴纸）
- **一句话**：米黄纸底上贴着描边纸片，全站等宽字，阴影只有一个方向。
- **气质**：工程手账 / 技术说明书 / 老式图书馆卡片盒。不是营销页，不是玻璃拟态。
- **适合**：教学、文档、编辑器、配置台、开发者工具、数据看板。
- **不适合**：电商促销、娱乐社交、需要"高级感留白"的品牌官网。

---

## 2. 设计系统概述

三条铁律，违反任何一条风格立刻崩：

1. **一切可见元素都有墨色描边**（1px–1.5px，`#1D1B18` 或 `#34302B`），包括卡片、按钮、标签、圆圈、插图、图例点。
2. **阴影只有右下方向**，且为硬阴影（`offset` 无模糊）或极短模糊；全站不存在第二个光源。
3. **全站单一字体**（等宽），层次只靠字号 / 字重 / 颜色明度，不靠字体混搭。

补充原则：

- 颜色**低饱和、纸质化**：底色是纸，墨色是字，点缀色像贴纸（黄 / 蓝 / 绿 / 橙），用量 < 10% 面积。
- 圆角**小且不统一**（5–14px），按钮 8px，卡片 9–12px，标签 13px（胶囊）。
- 分隔用**描边线**，不用大面积色块分栏；右栏只靠极浅的底色差（`#F7EFE4` vs `#FBF7F1`）。
- 数字全部等宽对齐，指标条天然成表。

---

## 3. 颜色

### 3.1 浅色（默认）

| Token | 值 | 用途 |
|---|---|---|
| `--paper` | `#F4EBE0` | 页面底色（米黄纸） |
| `--sheet` | `#FBF7F1` | 卡片/面板底（略白的纸） |
| `--sheet-2` | `#F7EFE4` | 次级面板（右栏讲解区） |
| `--ink` | `#1D1B18` | 主文字、描边、图标 |
| `--ink-2` | `#34302B` | 次级描边、次要标题 |
| `--muted` | `#6F6961` | 正文说明文字 |
| `--muted-2` | `#9A9286` | 标签、占位符、未选中的步骤名 |
| `--line` | `#C6BBAC` | 分隔线、卡片内细线 |
| `--line-soft` | `#E4DACA` | 最轻分隔（表格行） |

### 3.2 点缀色（贴纸）

| Token | 值 | 用途 |
|---|---|---|
| `--green`（选中） | `#CFE3B2` | 选中导航、主按钮、已完成对勾 |
| `--green-2` | `#E7EFD9` | 时间轴圆点、浅底标签 |
| `--green-ink` | `#12240F` | 绿底上的深字（可选，绿底上用 `--ink` 亦可） |
| `--yellow` | `#F6E6C9` | 提示标签、DNS/概念卡 |
| `--blue` | `#D4E4F0` | 第二类概念卡（服务端） |
| `--rust` | `#D0683A` | 强调、当前进度点、错误 |
| `--violet` | `#E3DCEA` | 第三类概念卡 |

> 规则：点缀色只做**整块填充**（卡片底、按钮底、圆圈底），**不做渐变、不做描边色**。

### 3.3 深色（独立一套暖黑，不是反色）

| Token | 值 |
|---|---|
| `--paper` | `#211E1A` |
| `--sheet` | `#28241F` |
| `--card` | `#26231E` |
| `--line` | `#342F28` |
| `--line-strong` | `#4F473D` |
| `--edge` | `#C6BFB7` |
| `--ink` | `#EFE6D6` |
| `--ink-2` | `#DDD3C2` |
| `--muted` | `#A3998B` |
| `--green` | `#3F4C2B` |
| `--green-2` | `#2E3B22` |
| `--green-3`（亮绿文字） | `#7FC278` |
| `--violet` | `#493563` |
| `--rust` | `#D0683A` |

> 深色下描边改为"亮边"（`--edge`），硬阴影改由 `--line-strong` 承担。

### 3.4 插图配色

- 线条 / 描边：`#1D1B18`（2px）
- 卡片正面：浅色（`#FBF8F4` 纸白、`#F6E6C9` 黄、`#D4E4F0` 蓝）
- 卡片侧面（等距投影面）：同色加深 12–18%
- 网格背景：`#E9DFD1` 细线，间距 24px，透明度 ~35%
- 数据流圆点：请求 `#D0683A`，响应 `#7FC278`，握手 `#B9B1A7`

---

## 4. 字体

### 4.1 字族

```css
--font: "JetBrains Mono", ui-monospace, SFMono-Regular, Menlo, monospace;
```

**全站只有一个字族**。中文回退：`"JetBrains Mono", "Noto Sans Mono CJK SC", ui-monospace, monospace`。

### 4.2 字号阶梯（实测）

| 名称 | 字号 | 字重 | 行高 | 字距 | 用途 |
|---|---|---|---|---|---|
| display | 30px | 800 | 1.12 | -0.45px | 页面主标题 h1 |
| title | 20px | 700 | 1.3 | -0.2px | 区块标题、面板标题 |
| subtitle | 16px | 700 | 1.35 | 0 | 卡片标题 |
| body | 13px | 400 | 1.4 | 0 | 正文、导航、按钮 |
| body-strong | 13px | 600/700 | 1.4 | 0 | 面包屑、按钮文字 |
| label | 11.5px | 600 | 1.4 | 0.2px | 标签、chip、步骤名 |
| micro | 10.5px | 600 | 1.4 | 0.4px | 图例、单位、kbd |
| metric | 14px | 700 | 1.2 | 0 | 指标数值（20ms） |

规则：
- 标题用**负字距**（-0.2 ~ -0.45px），正文用 0，标签用**正字距**（0.2–0.4px）——这是等宽字拉开层次的关键。
- 字重只用 400 / 600 / 700 / 800 四档，不用 300 和 900。

---

## 5. 间距与栅格

- 基准 **4px**，常用步长：4 / 8 / 12 / 16 / 20 / 24 / 32。
- 页面内边距：左右 24px、顶 16px、底 24px。
- 卡片内边距：16–20px；紧凑列表项 8–10px。
- 栏间距（gap）：16px。

### 5.1 三栏布局（实测于 1365×768）

| 区域 | 尺寸 | 说明 |
|---|---|---|
| 顶栏 | 高 **44px**，左右内边距 24px，底边 1px `--line` | 左 logo、中导航、右搜索/语言/主题/账号 |
| 左栏 | 宽 **242px**，内边距 `26px 13px 14px 25px` | 课程树，可滚动 |
| 中栏 | 自适应（1365 下 ≈ 820px） | 主舞台：面包屑 + 标题 + 指标 + 画布 + 时间轴 |
| 右栏 | 宽 **≈ 300px** | 上：当前步骤讲解；下：目标清单 |
| 底部 | 左栏底部固定进度条 | `PROGRESS 0 / 40` |

> 响应式：≤1280px 隐藏右栏（收进抽屉）；≤900px 左栏收起为图标条；移动端中栏单列。

---

## 6. 圆角与描边

| 元素 | 圆角 | 描边 |
|---|---|---|
| 按钮 / 导航 pill | 8px | 1.5px `--ink`（主）/ `--ink-2`（次） |
| 卡片 / 面板 | 9–12px | 1.5px `--ink-2` |
| 标签 chip | 13px（胶囊） | 1px `--ink-2` |
| 步骤圆点 | 50% | 1.5px `--ink` |
| 插图卡片 | 6–8px | 2px `--ink` |
| 输入框 | 8px | 1.5px `--ink-2`，focus 时 `--ink` + 2px 硬阴影 |

**禁止**：≥20px 的大圆角、全圆按钮（除 21px 步骤点）、无描边卡片。

---

## 7. 阴影（三层）

```css
/* 1. 贴纸硬阴影：按钮、选中项、标签 */
--pop-shadow: 1.5px 2.5px 0 var(--ink);

/* 2. 卡片：顶部内高光 + 底边细线 + 极短外投影，模拟纸的厚度 */
--card-shadow:
  inset 0 1px 0 rgba(255,255,255,.70),
  0 1px 0 rgba(80,60,35,.10),
  0 10px 22px -16px rgba(80,60,35,.45);

/* 3. 浮层（菜单、弹窗）：更大的同向硬阴影 */
--float-shadow:
  3px 4px 0 var(--ink),
  0 30px 60px -28px rgba(60,40,20,.55);
```

规则：
- 硬阴影 offset 与元素圆角成比例：8px 圆角配 `1.5px 2.5px`，12px 配 `3px 4px`。
- 阴影颜色**不用纯黑**，用暖褐 `rgba(80,60,35,·)`。
- 按下时：`translate(1.5px, 2.5px)` 且阴影归零（贴纸被按下去）。

---

## 8. 组件规范

### 8.1 顶栏

- 高 44px，底边 1px `--line`，背景 `--paper`（不透明，滚动时吸顶）
- 左：logo = 图标 24px + 文字 18px/800
- 中：导航项 = 高 28px、左右内边距 24px、圆角 8px
  - 选中药丸：底 `--green`，文字 `--ink`，`--pop-shadow`
  - 未选中：透明底、无描边、文字 `--ink`
- 右：搜索框（230px 宽，高 28px，圆角 7px，左侧图标 14px，右侧 `Ctrl K` 提示 micro 字，`--muted-2`）+ 语言切换 + 主题切换 + 账号按钮

### 8.2 课程树（左栏）

- 章节行：emoji 16px + 名称 13px/600 + 右侧完成度 `0/3`（11.5px，`--muted-2`）
- 小节行：缩进 20px，高 26px，圆角 6px
- 选中：底 `--green`，左侧 3px `--ink` 竖条，文字 700
- 折叠箭头：实心三角 8px，`--ink-2`

### 8.3 面包屑 + 标题行

```
01. Foundations  /  Lesson 1 of 3          ← 14px/600，分隔符 --muted-2
How a Request Travels                      ← 30px/800，-0.45px
```

- 标题右侧放 meta chips：`⏱ 10 min`、`📊 Beginner`、`🔢 10 steps`
  - chip：高 20px、圆角 13px、11.5px/600、底色 `--yellow`、1px `--ink-2` 描边、内顶高光

### 8.4 指标条（Metric bar）

- 一行 5 格，每格：micro 标签（10.5px，`--muted-2`，带 10px 图标）+ 数值（14px/700）
- 格间 1px `--line` 竖分隔，整条外框 1.5px `--ink-2`、圆角 9px、底 `--sheet`
- 数值变化时用 `--rust` 闪一下（120ms）

### 8.5 主画布（Illustration canvas）

- 背景 `--sheet`，内嵌 24px 网格（`--line` 35% 透明度），四周 1.5px `--ink-2`、圆角 10px
- 画布内元素全部 2px 描边 + 4px 硬阴影
- 右下角放图例：12px 圆点 + 文字（micro），三项横排
- 右上角放工具：`⟳ Replay`、`ⅱ Pause`（见 8.9）

### 8.6 底部步骤时间轴

- 一行 N 个节点，节点直径 **21px**、1.5px 描边、底 `--green-2`、数字 11.5px/700
- 当前节点：底 `--sheet`、外圈 2px `--ink`、数字 800、下方文字 600
- 已完成：底 `--green`，数字 700
- 未开始：底透明、描边 `--line`、文字 `--muted-2`
- 节点间连线：1.5px `--line`；已完成段 `--ink-2`
- 节点下方标签：10.5px，居中，单行不换行
- 右上角显示 `Step 4 of 10`（micro，`--muted-2`）

### 8.7 右侧讲解栏

- 底 `--sheet-2`，无外框，仅左侧 1px `--line`
- 顶部：`STEP 4 / 10`（micro，`--muted-2`）+ 右侧类型标签 `TECHNIQUE`（chip，`--violet` 底）
- 标题 16px/700，正文 13px/1.55，`--muted`
- 变化块：标题 micro `WHAT CHANGED`，内容前加 `+` 号 `--green-3`，行高 1.6
- 底部按钮组见 8.8，按钮下加一行 kbd 提示：`[ ] step · R replay · Space pause`

### 8.8 按钮

| 类型 | 规格 |
|---|---|
| 主按钮 | 高 31px、圆角 8px、左右内边距 14–16px、底 `--green`、1.5px `--ink` 描边、文字 13px/700、`--pop-shadow`、右侧箭头 `→` |
| 次按钮 | 同上但底 `--sheet`、描边 `--ink-2`、`0 1.5px 0` 阴影、文字 13px/600 |
| 图标按钮 | 28×28、圆角 8px、1.5px 描边、图标 14px |
| 文本按钮 | 无底无边、13px/600、hover 加 2px 下划线 |

- hover：`translate(-0.5px,-0.5px)`，阴影 `2px 3px 0`
- active：`translate(1.5px,2.5px)`，阴影 `0 0 0`
- disabled：底 `--paper`、描边 `--line`、文字 `--muted-2`、阴影无

### 8.9 kbd 提示

```html
<kbd>R</kbd>
```

- 1px `--line` 描边、圆角 4px、底 `--sheet`、10.5px、`--muted-2`、内边距 `1px 4px`

### 8.10 清单（You'll learn）

- 行高 26px，行距 4px
- 已完成：16px 方块 `--green` 底 + 1.5px `--ink` 描边 + 黑色对勾
- 未完成：16px 方块透明底 + 1.5px `--ink-2` 描边
- 文字 13px，完成项不加删除线、不变灰（靠形状区分）

### 8.11 进度条（左下）

- 外框 1.5px `--ink-2`、圆角 8px、底 `--sheet`、内边距 8px 12px
- 左 `PROGRESS`（micro，`--muted-2`）+ 右 `0 / 40`（13px/700）

---

## 9. 插图规范（等距 / isometric）

- 视角：等距俯视 30°，所有卡片共用同一投影方向
- 每张卡片 = 正面矩形（浅色）+ 顶面平行四边形（亮 8%）+ 侧面平行四边形（暗 14%）
- 描边 2px `--ink`，圆角 6px，阴影 `4px 6px 0 rgba(29,27,24,.25)`
- 卡内图标：线性图标 24px，2px 描边，居中
- 卡片下方可挂"标签牌"（如 `cached · 5 min`）：胶囊、1.5px 描边、`--sheet` 底、micro 字
- 连线：2px `--ink` 带箭头；移动的数据包 = 6px 圆点，`--rust` / `--green`
- 单个画布最多 4 个主体卡片，超过则拆页

---

## 10. 动效

| 场景 | 时长 | 缓动 |
|---|---|---|
| 按钮 hover / 按压 | 90–120ms | `ease-out` |
| 面板切换、步骤切换 | 220ms | `cubic-bezier(.2,.8,.2,1)` |
| 数据包沿路径移动 | 600–900ms / 段 | `linear`（可循环） |
| 数值跳动 | 120ms 高亮闪 | `ease-out` |
| 绘制/揭示（路径、连线） | 400ms | `ease-in-out` |

规则：
- 动效只做**位移与透明度**，不做缩放弹跳、不做模糊。
- 数据包移动必须与右侧讲解文字同步（同一状态机）。
- 提供 `Replay` / `Pause`，并暴露快捷键（`R` / `Space`）。

---

## 11. 交互约定

- 步骤可键盘前后切换：`[` `]`
- 当前步骤在时间轴、画布、右栏、指标条**四处同时高亮**——单一状态源
- 右侧"WHAT CHANGED"只显示**本步增量**，不重复历史
- 搜索框常驻顶栏，`Ctrl K` 聚焦
- 侧栏选中项与 URL 绑定（可分享、可刷新恢复）

---

## 12. Do / Don't

**Do**
- 所有卡片加 1.5px 墨色描边
- 阴影统一右下，硬阴影配小圆角
- 全站等宽字，用字重和字距分层
- 点缀色整块填充，单屏不超过 3 种
- 图标用线性 + 2px 描边，与插图语言一致
- 数字右对齐或等宽对齐

**Don't**
- 不加模糊阴影 / 毛玻璃 / 渐变（除插图侧面色阶）
- 不用 20px 以上圆角、不用全圆按钮
- 不混第二种字体
- 不用纯黑 `#000`（描边用 `#1D1B18`）
- 不用大色块分栏代替描边分隔
- 不做多光源（内阴影只能有顶部 1px 高光这一处）
- 不用 emoji 当主图标（可当章节标识，尺寸不超过 16px）

---

## 13. 组件样式速查（可直接复制）

```css
:root {
  --paper:#F4EBE0; --sheet:#FBF7F1; --sheet-2:#F7EFE4;
  --ink:#1D1B18; --ink-2:#34302B;
  --muted:#6F6961; --muted-2:#9A9286;
  --line:#C6BBAC; --line-soft:#E4DACA;
  --green:#CFE3B2; --green-2:#E7EFD9;
  --yellow:#F6E6C9; --blue:#D4E4F0; --violet:#E3DCEA; --rust:#D0683A;
  --font:"JetBrains Mono","Noto Sans Mono CJK SC",ui-monospace,monospace;
  --pop-shadow:1.5px 2.5px 0 var(--ink);
  --card-shadow: inset 0 1px 0 rgba(255,255,255,.7), 0 1px 0 rgba(80,60,35,.1), 0 10px 22px -16px rgba(80,60,35,.45);
  --radius:12px;
}

.card {
  background: var(--sheet);
  border: 1.5px solid var(--ink-2);
  border-radius: var(--radius);
  box-shadow: var(--card-shadow);
}

.chip {
  height: 20px; padding: 0 11px;
  display: inline-flex; align-items: center; gap: 6px;
  font: 600 11.5px/1 var(--font);
  background: var(--yellow);
  border: 1px solid var(--ink-2);
  border-radius: 13px;
  box-shadow: inset 0 1px 0 rgba(255,255,255,.6);
}

.btn {
  height: 31px; padding: 0 15px;
  font: 700 13px/1 var(--font);
  color: var(--ink); background: var(--green);
  border: 1.5px solid var(--ink); border-radius: 8px;
  box-shadow: var(--pop-shadow);
  transition: transform .1s ease-out, box-shadow .1s ease-out;
}
.btn:hover  { transform: translate(-.5px,-.5px); box-shadow: 2px 3px 0 var(--ink); }
.btn:active { transform: translate(1.5px,2.5px);  box-shadow: 0 0 0 var(--ink); }
.btn--ghost { background: var(--sheet); border-color: var(--ink-2); box-shadow: 0 1.5px 0 var(--ink-2); }

.h1 { font: 800 30px/1.12 var(--font); letter-spacing: -.45px; color: var(--ink); }
.body { font: 400 13px/1.4 var(--font); color: var(--muted); }
.label { font: 600 11.5px/1.4 var(--font); letter-spacing: .2px; color: var(--muted-2); }
```

---

## 14. 生成提示词（交给 AI 时直接附上）

```
使用 DESIGN.md「Paper & Sticker」风格生成页面：
- 米黄纸底 #F4EBE0，卡片 #FBF7F1，全部 1.5px 墨色 #1D1B18 描边
- 单一等宽字体 JetBrains Mono；标题 30px/800/-0.45px，正文 13px/400，标签 11.5px/600/+0.2px
- 阴影仅右下硬阴影 1.5px 2.5px 0 #1D1B18，按钮按压时位移抵消阴影
- 小圆角：按钮 8px、卡片 9–12px、标签 13px 胶囊
- 点缀色整块填充：绿 #CFE3B2（选中/主按钮）、黄 #F6E6C9、蓝 #D4E4F0、橙 #D0683A（强调）
- 三栏：顶栏 44px、左栏 242px、右栏 300px、中栏自适应
- 图标线性 2px 描边；插图等距、统一光源；数据流圆点 6px
- 不要渐变、不要模糊阴影、不要大圆角、不要第二种字体
```

---

## 15. 落地检查清单

- [ ] 所有卡片/按钮/标签都有描边
- [ ] 阴影方向全部一致（右下），无模糊大阴影
- [ ] 只有一个字族，字号符合阶梯表
- [ ] 点缀色单屏 ≤ 3 种且为整块填充
- [ ] 描边色是 `#1D1B18` 系，不是纯黑
- [ ] 圆角 ≤ 14px（除 21px 步骤点）
- [ ] 数字等宽对齐，指标成表
- [ ] 深色模式用暖黑一套，不是简单反色
- [ ] 快捷键与状态单源（时间轴/画布/右栏同步）
