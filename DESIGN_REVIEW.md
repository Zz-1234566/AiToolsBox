# Design Review: 智能体页（智小T）+ 全站主题一致性

Reviewed against: `design.md`（Paper & Sticker / 纸张贴纸）与 `code/aiTools_frontend/src/styles/theme-spec-brutal.md`（黑白橙落地规范）
Philosophy: Paper & Sticker，当前实现按品牌做了「黑白橙」新粗野改编
Date: 2026-12-01

> **说明**：项目里没有 `.design/<feature>/DESIGN_BRIEF.md`。根目录的 `design.md` 与
> `theme-spec-brutal.md` 在“等宽字体 / 圆角 / 点缀色”三处互相冲突（详见 Should Fix #1），
> 本报告同时对照两份规范，并明确标出需要产品或设计拍板的地方。
>
> 本轮只做审查：**未修改任何业务代码**。为完成视觉审查临时新建过一条测试对话，已删除；
> 主题最后恢复为用户原来的「黑白橙」。

---

## Screenshots Captured

| Screenshot | Breakpoint | Description |
|---|---|---|
| `screenshots/review-agent-empty-desktop-1280.png` | Desktop 1280×800 | 智能体空态；750px 居中应用框，底栏未收口 |
| `screenshots/review-agent-empty-tablet-768.png` | Tablet 768×1024 | 同页在 768 下整体放大，底部输入条被底栏压住 |
| `screenshots/review-agent-empty-mobile-375.png` | Mobile 375×812 | 空态基准：建议问题、头像、输入条 |
| `screenshots/review-agent-conversation-desktop-1280.png` | Desktop 1280×800 | 历史对话（中断态）+ 错误提示 |
| `screenshots/review-agent-conversation-tablet-768.png` | Tablet 768×1024 | 768 下对话态，组件尺寸翻倍 |
| `screenshots/review-agent-conversation-mobile-375.png` | Mobile 375×812 | 对话态、用户气泡、回答操作按钮 |
| `screenshots/review-agent-table-desktop-1280.png` | Desktop 1280×800 | Markdown 表格 + 技能已选中的输入条 |
| `screenshots/review-agent-table-mobile-375.png` | Mobile 375×812 | 4 列表格在 375 下的密度 |
| `screenshots/review-agent-typed-mobile-375.png` | Mobile 375×812 | 已输入待发送状态：橙色发送键与空输入时无区别 |
| `screenshots/review-agent-running-mobile-375.png` | Mobile 375×812 | 生成中：任务规划卡、双层“正在思考”、停止键 |
| `screenshots/review-agent-answer-mobile-375.png` | Mobile 375×812 | 完成态：列表层级、免责声明、操作按钮 |
| `screenshots/review-agent-skill-menu-mobile-375.png` | Mobile 375×812 | 技能浮层：搜索框、分组、chip、最后一行被裁 |
| `screenshots/review-agent-skill-menu-bottom-zoom.png` | Mobile 375×812 | 技能浮层底边放大，确认列表被截断 |
| `screenshots/review-agent-model-menu-mobile-375.png` | Mobile 375×812 | 模型选择浮层（2px 描边 + 5px 硬阴影） |
| `screenshots/review-agent-drawer-mobile-375.png` | Mobile 375×812 | 对话抽屉、新建对话主按钮 |
| `screenshots/review-agent-delete-dialog-mobile-375.png` | Mobile 375×812 | 删除确认弹窗：破坏性操作用了主色橙色 |
| `screenshots/review-agent-topbar-zoom-mobile-375.png` | Mobile 375×812 | 顶栏菜单键/头像描边与阴影关系 |
| `screenshots/review-agent-empty-dark-mobile-375.png` | Mobile 375×812 | 深色主题（旧主题）对照：圆角/软阴影语言 |
| `screenshots/review-agent-light-mobile-375.png` | Mobile 375×812 | 浅色主题（旧主题）对照 |
| `screenshots/review-agent-light-desktop-1280.png` | Desktop 1280×800 | 浅色主题在桌面被拉满 1264px，无应用框 |
| `screenshots/review-home-brutal-mobile-375.png` | Mobile 375×812 | 首页：品牌头、主按钮、跑马灯横向工具条 |
| `screenshots/review-home-brutal-desktop-1280.png` | Desktop 1280×800 | 首页桌面：内容 750px，底栏 1280px |
| `screenshots/review-settings-mobile-375.png` | Mobile 375×812 | 设置页主题选择器（三套主题并存） |

> All screenshots are in `screenshots/` at the project root.

---

## Summary

「黑白橙」在 375 宽度下已经形成一套辨识度很高的语言：2px 墨线、右下硬阴影、零圆角、米白纸底、单一橙色主操作，整体完成度明显高于之前的页面。但本次审查发现 **4 个必须修的问题**：768 平板断点整页放大一倍、键盘完全无法触达按钮、白字压橙的对比度只有 3.07:1、桌面端底栏没有跟着 750px 应用框收口。另有输入条与消息卡左右不对齐、橙色用量失控、回答操作按钮退回圆角软风格等一致性问题。最大的方向性问题是：`design.md` 定义的 Paper & Sticker 三个签名（等宽字、5–14px 小圆角、绿色贴纸点缀）在当前实现里一个都没保留，实际落成了另一套「黑白橙新粗野」。

---

## Must Fix

1. **768 断点整页尺寸翻倍（平板不可用）**
   同一页面在 375 与 768 下实测：输入条 `359×129` → `735×256`，欢迎标题 `22px` → `45px`，建议卡 `48px` → `98px` 高。原因是页面宽度超过 750 后 `rpx` 继续按视口放大，而桌面收口只写在 `@media (min-width: 1024px)`（`src/styles/brutal/index.css:141-153`），750–1023 区间没有任何约束。见 [`screenshots/review-agent-empty-tablet-768.png`] 与 [`screenshots/review-agent-conversation-tablet-768.png`]，输入条底部被 70px 底栏压住。
   _Fix: 把 750px 收口从 `min-width:1024px` 下移到 `min-width:768px`，让 768 也走固定宽度；关键控件（输入条、底栏、按钮）改用 px/rem，避免 `rpx` 随视口线性放大。_

2. **键盘 / 读屏用户无法操作页面**
   Tab 键实测只在输入框与 `body` 之间循环：`INPUT → BODY → INPUT → BODY`。菜单、建议问题、技能、模型、发送、复制/引用/重新生成全部是 `<view @click>`，没有 `role`、`tabindex`、`aria-label`（`src/pages/agent.vue` 全文）。复制/引用/重新生成还是纯图标按钮。
   _Fix: 可点击元素统一改为可聚焦语义（`role="button" tabindex="0"` + 回车/空格），图标按钮补 `aria-label`；给所有可聚焦元素补 `:focus-visible` 的 2px 橙色外圈（theme-spec 已有该约定但未实现）。_

3. **对比度不达 AA**
   - 白字压橙 `#FFFFFF on #F5671D` = **3.07:1**：用户气泡正文（13.5px，`agent.css:29-35`）、“新建对话”、删除弹窗的“删除”按钮。正文/14px 粗体均需 4.5:1。
   - 橙图标压灰底 `#F5671D on #E9E6DE` = **2.46:1**：回答卡下方的复制/引用/重新生成（`agent.vue:1720-1737`），低于非文本 3:1。
   - `#9A9286` 压白 = 3.07:1，用于 10.5px 标签也不合格。
   见 [`screenshots/review-agent-conversation-mobile-375.png`]、[`screenshots/review-agent-delete-dialog-mobile-375.png`]。
   _Fix: 橙底文字改用墨色 `#111`（约 6.2:1），或把橙压深到 `#C4500F` 再配白字；操作图标改 `#111`。_

4. **桌面端底栏没有跟随 750px 应用框**
   内容区在 1280 下是 `x=265…1015`（750px），底栏却是 `0…1280`，5 个 tab 中心落在 128/256…，与内容完全错位；首页与智能体页都一样。见 [`screenshots/review-home-brutal-desktop-1280.png`]、[`screenshots/review-agent-table-desktop-1280.png`]。
   _Fix: 在 `index.css:141` 的桌面收口里同时限制 `uni-tabbar` / `.uni-tabbar`：`width:750px; left:50%; transform:translateX(-50%)`，并让底栏左右边框与 `#app` 的 2px 外框对齐。_

5. **首页跑马灯无法暂停，也没有 reduced-motion**
   `src/pages/index.vue:183-195` 用 `setInterval` 每帧推进 0.9px 持续滚动，仅触摸后暂停 2.5s；没有暂停按钮，全项目也没有 `prefers-reduced-motion`。这违反 WCAG 2.2.2（超过 5 秒的自动运动需可暂停）。见 [`screenshots/review-home-brutal-mobile-375.png`]。
   _Fix: 增加“暂停/播放”控件或悬停/聚焦暂停；在 `@media (prefers-reduced-motion: reduce)` 下停用滚动与入场动画。_

---

## Should Fix

1. **规范冲突需要拍板：等宽字 / 圆角 / 点缀色**
   `design.md` 的三条签名是：全站等宽（JetBrains Mono，标题负字距、标签正字距）、圆角 5–14px、绿色 `#CFE3B2` 作贴纸点缀；`theme-spec-brutal.md` 则是：零圆角、纯黑描边、橙色 `#F5671D` 作唯一强调。实测全站字体是 `"Noto Sans SC"`，`0px` 圆角，橙色强调，即**完全采用后者**。这不是 bug，但意味着 `design.md` 目前只是“参考文档”，不是验收标准。见 [`screenshots/review-agent-empty-mobile-375.png`]。
   _Decision: 二选一——(a) 承认黑白橙是新方向，更新/归档 `design.md`；(b) 把等宽字（中文回退 `Noto Sans Mono CJK SC`）、数字 `font-variant-numeric: tabular-nums`、5–14px 圆角逐步迁回。两者混用会继续产生“同一产品两套语言”。_

2. **消息卡比输入条窄 16px**
   `.chat { padding: 8rpx 32rpx 24rpx }`（`agent.vue:1520`）给消息区左右各 16px，而顶栏/输入条走全站 `16rpx`（8px）。1280 下实测回答卡 `x=289`、输入条 `x=273`；375 下是 `24` vs `8`，卡片右边也短一截，肉眼可见。见 [`screenshots/review-agent-table-desktop-1280.png`]。
   _Fix: `.chat` 左右改为 `16rpx`，与顶栏、输入条共用同一条留白。_

3. **橙色用量失控，且阴影用了点缀色**
   同一屏里橙色出现在：用户气泡整块、发送键、底栏选中、头像橙色硬阴影（`agent.css:219-228`）、复制/引用/重新生成 3 个图标、“技能”标签、技能浮层字母块；错误卡还把阴影写成红色（`agent.vue:2206-2209`）。而 `agent.css:3` 的注释写的是“橙色的发送键是整页唯一的亮色”，`theme-spec` 写的是“一屏最多两处”“阴影统一 `#111`”。见 [`screenshots/review-agent-answer-mobile-375.png`]。
   _Fix: 普通态最多保留“主操作 + 当前选中”两处橙；头像/错误卡阴影回归 `#111`；错误只用红色描边+文字，不用红色阴影。_

4. **回答操作按钮退回了另一套设计语言**
   复制/引用/重新生成是 `18rpx`（9px）圆角、灰底、无描边（`agent.vue:1721-1737`），重新生成还是正圆；周围卡片是零圆角 + 2px 墨线。见 [`screenshots/review-agent-answer-mobile-375.png`]。
   _Fix: 改成 0 圆角、2px `#111` 描边、`2px 2px 0` 硬阴影的方形图标按钮，与输入条按钮同族。_

5. **输入条内部按钮不统一**
   `.composer__skill` 是 1px 描边且没有阴影（`agent.css:10-14`），`+`/模型/发送是 2px 描边 + 硬阴影（`agent.css:190-215`）。同一行里“技能”看起来明显更轻。见 [`screenshots/review-agent-running-mobile-375.png`]。
   _Fix: 统一 2px 描边 + `2px 2px 0 #111`；选中态才用橙底。_

6. **移动端触控目标低于 44×44**
   顶栏菜单 30×30、`+` 30×30、发送 30×30、模型 81×30、模型菜单项 35 高、技能 chip 30 高。相邻按钮间距 4–8px。见 [`screenshots/review-agent-topbar-zoom-mobile-375.png`]。
   _Fix: 交互元素最小 44×44（或 88rpx），图标可保持 20px 但热区撑到 44；相邻热区间距 ≥8px。_

7. **技能浮层的搜索框没有输入框语言**
   灰底 `#E9E6DE`、无描边、无阴影（`agent.vue:1961`），与全站“白底 + 2px 墨线 + 3px 硬阴影”的输入框不一致；浮层最后一行还被 2px 底边齐平切掉，没有底部留白或滚动提示。见 [`screenshots/review-agent-skill-menu-mobile-375.png`] 与 [`screenshots/review-agent-skill-menu-bottom-zoom.png`]。
   _Fix: 搜索框改成标准输入框样式（含 `:focus` 橙色外圈）；列表底部补 12–16px 内边距，或让 5 个技能刚好放下。_

8. **发送键没有禁用态**
   输入为空时仍然是完整橙色、`opacity:1`、无 `disabled`（实测 `.composer__send` 只有空 class）。桌面端可点击元素 `cursor:auto`，没有 hover 提示。见 [`screenshots/review-agent-empty-mobile-375.png`]。
   _Fix: 空输入时按 theme-spec 的 disabled（底 `#F3F1EC`、描边 `#9A9286`、文字 `#9A9286`、无阴影）；桌面补 `cursor:pointer` 与 hover 位移。_

9. **删除是破坏性操作，却用了主操作橙**
   弹窗里“删除”是橙底白字，与“新建对话/发送”同一语义；背后遮罩几乎不压暗，两个层级视觉上同时抢。见 [`screenshots/review-agent-delete-dialog-mobile-375.png`]。
   _Fix: 破坏性按钮用 `#C0392B` 描边+文字（或红底黑字），遮罩加 40% 墨色；弹窗内做焦点圈定。_

10. **桌面收口只覆盖「黑白橙」**
    `index.css:141` 的选择器都带 `[data-page-theme='brutal']`；浅色/深色主题在 1280 下输入条宽约 1256–1264px、建议卡拉满整屏（实测），没有应用框。见 [`screenshots/review-agent-light-desktop-1280.png`] vs [`screenshots/review-agent-empty-desktop-1280.png`]。
    _Fix: 如果浅色/深色仍要对外提供，把桌面上限宽抽成与主题无关的规则；否则在设置页标注“仅移动端适配”。_

11. **Markdown 列表层级不清**
    回答里 `1./2./3.` 分组标题和其下的 `•` 子项几乎同一缩进（`•` x≈57，`2.` x≈52），分组感靠字重硬撑。见 [`screenshots/review-agent-answer-mobile-375.png`]。
    _Fix: 嵌套列表加 16–20px 缩进，分组标题上增加 8–12px 间距；或把分组标题渲染成小标题而不是有序列表。_

---

## Could Improve

1. **生成中出现两套“正在思考”**：任务规划卡内有转圈 + “正在思考… / 思考中 1.1s”，卡片外又有一行带动画的“正在思考”。保留一处即可。见 [`screenshots/review-agent-running-mobile-375.png`]。
2. **运行中显示“总耗时 1.2s”**：尚未结束却说“总耗时”，建议改成“已用时”，结束后再显示总耗时。
3. **4 列表格在 375 下过密**：单行要折成 2–3 行（`review-agent-table-mobile-375.png`）。可给表格 `min-width` + 横向滚动提示，或在窄屏改成“键值卡”堆叠。
4. **对话首条消息离顶栏只有 4px**：`.chat` 顶部内边距 `8rpx`，滚动到顶时卡片几乎贴住页头，建议 12–16px。
5. **技能浮层最后一行与底边相切**（已列 Should #7），同时 5 条技能里只有 4 条完整可见，建议按内容自适应高度，避免“刚好切一半”的观感。
6. **模型按钮文案 11px 且带一个旋转后像括号的箭头**（`agent.css:207-215`），第一眼像“默认模型（”。建议 12–13px，箭头换成标准 chevron 图标。
7. **欢迎页 eyebrow 10px** 偏小，且桌面/平板下与居中标题的轴线不一致（`review-agent-empty-desktop-1280.png` 为左对齐、`review-agent-light-desktop-1280.png` 为居中）。
8. **复制/引用/重新生成没有文字提示**，桌面端应补 tooltip（配合 Must #2 的 `aria-label`）。
9. **首页跑马灯两侧露出半张卡**：持续滚动时是正常现象，但建议加左右渐隐蒙版，让边缘不出现“被裁一半”的卡片（`review-home-brutal-mobile-375.png`）。
10. **数字没有等宽对齐**：步数、耗时、日期建议 `font-variant-numeric: tabular-nums`，与 `design.md` 的“指标成表”一致。
11. **抽屉里每条对话都常驻“×”**，视觉噪音偏大且热区小；可改为选中/长按后出现，或至少 44px 热区。

---

## What Works Well

- **语言统一（375 下）**：2px 墨线 + 右下 4px 硬阴影 + 零圆角 + 米白纸底，几乎每个卡片/按钮/浮层都遵守，第一眼就能认出这是同一套系统。
- **输入条是页面的视觉锚点**：单张带框卡片收住所有操作，橙色发送键明确唯一，比旧版（圆角胶囊 + 软阴影）清晰得多。
- **任务规划卡的信息设计**：步骤数、耗时、当前步骤同卡呈现，运行/完成/中断三种状态都有对应结构；错误卡还给了“可能的原因”列表和“重试”，不是一句报错。
- **空态建议是真实任务**（生成总结、提取重点、整理纪要），点击即发，不是装饰性占位文案。
- **图标体系**：Tab、顶栏、技能、回答操作都换成了线性 SVG，比 emoji 统一；Tab 选中态的橙色下划线也稳定。
- **破坏性操作有二次确认**，且弹窗是自绘主题弹窗而不是原生 `showModal`，品牌一致。
- **桌面 750px 应用框 + 2px 外框**的思路是对的，只需要把底栏和其他主题一起纳入。
- **375 的字号与密度舒适**：正文 13px、标题 22px、卡片内边距 10–12px，长回答可读，没有出现横向滚动。
- **当前状态未污染用户数据**：审查用的测试对话已删除，主题已恢复为「黑白橙」。

---

### 未覆盖 / 需要下一轮验证

- 新一轮“运行失败”错误卡（`err-card`）没有真实触发，只验证了历史消息的中断态。
- 文件上传、图片产物、PPT 产物卡、长对话滚动性能未做视觉检查。
- 浅色/深色主题只做了智能体页对照，其余页面仍是同样的旧语言（圆角 + 软阴影），若两套主题继续并存，需要单独一轮一致性审查。
