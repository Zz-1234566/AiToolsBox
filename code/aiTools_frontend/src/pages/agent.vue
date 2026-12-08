<template>
  <view class="page">
    <!-- #ifdef APP-PLUS -->
    <sse-renderjs />
    <!-- #endif -->

    <view class="topbar">
      <view class="topbar__left">
        <view class="topbar__menu" @click="openDrawer">
          <svg viewBox="0 0 24 24"><path d="M4 6h16M4 12h16M4 18h16"/></svg>
        </view>
        <view class="topbar__text">
        <text class="topbar__title">智小T</text>
          <text class="topbar__sub">把复杂任务交给小T，自动调用工具完成</text>
        </view>
      </view>
      <view class="topbar__avatar">
        <view class="ai-avatar-wrap" :class="robotStateClass">
          <view class="ai-avatar">
            <!-- 浅色/深色：真实机器人贴图；黑白橙主题：下方线性 SVG（见 agent.css 的显隐规则） -->
            <image class="ai-avatar__img" src="/static/ref/robot-typing-head.png" mode="aspectFit" />
            <!-- 颜色走 CSS 变量，随主题切换（见 styles/brutal/agent.css 与下方默认值） -->
            <svg class="ai-avatar__svg" viewBox="0 0 48 48" fill="none">
              <path class="ai-av-line" d="M24 10.5V6" stroke-width="2.4" stroke-linecap="round"/>
              <circle class="ai-av-accent" cx="24" cy="4.6" r="3.1" stroke-width="1.6"/>
              <circle class="ai-av-accent" cx="7.4" cy="26.5" r="4.8" stroke-width="2"/>
              <circle class="ai-av-accent" cx="40.6" cy="26.5" r="4.8" stroke-width="2"/>
              <rect class="ai-av-face" x="7.4" y="10.6" width="33.2" height="27.4" rx="9.2" stroke-width="2.4"/>
              <rect class="ai-av-mask" x="11.4" y="15.6" width="25.2" height="17" rx="7.2"/>
              <circle class="ai-av-eye" cx="19.2" cy="24.1" r="2.9"/>
              <circle class="ai-av-eye" cx="28.8" cy="24.1" r="2.9"/>
            </svg>
          </view>
          <view v-if="stateBadge" class="ai-badge">
            <text v-if="stateBadge === 'question'" class="ai-badge__q">?</text>
            <svg v-else class="ai-badge__ico" viewBox="0 0 24 24" fill="none"
                 stroke="#F5671D" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round">
              <path d="M9 18h6M10 21h4"/>
              <path d="M12 3a6 6 0 00-3.4 10.9V16h6.8v-2.1A6 6 0 0012 3z"/>
            </svg>
          </view>
        </view>
      </view>
    </view>

    <!-- 欢迎态 -->
    <view v-if="!started" class="welcome">
      <text class="welcome__eyebrow">YOUR AI WORKSPACE</text>
      <text class="welcome__t1">你好，我是智小T</text>
      <text class="welcome__t2">有什么可以帮你？</text>
      <text class="sugs__label">试试这样问我：</text>
      <view class="sugs">
        <view class="sug" @click="goal = '帮我生成一份工作总结，并列出待办事项'; onStart()">
          <svg class="sug__ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round">
            <path d="M14 3H7a2 2 0 00-2 2v14a2 2 0 002 2h10a2 2 0 002-2V8l-5-5z"/><path d="M14 3v5h5"/><path d="M9 13h6M9 17h4"/>
          </svg>
          <text class="sug__t">帮我生成一份工作总结，并列出待办事项</text>
          <text class="sug__chev">›</text>
        </view>
        <view class="sug" @click="goal = '提取这份文档的重点内容'; onStart()">
          <svg class="sug__ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round">
            <path d="M8 6h12M8 12h12M8 18h12"/><circle cx="4" cy="6" r="1.3" fill="currentColor" stroke="none"/>
            <circle cx="4" cy="12" r="1.3" fill="currentColor" stroke="none"/><circle cx="4" cy="18" r="1.3" fill="currentColor" stroke="none"/>
          </svg>
          <text class="sug__t">提取这份文档的重点内容</text>
          <text class="sug__chev">›</text>
        </view>
        <view class="sug" @click="goal = '把这段会议录音整理成会议纪要'; onStart()">
          <svg class="sug__ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round">
            <rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5.5 11a6.5 6.5 0 0013 0"/><path d="M12 17.5V21"/>
          </svg>
          <text class="sug__t">把这段会议录音整理成会议纪要</text>
          <text class="sug__chev">›</text>
        </view>
      </view>
    </view>

    <!-- 对话态 -->
    <scroll-view v-else scroll-y class="chat" :scroll-into-view="scrollAnchor" scroll-with-animation>
      <!-- 历史消息回放（切换会话时加载） -->
      <block v-for="(hm, hi) in historyMessages" :key="'h' + hi">
        <view v-if="hm.role === 'user'" class="msg msg--me">
          <view class="me-col">
            <view class="bubble bubble--me">{{ hm.content }}</view>
            <view v-if="histFiles(hm).length" class="files">
              <view v-for="(f, fi) in histFiles(hm)" :key="'f' + fi" class="file">
                <view class="file__ico">
                  <template v-if="fileKind(f.name) === 'doc'"><svg class="attach-ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M14 3H7a2 2 0 00-2 2v14a2 2 0 002 2h10a2 2 0 002-2V8l-5-5z"/><path d="M14 3v5h5"/><path d="M9 13h6M9 17h4"/></svg></template>
                  <template v-else-if="fileKind(f.name) === 'image'"><svg class="attach-ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="4" width="18" height="16" rx="2"/><circle cx="8.5" cy="9.5" r="1.4"/><path d="M21 16l-5-5-9 9"/></svg></template>
                  <template v-else-if="fileKind(f.name) === 'audio'"><svg class="attach-ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M9 18V6l10-2v12"/><circle cx="6" cy="18" r="3"/><circle cx="16" cy="16" r="3"/></svg></template>
                  <template v-else><svg class="attach-ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M14 3H7a2 2 0 00-2 2v14a2 2 0 002 2h10a2 2 0 002-2V8l-5-5z"/><path d="M14 3v5h5"/></svg></template>
                </view>
                <text class="file__n">{{ f.name }}</text>
              </view>
            </view>
          </view>
        </view>
        <view v-else class="msg msg--ai">
          <view class="ai-body">
            <!-- 历史任务规划（默认收起，点标题展开） -->
            <view v-if="histSteps(hm).length" class="card">
              <view class="card__title card__title--toggle" @click="histOpen[hm.seq] = !histOpen[hm.seq]">
                <text>任务规划</text>
                <view class="card__meta">
                  <text class="card__count">{{ histSteps(hm).length }} 步</text>
                  <svg class="card__chev" :class="{ 'card__chev--collapsed': !histOpen[hm.seq] }" viewBox="0 0 24 24"
                       fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                    <path d="M6 15l6-6 6 6"/>
                  </svg>
                </view>
              </view>
              <view v-show="histOpen[hm.seq]" v-for="(st, si) in histSteps(hm)" :key="si" class="tl">
                <view class="tl__dot">
                  <svg class="tl__ico" viewBox="0 0 24 24">
                    <path d="M5 12.5l4.5 4.5L19 7.5" fill="none" stroke="#fff" stroke-width="3"
                          stroke-linecap="round" stroke-linejoin="round"/>
                  </svg>
                </view>
                <view class="tl__body">
                  <text class="tl__t tl__t--hist">{{ histStepTitle(st) }}</text>
                  <text v-if="st.tool && st.thought" class="tl__thought">{{ st.thought }}</text>
                  <text class="tl__s">{{ st.costMs ? '耗时 ' + fmtMs(st.costMs) : '已完成' }}</text>
                </view>
              </view>
            </view>

            <!-- 历史图片产物 -->
            <view v-if="histImages(hm).length" class="img-cards">
              <view v-for="(u, ii) in histImages(hm)" :key="'himg' + ii" class="img-card">
                <image class="img-card__img" :src="u" mode="widthFix" @click="previewImage(u)" />
                <view class="img-card__bar">
                  <text class="img-card__name">结果图片 {{ ii + 1 }}</text>
                  <view class="img-card__dl" @click="downloadImage(u)">
                    <svg viewBox="0 0 24 24"><path d="M12 4v11M7 11l5 5 5-5M5 20h14"/></svg>
                    <text>下载</text>
                  </view>
                </view>
              </view>
            </view>

            <view class="card card--answer">
              <MarkdownView :source="hm.content" />
              <!-- 产物：按消息自己的 meta.files 渲染（历史每条都有），实时那轮用 outFiles 兜底 -->
              <view v-if="histFiles(hm).length || (hi === historyMessages.length - 1 && outFiles.length && !running)" class="file-cards">
                <view v-for="(f, fi) in (histFiles(hm).length ? histFiles(hm) : outFiles)" :key="'hf' + fi" class="file-card-out">
                  <view class="file-card-out__ico">
                    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linejoin="round">
                      <path d="M14 3H7a2 2 0 00-2 2v14a2 2 0 002 2h10a2 2 0 002-2V8l-5-5z"/><path d="M14 3v5h5"/>
                    </svg>
                  </view>
                  <view class="file-card-out__body">
                    <text class="file-card-out__name">{{ f.name }}</text>
                    <text class="file-card-out__tip">点击下载</text>
                  </view>
                  <view class="file-card-out__dl" @click="downloadTurnFile(f)">
                    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                      <path d="M12 4v11M7 11l5 5 5-5M5 20h14"/>
                    </svg>
                  </view>
                </view>
              </view>
              <view class="ans-foot">
                <text class="ans-disclaimer">本回答由AI生成，内容仅供参考，请仔细甄别</text>
                <view class="ans-acts">
                  <view class="ans-act" @click="copyHistory(hm)">
                    <svg viewBox="0 0 24 24"><rect x="9" y="9" width="11" height="11" rx="2"/><path d="M5 15V5a2 2 0 012-2h8"/></svg>
                  </view>
                  <view class="ans-act" @click="quoteHistory(hm)">
                    <svg viewBox="0 0 24 24"><path d="M7 7h4v4a4 4 0 01-4 4"/><path d="M14 7h4v4a4 4 0 01-4 4"/></svg>
                  </view>
                  <view v-if="hi === historyMessages.length - 1" class="ans-act ans-act--right" @click="regenerateFrom(hi)">
                    <svg viewBox="0 0 24 24"><path d="M20 11a8 8 0 10-2.3 5.7"/><path d="M20 4v7h-7"/></svg>
                  </view>
                </view>
              </view>
            </view>
          </view>
        </view>
      </block>

      <view v-if="sentGoal" class="msg msg--me">
        <view class="me-col">
          <view class="bubble bubble--me">{{ sentGoal }}</view>

          <view v-if="turnFiles.length" class="files">
            <view v-for="(a,i) in turnFiles" :key="a.url" class="file">
              <view class="file__ico">
            <template v-if="fileKind(a.name) === 'doc'"><svg class="attach-ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M14 3H7a2 2 0 00-2 2v14a2 2 0 002 2h10a2 2 0 002-2V8l-5-5z"/><path d="M14 3v5h5"/><path d="M9 13h6M9 17h4"/></svg></template>
            <template v-else-if="fileKind(a.name) === 'image'"><svg class="attach-ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="4" width="18" height="16" rx="2"/><circle cx="8.5" cy="9.5" r="1.4"/><path d="M21 16l-5-5-9 9"/></svg></template>
            <template v-else-if="fileKind(a.name) === 'audio'"><svg class="attach-ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M9 18V6l10-2v12"/><circle cx="6" cy="18" r="3"/><circle cx="16" cy="16" r="3"/></svg></template>
            <template v-else><svg class="attach-ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M14 3H7a2 2 0 00-2 2v14a2 2 0 002 2h10a2 2 0 002-2V8l-5-5z"/><path d="M14 3v5h5"/></svg></template>
            </view>
              <text class="file__n">{{ a.name }}</text>
            </view>
          </view>
        </view>
      </view>

      <view class="msg msg--ai">
        <view class="ai-body">
          <view v-if="steps.length || running" class="card">
            <view class="card__title card__title--toggle" @click="planCollapsed = !planCollapsed">
              <text>任务规划</text>
              <view v-if="steps.length" class="card__meta">
                <text class="card__count">{{ steps.length }} 步</text>
                <text v-if="totalElapsed" class="card__count card__count--total">· {{ totalElapsed }}</text>
                <svg class="card__chev" :class="{ 'card__chev--collapsed': planCollapsed }" viewBox="0 0 24 24"
                     fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                  <path d="M6 15l6-6 6 6"/>
                </svg>
              </view>
            </view>
            <view v-show="!planCollapsed" v-if="!steps.length" class="tl__empty">
              <svg class="tl__spin" viewBox="0 0 24 24">
                <circle cx="12" cy="12" r="9" fill="none" stroke="#F5671D" stroke-width="3"
                        stroke-linecap="round" stroke-dasharray="42 15"/>
              </svg>
              <text class="tl__empty-t">正在思考…</text>
            </view>
            <view v-for="row in renderedSteps" :key="row.i" class="tl" :class="{ 'tl--run': isRunningStep(row.i), 'tl--wait': !isRunningStep(row.i) && !isDoneStep(row.i) }">
              <view class="tl__dot">
                <svg v-if="isDoneStep(row.i)" class="tl__ico" viewBox="0 0 24 24">
                  <path d="M5 12.5l4.5 4.5L19 7.5" fill="none" stroke="#fff" stroke-width="3"
                        stroke-linecap="round" stroke-linejoin="round"/>
                </svg>
                <svg v-else-if="isRunningStep(row.i)" class="tl__ring" viewBox="0 0 24 24">
                  <circle cx="12" cy="12" r="9" fill="none" stroke="#F5671D" stroke-width="3"
                          stroke-linecap="round" stroke-dasharray="42 15"/>
                </svg>
              </view>
              <view class="tl__body">
                <text class="tl__t" :class="{ 'tl__t--live': isRunningStep(row.i) }">{{ row.st.title || row.st.text || '处理中' }}</text>
                <text class="tl__s">{{ stepStatusText(row.st) }}</text>
              </view>
            </view>
          </view>

          <!-- 答案 + 免责声明 + 操作，同属一张卡片 -->
          <view v-if="answer" class="card card--answer">
            <MarkdownView :source="answer" :streaming="running" />
            <!-- 中断提示：半截回答必须让用户知道不完整，并给出重试入口 -->
            <view v-if="!running && interrupted" class="ans-broken">
              <text class="ans-broken__t">回答中断，以上内容可能不完整</text>
              <view class="ans-broken__btn" @click="regenerate">重新生成</view>
            </view>
            <view v-if="!running && cancelled" class="ans-broken ans-broken--cancel">
              <text class="ans-broken__t">已停止生成</text>
              <view class="ans-broken__btn" @click="regenerate">重新生成</view>
            </view>
            <view v-if="!running" class="ans-foot">
              <text class="ans-disclaimer">本回答由AI生成，内容仅供参考，请仔细甄别</text>
              <view class="ans-acts">
                <view class="ans-act" @click="copyAnswer">
                  <svg viewBox="0 0 24 24"><rect x="9" y="9" width="11" height="11" rx="2"/><path d="M5 15V5a2 2 0 012-2h8"/></svg>
                </view>
                <view class="ans-act" @click="quoteAnswer">
                  <svg viewBox="0 0 24 24"><path d="M7 7h4v4a4 4 0 01-4 4"/><path d="M14 7h4v4a4 4 0 01-4 4"/></svg>
                </view>
                <view class="ans-act ans-act--right" @click="regenerate">
                  <svg viewBox="0 0 24 24"><path d="M20 11a8 8 0 10-2.3 5.7"/><path d="M20 4v7h-7"/></svg>
                </view>
              </view>
            </view>

            <view v-if="turnImages.length" class="img-cards">
              <view v-for="(u, ii) in turnImages" :key="'img' + ii" class="img-card">
                <image class="img-card__img" :src="u" mode="widthFix" @click="previewImage(u)" />
                <view class="img-card__bar">
                  <text class="img-card__name">结果图片 {{ ii + 1 }}</text>
                  <view class="img-card__dl" @click="downloadImage(u)">
                    <svg viewBox="0 0 24 24"><path d="M12 4v11M7 11l5 5 5-5M5 20h14"/></svg>
                    <text>下载</text>
                  </view>
                </view>
              </view>
            </view>
          </view>

          <view v-if="running" class="typing">
            <text class="typing__t">正在思考</text>
            <view class="typing__dots"><i></i><i></i><i></i></view>
          </view>
          <view v-if="errorMsg && answer" class="err-box">
            <text class="err-box__t">{{ errorMsg }}</text>
            <view v-if="!running && !answer" class="err-box__btn" @click="regenerate">重试</view>
          </view>
        </view>
      </view>

      <!-- 运行失败：独立卡片，不依赖 answer（原来失败时整块不渲染，用户只看到空白） -->
      <view v-if="errorMsg && !running" class="msg msg--ai">
        <view class="ai-body">
          <view class="card err-card">
            <view class="err-card__head">
              <text class="err-card__t">这次没能完成</text>
              <text class="err-card__s">{{ errorKind }}</text>
            </view>
            <text class="err-card__msg">{{ errorSummary }}</text>
            <text class="err-card__why">可能的原因：</text>
            <view v-for="(h, i) in errorHints" :key="'eh' + i" class="err-card__h">
              <text class="err-card__dot">·</text>
              <text class="err-card__ht">{{ h }}</text>
            </view>
            <view class="err-card__acts">
              <view class="err-card__btn" @click="regenerate">重试</view>
            </view>
          </view>
        </view>
      </view>

      <view id="agent-bottom" class="bottom-anchor"></view>

    </scroll-view>

    <!-- 模型浮层：贴着输入框上方展开（不用底部抽屉） -->
    <view v-if="showCtxMenu" class="model-mask" @click="showCtxMenu = false"></view>
    <view v-if="showCtxMenu" class="ctx-menu">
      <text class="ctx-menu__t">上下文 {{ ctxTokens > 0 ? ctxPercent + '%' : '—' }} / {{ ctxWindowLabel }}</text>
      <text v-if="ctxTokens > 0" class="ctx-menu__s">已用 {{ ctxTokens }} tokens</text>
    </view>

    <view v-if="showTemplateMenu" class="model-mask" @click="showTemplateMenu = false"></view>
    <view v-if="showTemplateMenu" class="skill-menu skill-menu--tpl" :style="{ bottom: sheetBottom }">
      <view class="skill-menu__head">
        <text class="skill-menu__title">模板库</text>
        <text class="skill-menu__hint">共 {{ templates.length }} 套 · 不选则自动排版</text>
        <text class="skill-menu__upload" @click="goNewTemplate">+ 新增模板</text>
      </view>
      <input v-model="templateQuery" class="skill-menu__search" placeholder="搜索编号…" />
      <scroll-view scroll-y class="skill-menu__body">
        <view class="tpl-gallery">
        <view
          v-for="t in templateList"
          :key="t.code"
          class="tpl-card"
          :class="{ 'tpl-card--on': pickedTemplate && pickedTemplate.code === t.code }"
          @click="pickTemplate(t)"
        >
          <view v-if="t.colors" class="tpl-card__img tpl-card__img--swatch"
                :style="{ background: t.colors.bg }">
            <view class="tpl-swatch__bar" :style="{ background: t.colors.ink }"></view>
            <view class="tpl-swatch__bar" :style="{ background: t.colors.blue }"></view>
            <view class="tpl-swatch__bar" :style="{ background: t.colors.yellow }"></view>
          </view>
          <view v-else class="tpl-card__img" :style="{ backgroundImage: 'url(' + coverUrl(t.cover) + ')' }"></view>
          <view class="tpl-card__foot">
            <text class="tpl-card__code">{{ t.name || ('模板 ' + t.code) }}</text>
            <text class="tpl-card__preview" @click.stop="openPreview(t)">预览</text>
            <text v-if="pickedTemplate && pickedTemplate.code === t.code" class="tpl-card__ok">✓</text>
          </view>
        </view>
        <view v-if="!templateList.length" class="skill-menu__empty">没有匹配的模板</view>
        </view>
      </scroll-view>
    </view>

    <TemplatePreview
      :visible="previewVisible"
      :name="previewTemplateData.name"
      :images="previewTemplateData.images"
      @close="previewVisible = false"
      @use="usePreviewTemplate"
    />

    <view v-if="showDocStyleMenu" class="model-mask" @click="showDocStyleMenu = false"></view>
    <view v-if="showDocStyleMenu" class="skill-menu skill-menu--tpl" :style="{ bottom: sheetBottom }">
      <view class="skill-menu__head">
        <text class="skill-menu__title">文档样式</text>
        <text class="skill-menu__hint">共 {{ docStyles.length }} 套 · 不选默认学术论文</text>
      </view>
      <scroll-view scroll-y class="skill-menu__body">
        <view class="tpl-gallery">
          <view
            v-for="d in docStyles"
            :key="d.code"
            class="tpl-card"
            :class="{ 'tpl-card--on': pickedDocStyle && pickedDocStyle.code === d.code }"
            @click="pickDocStyle(d)"
          >
            <view class="doc-thumb" :style="docThumbStyle(d)">
              <text class="doc-thumb__title" :style="{ fontFamily: d.titleFontCn }">项目实施方案</text>
              <view class="doc-thumb__line doc-thumb__line--h1"></view>
              <view class="doc-thumb__line"></view>
              <view class="doc-thumb__line doc-thumb__line--short"></view>
              <view class="doc-thumb__line doc-thumb__line--h2"></view>
              <view class="doc-thumb__line"></view>
            </view>
            <view class="tpl-card__foot">
              <text class="tpl-card__code">{{ d.name }}</text>
              <text class="tpl-card__preview" @click.stop="openDocStylePreview(d)">预览</text>
              <text v-if="pickedDocStyle && pickedDocStyle.code === d.code" class="tpl-card__ok">✓</text>
            </view>
          </view>
          <view v-if="!docStyles.length" class="skill-menu__empty">样式加载中…</view>
        </view>
      </scroll-view>
    </view>

    <DocStylePreview
      :visible="docPreviewVisible"
      :style-data="docPreviewData"
      @close="docPreviewVisible = false"
      @use="usePreviewDocStyle"
    />

    <view v-if="showSkillMenu" class="model-mask" @click="showSkillMenu = false"></view>
    <view v-if="showSkillMenu" class="skill-menu" :style="{ bottom: sheetBottom }">
      <view class="skill-menu__head">
        <text class="skill-menu__title">选择技能</text>
        <text class="skill-menu__hint">不选则由智能体自行判断</text>
      </view>
      <input v-model="skillQuery" class="skill-menu__search" placeholder="搜索技能…" />
      <scroll-view scroll-y class="skill-menu__body">
        <template v-if="quickSkills.length">
          <view class="skill-menu__group">快速功能</view>
          <view class="skill-quick">
            <view
              v-for="s in quickSkills"
              :key="'q-' + s.code"
              class="skill-quick__chip"
              :class="{ 'skill-quick__chip--on': pickedSkill && pickedSkill.code === s.code }"
              @click="pickSkill(s)"
            >
              <text class="skill-quick__ico">{{ (s.title || '?').slice(0, 1) }}</text>
              <text class="skill-quick__t">{{ s.title }}</text>
            </view>
          </view>
        </template>
        <view class="skill-menu__group">全部技能（{{ skills.length }}）</view>
        <view v-for="s in skillList" :key="s.code" class="skill-item" @click="pickSkill(s)">
          <view class="skill-item__ico">{{ (s.title || '?').slice(0, 1) }}</view>
          <view class="skill-item__main">
            <text class="skill-item__t">{{ s.title }}</text>
            <text v-if="s.when" class="skill-item__d">{{ s.when }}</text>
          </view>
          <text v-if="pickedSkill && pickedSkill.code === s.code" class="skill-item__ok">✓</text>
        </view>
        <view v-if="!skillList.length" class="skill-menu__empty">没有匹配的技能</view>
      </scroll-view>
    </view>

    <view v-if="showModelMenu" class="model-mask" @click="showModelMenu = false"></view>
    <view v-if="showModelMenu" class="model-menu">
      <view
        v-for="(n,i) in modelNames"
        :key="i"
        class="model-menu__item"
        @click="pickModel(i)"
      >
        <text class="model-menu__t">{{ n }}</text>
        <text v-if="i === modelIndex" class="model-menu__ok">✓</text>
      </view>
    </view>

    <!-- 已上传附件（欢迎态：展示在输入条上方；发送后由对话气泡展示） -->
    <view v-if="attachments.length && !sentGoal" class="attach-bar">
      <view v-for="(a,i) in attachments" :key="a.url" class="attach-chip">
        <view class="attach-chip__ico">
          <template v-if="fileKind(a.name) === 'doc'"><svg class="attach-ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M14 3H7a2 2 0 00-2 2v14a2 2 0 002 2h10a2 2 0 002-2V8l-5-5z"/><path d="M14 3v5h5"/><path d="M9 13h6M9 17h4"/></svg></template>
          <template v-else-if="fileKind(a.name) === 'image'"><svg class="attach-ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="4" width="18" height="16" rx="2"/><circle cx="8.5" cy="9.5" r="1.4"/><path d="M21 16l-5-5-9 9"/></svg></template>
          <template v-else-if="fileKind(a.name) === 'audio'"><svg class="attach-ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M9 18V6l10-2v12"/><circle cx="6" cy="18" r="3"/><circle cx="16" cy="16" r="3"/></svg></template>
          <template v-else><svg class="attach-ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M14 3H7a2 2 0 00-2 2v14a2 2 0 002 2h10a2 2 0 002-2V8l-5-5z"/><path d="M14 3v5h5"/></svg></template>
        </view>
        <text class="attach-chip__n">{{ a.name }}</text>
        <text class="attach-chip__x" @click="removeAttachment(i)">×</text>
      </view>
    </view>

    <!-- 会话抽屉 -->
    <view v-if="drawerOpen" class="drawer-mask" @click="drawerOpen = false"></view>
    <view class="drawer" :class="{ 'drawer--open': drawerOpen }">
      <view class="drawer__head">
        <text class="drawer__title">对话</text>
        <view class="drawer__close" @click="drawerOpen = false">×</view>
      </view>
      <view class="drawer__new" @click="newSession">
        <text class="drawer__new-ic">＋</text>
        <text>新建对话</text>
      </view>
      <scroll-view scroll-y class="drawer__list">
        <view
          v-for="s in sessions"
          :key="s.sessionId"
          class="drawer__item"
          :class="{ 'drawer__item--on': s.sessionId === sessionId }"
          @click="openSession(s)"
        >
          <view class="drawer__item-main">
            <text class="drawer__item-t">{{ s.title }}</text>
            <text class="drawer__item-time">{{ s.lastActiveTime }}</text>
          </view>
          <view class="drawer__item-del" @click.stop="confirmDelSession(s)">×</view>
        </view>
        <view v-if="!sessions.length" class="drawer__empty">还没有对话记录</view>
      </scroll-view>
      <view v-if="isAdminUser" class="drawer__foot" @click="goAdminProfiles">
        <text>用户画像词条</text>
        <text class="drawer__foot-chev">›</text>
      </view>
    </view>

    <!-- 底部输入条（参考豆包：上方引用块 + 输入，下方工具 + 模型选择 + 发送） -->
    <view class="composer">
      <view v-if="quotedText" class="quote-bar">
        <text class="quote-bar__txt">{{ quotedText }}</text>
        <text class="quote-bar__x" @click="quotedText = ''">×</text>
      </view>
      <view v-if="pickedTemplate && canPickTemplate" class="skill-bar">
        <text class="skill-bar__k">模板</text>
        <text class="skill-bar__n">{{ pickedTemplate.name }}</text>
        <text class="skill-bar__x" @click="pickedTemplate = null">×</text>
      </view>
      <view v-if="pickedSkill" class="skill-bar">
        <text class="skill-bar__k">技能</text>
        <text class="skill-bar__n">{{ pickedSkill.title }}</text>
        <text class="skill-bar__x" @click="pickedSkill = null">×</text>
      </view>
      <view v-if="pickedDocStyle" class="skill-bar">
        <text class="skill-bar__k">样式</text>
        <text class="skill-bar__n">{{ pickedDocStyle.name }}</text>
        <text class="skill-bar__x" @click="pickedDocStyle = null">×</text>
      </view>
      <textarea
        v-model="goal"
        class="composer__input"
        placeholder="发消息，或点击 + 上传图片/文档"
        :disabled="running"
        :maxlength="5000"
        :show-confirm-bar="false"
        :cursor-spacing="24"
      />
      <view class="composer__row">
        <view class="composer__plus" @click="onPickFiles">＋</view>
        <view class="composer__skill" :class="{ 'composer__skill--on': !!pickedSkill }" @click="onToggleSkillMenu">
          <text class="composer__skill-t">技能</text>
        </view>
        <view v-if="canPickTemplate" class="composer__skill" :class="{ 'composer__skill--on': !!pickedTemplate }" @click="onToggleTemplateMenu">
          <text class="composer__skill-t">模板</text>
        </view>
        <view v-if="canPickDocStyle" class="composer__skill" :class="{ 'composer__skill--on': !!pickedDocStyle }" @click="onToggleDocStyleMenu">
          <text class="composer__skill-t">样式</text>
        </view>
        <view class="composer__gap"></view>
        <view class="composer__ring" @click="showCtxMenu = !showCtxMenu">
          <svg class="composer__ctx-ring" viewBox="0 0 24 24">
            <circle cx="12" cy="12" r="9" fill="none" stroke="var(--border-color)" stroke-width="3"/>
            <circle cx="12" cy="12" r="9" fill="none" stroke="var(--brand-primary)" stroke-width="3"
                    stroke-linecap="round" transform="rotate(-90 12 12)"
                    :stroke-dasharray="ctxDash" />
          </svg>
        </view>
        <view class="composer__model" @click="showModelMenu = !showModelMenu">
          <text class="composer__model-t">{{ modelNames[modelIndex] }}</text>
          <text class="composer__chev">›</text>
        </view>
        <view v-if="running" class="composer__stop" @click="onCancel">
          <view class="stop-square"></view>
        </view>
        <view v-else class="composer__send" @click="onStart">
          <text class="send-arrow">↑</text>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, computed, watch, nextTick } from 'vue'
import { showModal } from '@/utils/dialog'
import { onShow } from '@dcloudio/uni-app'
import { refreshTabBarStyle } from '@/utils/theme'
import MarkdownView from '@/components/MarkdownView.vue'
import TemplatePreview from '@/components/TemplatePreview.vue'
import DocStylePreview from '@/components/DocStylePreview.vue'
import { agentRun, uploadAgentFile, cancelAgentRun, listAgentSessions, createAgentSession, listAgentMessages, deleteAgentSession } from '@/api/agent'
import { STORAGE_KEYS } from '@/utils/auth'
import { listUserAiModels } from '@/api/aiModel'
import { listSkills } from '@/api/skill'
import { listPptStyles, listMyPptTemplates, importPptTemplate, templateCoverUrl } from '@/api/pptTemplate'
import { listDocStyles } from '@/api/docStyle'
import { pickFiles } from '@/utils/filePicker'
import { copyRaw } from '@/utils/clipboard'
import { downloadOutput, outputKindOf } from '@/utils/fileAction'
import SseRenderjs from '@/components/sse-renderjs/sse-renderjs.vue'

// 主题是在设置页（非 tabBar 页）切换的，回到本页时同步一次底栏配色
onShow(() => {
  refreshTabBarStyle()
})

const goal = ref('')
/** 已发送的用户消息（输入框发送后会被清空，气泡仍要保留原文） */
const sentGoal = ref('')
/** 引用块：显示在输入框上方，随消息一起发出，可点 × 移除 */
const quotedText = ref('')

/* ==================== 会话 ==================== */
/** 当前会话ID（空 = 尚未开始，首次发送时由后端创建） */
const sessionId = ref('')
/** 最近会话列表 */
const sessions = ref([])
/** 抽屉开关 */
const drawerOpen = ref(false)
/** 历史消息（切换会话时回放） */
const historyMessages = ref([])
/** 本轮工具生成的图片（[图片:url] 帧收集） */
const turnImages = ref([])
/** 本轮工具产出的文件（docx/pdf 等），渲染下载卡 */
const outFiles = ref([])

/** 历史任务规划展开状态（按消息 seq 记录） */
const histOpen = ref({})

/** 解析历史消息的 meta */
const parseMeta = (hm) => {
  try { return JSON.parse(hm.meta || '{}') } catch (e) { return {} }
}
/** 历史消息里的步骤：兼容旧数据（旧版每轮会同时落 thought step + tool step） */
const histSteps = (hm) => {
  const m = parseMeta(hm)
  const raw = Array.isArray(m.steps) ? m.steps : []
  const out = []
  for (let i = 0; i < raw.length; i++) {
    const st = raw[i]
    const next = raw[i + 1]
    if (!st.tool && st.thought && next && next.tool && next.thought === st.thought) continue
    out.push(st)
  }
  return out
}
/** 历史消息里的图片产物 */
const histImages = (hm) => {
  const m = parseMeta(hm)
  return Array.isArray(m.images) ? m.images : []
}

/** 预览大图 */
const previewImage = (url) => {
  uni.previewImage({ urls: [url], current: url })
}

/** 下载图片（H5 走浏览器下载，App 存相册） */
const downloadTurnFile = (f) => {
  downloadOutput({ url: f.url, name: f.name, kind: outputKindOf(f.name) })
}

const downloadImage = (url) => {
  // #ifdef H5
  const a = document.createElement('a')
  a.href = url
  a.download = 'image.png'
  a.target = '_blank'
  a.rel = 'noopener'
  a.click()
  // #endif
  // #ifndef H5
  uni.downloadFile({
    url,
    success: (res) => {
      if (res.statusCode === 200) {
        uni.saveImageToPhotosAlbum({
          filePath: res.tempFilePath,
          success: () => uni.showToast({ title: '已保存到相册', icon: 'success' }),
          fail: () => uni.showToast({ title: '保存失败', icon: 'none' })
        })
      } else {
        uni.showToast({ title: '下载失败', icon: 'none' })
      }
    },
    fail: () => uni.showToast({ title: '下载失败', icon: 'none' })
  })
  // #endif
}

/** 历史消息里的附件 */
const histFiles = (hm) => {
  const m = parseMeta(hm)
  return Array.isArray(m.files) ? m.files : []
}

/** 历史回答的复制 / 引用 / 重新生成 */
const copyHistory = (hm) => copyRaw(hm.content || '', '回答')

const quoteHistory = (hm) => {
  const text = String(hm.content || '').replace(/\s+/g, ' ').trim()
  if (!text) return
  quotedText.value = text.length > 300 ? text.slice(0, 300) + '…' : text
}

/** 用历史里对应的问题重跑（仅最后一条回答可用） */
const regenerateFrom = (idx) => {
  if (running.value) return
  let question = ''
  let userMsg = null
  for (let i = idx - 1; i >= 0; i--) {
    if (historyMessages.value[i].role === 'user') {
      userMsg = historyMessages.value[i]
      question = userMsg.content || ''
      break
    }
  }
  if (!question) {
    uni.showToast({ title: '找不到对应的问题', icon: 'none' })
    return
  }
  sentGoal.value = question
  // 恢复这条消息当时挂的附件（展示用；发送时后端按会话记录还原）
  turnFiles.value = histFiles(userMsg || {})
  regenMode.value = true
  historyMessages.value = []
  histOpen.value = {}
  runAgent()
}

/** 步骤标题：工具名优先，其次思考文本 */
const histStepTitle = (st) => (st && (st.tool || st.thought)) || '步骤'

/** 上下文占用（后端每轮通过 [上下文:tokens:window] 下发） */
const ctxTokens = ref(0)
/** 上下文浮层开关（点击圆环展开，与模型选择一致） */
const showCtxMenu = ref(false)
const ctxWindow = ref(1000000)
const ctxPercent = computed(() => {
  if (!ctxTokens.value || !ctxWindow.value) return 0
  const p = (ctxTokens.value * 100) / ctxWindow.value
  return p >= 1 ? Math.round(p * 10) / 10 : Math.round(p * 100) / 100
})
/** 圆环进度：dasharray = 可见弧长 空格 周长 */
const RING_CIRCUMFERENCE = 2 * Math.PI * 9
const ctxDash = computed(() => {
  const p = Math.max(0, Math.min(100, ctxPercent.value || 0))
  const arc = (RING_CIRCUMFERENCE * p) / 100
  return arc.toFixed(2) + ' ' + RING_CIRCUMFERENCE.toFixed(2)
})
const ctxWindowLabel = computed(() => {
  const w = ctxWindow.value || 0
  if (w >= 1000000) return (w / 1000000) + 'M'
  if (w >= 1000) return Math.round(w / 1000) + 'k'
  return String(w)
})
const attachments = ref([])
/** 本轮已发送的附件：用户气泡按它渲染（发送后 attachments 会被清空） */
const turnFiles = ref([])
/** 本次是否为「重新生成」：后端据此复用上一条用户消息及其附件 */
const regenMode = ref(false)
/** 本轮是否收到「完成」帧：没收到就结束 = 被中断（后端崩溃/网关掐断） */
const interrupted = ref(false)
/** 本轮是否被用户主动取消（取消不算错误，不弹红字） */
const cancelled = ref(false)
/** 是否已收到后端的「完成」帧（用于识别静默中断） */
let sawDone = false

/** 附件类型（决定图标）：doc / image / audio / file */
const fileKind = (name) => {
  const ext = String(name || '').split('.').pop().toLowerCase()
  if (['jpg', 'jpeg', 'png', 'gif', 'webp', 'bmp'].includes(ext)) return 'image'
  if (['mp3', 'wav', 'm4a', 'aac', 'flac', 'ogg', 'amr', 'opus'].includes(ext)) return 'audio'
  if (['pdf', 'doc', 'docx', 'txt', 'md'].includes(ext)) return 'doc'
  return 'file'
}
const started = ref(false)
const running = ref(false)

/*
 * 机器人三态：同一张图 + 三种动效，不再切换三张不同渲染的图
 * （不同图的颗粒/光照对不上，轮换会跳戏）。
 */
const ROBOT_HEAD = '/static/ref/robot-head.png'
const STATE_CLASSES = ['is-thinking', 'is-idea']
const stateIdx = ref(0)
let stateTimer = null
/*
 * 浮层的底部偏移跟着输入条走：输入条高度会随附件/技能 chip 变化，
 * 写死 200rpx 时模板浮层会被输入条压住（最后一行看不见）。
 */
const sheetBottom = ref('200rpx')
const syncSheetBottom = () => {
  // 底部这块不止 .composer：上面还可能有已选技能条（.skill-bar），
  // 取两者里最靠上的那条边，浮层才会真的停在它们上方。
  uni.createSelectorQuery()
    .select('.composer')
    .boundingClientRect()
    .select('.skill-bar')
    .boundingClientRect()
    .exec((res) => {
      const tops = (res || []).filter(Boolean).map((r) => r.top)
      if (!tops.length) return
      const topMost = Math.min(...tops)
      const vh = (typeof window !== 'undefined' && window.innerHeight)
        ? window.innerHeight
        : uni.getSystemInfoSync().windowHeight
      sheetBottom.value = Math.max(12, Math.round(vh - topMost + 12)) + 'px'
    })
}

const robotStateClass = computed(() => (running.value ? STATE_CLASSES[stateIdx.value] : ''))
const STATE_BADGES = ['question', 'bulb']
const stateBadge = computed(() => (running.value ? STATE_BADGES[stateIdx.value] : ''))
watch(running, (v) => {
  if (stateTimer) { clearInterval(stateTimer); stateTimer = null }
  if (v) {
    stateIdx.value = 0
    stateTimer = setInterval(() => { stateIdx.value = (stateIdx.value + 1) % STATE_CLASSES.length }, 1100)
  } else {
    stateIdx.value = 0
  }
})
const steps = ref([])
const answer = ref('')
/** 是否正在逐字输出（MarkdownView 在此期间走纯文本分支，避免每个字重解析 markdown） */
const typing = ref(false)

/** 错误分类：把后端的原始报错翻成「哪里出问题 + 可能原因」 */
const errorKind = computed(() => {
  const m = String(errorMsg.value || '')
  if (/取消|cancel/i.test(m)) return '已取消'
  if (/超时|timeout|timed? ?out/i.test(m)) return '请求超时'
  if (/401|403|未授权|token|鉴权/i.test(m)) return '登录状态失效'
  if (/429|频率|限流|rate ?limit/i.test(m)) return '调用过于频繁'
  if (/内容|审核|敏感|sensitive/i.test(m)) return '内容被拦截'
  if (/网络|network|fetch|断网|连接/i.test(m)) return '网络异常'
  if (/AI 服务|模型|model|上游|upstream|502|503/i.test(m)) return '模型服务不可用'
  if (/中断|interrupt/i.test(m)) return '运行中断'
  return '未能完成'
})

/** 对应可能原因的说明（列出来让用户知道下一步做什么） */

/** 失败原文与分类相同时给一句人话，避免「网络异常」重复两遍 */
const errorSummary = computed(() => {
  const raw = String(errorMsg.value || '').trim()
  if (!raw || raw === errorKind.value) {
    const map = {
      网络异常: '与服务器的连接中断了，本次运行没有完成。',
      模型服务不可用: '模型服务这次没能返回结果。',
      请求超时: '等待时间超过了上限，任务被中断。',
      运行中断: '本次运行被中断，没有拿到最终结果。',
      登录状态失效: '登录状态已失效，请重新登录。',
      调用过于频繁: '短时间请求太多，被服务端限流了。',
      内容被拦截: '内容触发了安全策略，被拒绝处理。',
      已取消: '你停止了本次运行。'
    }
    return map[errorKind.value] || '本次运行没有完成。'
  }
  return raw
})

const errorHints = computed(() => {
  switch (errorKind.value) {
    case '模型服务不可用':
      return ['模型服务临时故障或超时（上游 5xx / 连接断开）', '模型额度用完或 API Key 失效', '请求内容过长，超出上下文窗口', '稍等 1–2 分钟再试；反复失败请换模型或联系管理员']
    case '请求超时':
      return ['任务步数多、单步耗时超过网关上限', '模型侧排队严重', '把需求拆小（少几页 / 少几个文件）后重试']
    case '登录状态失效':
      return ['登录已过期', '账号在别处退出', '重新登录后再试']
    case '调用过于频繁':
      return ['短时间内连续发起多次运行', '等 30 秒再试']
    case '内容被拦截':
      return ['提示词或素材触发了内容安全策略', '换一种表述、去掉敏感词后重试']
    case '网络异常':
      return ['本机网络抖动或断开', '代理/网关中断了长连接', '检查网络后重试']
    case '运行中断':
      return ['页面刷新、切后台或关闭导致连接断开', '服务端重启', '重新发送即可']
    case '已取消':
      return ['你手动停止了本次运行']
    default:
      return ['未知错误', '重试一次；仍然失败请把这句话发给管理员']
  }
})

const errorMsg = ref('')
const scrollAnchor = ref('')
const runId = ref('')

/** 用户自选模型（BYOK）；留空 = 用系统默认 */
const modelIndex = ref(0)
const modelNames = ref(['默认模型'])
/** 是否管理员（决定是否展示「用户画像词条」入口） */
const isAdminUser = computed(() => {
  try {
    const u = uni.getStorageSync(STORAGE_KEYS.USER_INFO) || {}
    return String(u.role || '') === 'admin'
  } catch (e) {
    return false
  }
})
const modelCodes = ref([''])

/* ---------- 技能选择：用户可指定，不指定则由智能体自行判断 ---------- */
const skills = ref([])
const showSkillMenu = ref(false)
const skillQuery = ref('')
const pickedSkill = ref(null)
/** 本轮真正随请求发出的技能（发送后 chip 清空，但要留给重新生成） */
const turnSkill = ref(null)
/** 快速功能：优先这几个技能，缺哪个就按列表顺序补 */
const QUICK_SKILL_CODES = ['pptx-generate', 'doc-generate', 'xlsx-fill', 'pdf-ops', 'docx-edit']
const quickSkills = computed(() => {
  if (skillQuery.value.trim()) return []
  const byCode = {}
  skills.value.forEach(s => { byCode[s.code] = s })
  const picked = QUICK_SKILL_CODES.map(c => byCode[c]).filter(Boolean)
  return picked.length ? picked : skills.value.slice(0, 5)
})
const skillList = computed(() => {
  const q = skillQuery.value.trim().toLowerCase()
  if (!q) return skills.value
  return skills.value.filter(s =>
    String(s.title || '').toLowerCase().includes(q) ||
    String(s.code || '').toLowerCase().includes(q) ||
    String(s.when || '').toLowerCase().includes(q)
  )
})
const loadSkills = async () => {
  try {
    const res = await listSkills()
    skills.value = res.data || []
  } catch (e) {
    skills.value = []
  }
}
const onToggleSkillMenu = () => {
  showSkillMenu.value = !showSkillMenu.value
  if (showSkillMenu.value) showTemplateMenu.value = false
  if (showSkillMenu.value && !skills.value.length) loadSkills()
}
/* ---------- 模板库：用户选定后整份 deck 用该模板 ---------- */
const templates = ref([])
const showTemplateMenu = ref(false)

const templateQuery = ref('')
const pickedTemplate = ref(null)

// 输入条会随已选技能/模板/附件变高，浮层底部要跟着重算，否则会被压住
const turnTemplate = ref(null)
const turnDocStyle = ref(null)
// 只有「生成演示文稿」技能需要选模板；选别的技能时不出现这个入口
const PPT_SKILL = 'pptx-generate'
const canPickTemplate = computed(() => isAdminUser.value && !!pickedSkill.value && pickedSkill.value.code === PPT_SKILL)
watch(canPickTemplate, (ok) => {
  if (!ok) {
    pickedTemplate.value = null
    showTemplateMenu.value = false
  }
})
const coverUrl = (c) => templateCoverUrl(c)
const templateList = computed(() => {
  const q = templateQuery.value.trim()
  if (!q) return templates.value
  return templates.value.filter(t => String(t.code).includes(q))
})
const importing = ref(false)
const loadTemplates = async () => {
  const styles = await listPptStyles().then(r => r.data || []).catch(() => [])
  const mine = await listMyPptTemplates().then(r => r.data || []).catch(() => [])
  templates.value = [...mine, ...styles]
}
// 新增模板走独立页面（个人界面同一个入口），这里只负责跳过去
const goNewTemplate = () => {
  showTemplateMenu.value = false
  uni.navigateTo({ url: '/pages/ppt-templates?from=agent' })
}
const onToggleTemplateMenu = () => {
  showTemplateMenu.value = !showTemplateMenu.value
  if (showTemplateMenu.value) {
    showSkillMenu.value = false
    loadTemplates()
  }
}
const previewVisible = ref(false)
const previewTemplateData = ref({ name: '', code: '', images: [] })
const openPreview = (t) => {
  const src = (t.previews && t.previews.length) ? t.previews : (t.cover ? [t.cover] : [])
  const imgs = src.map(u => templateCoverUrl(u))
  previewTemplateData.value = { name: t.name || ('模板 ' + t.code), code: t.code, images: imgs }
  previewVisible.value = true
}
const usePreviewTemplate = () => {
  const t = templates.value.find(x => x.code === previewTemplateData.value.code)
  if (t) pickTemplate(t)
  previewVisible.value = false
}
const previewTemplate = (t) => {
  const url = templateCoverUrl(t.cover)
  // #ifdef H5
  window.open(url, '_blank')
  // #endif
  // #ifndef H5
  uni.setClipboardData({ data: url })
  // #endif
}
const pickTemplate = (t) => {
  pickedTemplate.value = pickedTemplate.value && pickedTemplate.value.code === t.code ? null : t
  showTemplateMenu.value = false
  templateQuery.value = ''
}

/* ---------- 文档样式：内置正式参数，不选默认学术论文 ---------- */
const docStyles = ref([])
const showDocStyleMenu = ref(false)
const pickedDocStyle = ref(null)
const docPreviewVisible = ref(false)
const docPreviewData = ref({})
const DOC_SKILL = 'doc-generate'
const canPickDocStyle = computed(() => !!pickedSkill.value && pickedSkill.value.code === DOC_SKILL)
watch(canPickDocStyle, (ok) => {
  if (!ok) {
    pickedDocStyle.value = null
    showDocStyleMenu.value = false
  }
})
const loadDocStyles = async () => {
  if (docStyles.value.length) return
  docStyles.value = await listDocStyles().then(r => r.data || []).catch(() => [])
}
const onToggleDocStyleMenu = () => {
  showDocStyleMenu.value = !showDocStyleMenu.value
  if (showDocStyleMenu.value) {
    showSkillMenu.value = false
    showTemplateMenu.value = false
    loadDocStyles()
  }
}
const pickDocStyle = (d) => {
  pickedDocStyle.value = pickedDocStyle.value && pickedDocStyle.value.code === d.code ? null : d
  showDocStyleMenu.value = false
}
const openDocStylePreview = (d) => {
  docPreviewData.value = d
  docPreviewVisible.value = true
}
const usePreviewDocStyle = () => {
  if (docPreviewData.value && docPreviewData.value.code) pickDocStyle(docPreviewData.value)
  docPreviewVisible.value = false
}
const docThumbStyle = (d) => {
  const pxPerCm = 100 / 21
  return {
    paddingTop: Math.max(7, (d.marginTopCm || 2.3) * pxPerCm * 0.72) + 'px',
    paddingLeft: Math.max(8, (d.marginLeftCm || 3.17) * pxPerCm * 0.72) + 'px',
    paddingRight: Math.max(7, (d.marginRightCm || 2.59) * pxPerCm * 0.72) + 'px',
    fontFamily: [d.bodyFontCn, d.bodyFontEn].filter(Boolean).join(', ')
  }
}
watch([showSkillMenu, showTemplateMenu, showDocStyleMenu], ([a, b, c]) => { if (a || b || c) nextTick(syncSheetBottom) })
watch([pickedSkill, pickedTemplate, pickedDocStyle], () => { if (showSkillMenu.value || showTemplateMenu.value || showDocStyleMenu.value) nextTick(syncSheetBottom) })

const pickSkill = (s) => {
  pickedSkill.value = pickedSkill.value && pickedSkill.value.code === s.code ? null : s
  showSkillMenu.value = false
  skillQuery.value = ''
}

const goHistory = () => {
  uni.navigateTo({ url: '/pages/agent-history' })
}

/** 载入用户自己的模型（BYOK）：智能体最烧 token，用户必须能用自己的 Key */
const loadModels = async () => {
  try {
    const res = await listUserAiModels()
    const list = (res && res.data) || []
    // 后端智能体只接受 text 能力（vision 模型会在运行时被拒绝）
    const usable = list.filter(m => m.capability === 'text')
    if (usable.length) {
      modelNames.value = ['默认模型', ...usable.map(m => m.nickname || m.modelCode)]
      modelCodes.value = ['', ...usable.map(m => m.modelCode)]
    }
  } catch (e) {
    // 拉不到就保持「系统默认」这一个选项，不影响主流程
  }
}
loadModels()

/**
 * 选附件：先上传拿 URL（智能体的 SSE 走 JSON body，带不了 multipart）。
 *
 * <p>⚠️ <b>App 端只能选图片</b>：文档/音频走的是 {@code uni.chooseFile} /
 * {@code uni.chooseMessageFile}，这两个在 App 端**不被支持**
 * （uni-app 官方只在 H5 与小程序提供；App 端要么上插件市场，要么用 plus.io 自绘）。
 * 所以这里按端分流：App 端用全平台都支持的 {@code uni.chooseImage}，
 * H5 端才能选文档/音频。
 */
const onPickFiles = async () => {
  const remain = Math.max(1, 10 - attachments.value.length)
  // #ifdef APP-PLUS
  const res = await pickFiles({
    count: Math.min(remain, 9),      // chooseImage 单次最多 9 张
    fileType: 'image',
    sourceType: ['album', 'camera'],
    fileLabel: '图片'
  })
  // #endif
  // #ifndef APP-PLUS
  const res = await pickFiles({
    count: remain,
    fileType: 'file',
    sourceType: ['album', 'camera'],
    fileLabel: '附件'
  })
  // #endif
  if (!res.ok) {
    if (res.reason !== 'cancelled') {
      uni.showToast({ title: res.message || '选择失败', icon: 'none' })
    }
    return
  }
  uni.showLoading({ title: '上传中…', mask: true })
  try {
    for (const item of res.files) {
      const up = await uploadAgentFile(item)
      if (!up || up.code !== 200 || !up.data || !up.data.fileUrl) {
        uni.showToast({ title: (up && up.message) || '附件上传失败', icon: 'none' })
        break
      }
      attachments.value.push({
        name: up.data.fileName || item.fileName || item.name || '附件',
        url: up.data.fileUrl
      })
    }
  } catch (e) {
    uni.showToast({ title: '附件上传失败', icon: 'none' })
  } finally {
    uni.hideLoading()
  }
}

const removeAttachment = (idx) => {
  attachments.value.splice(idx, 1)
}

const showModelMenu = ref(false)
const pickModel = (i) => { modelIndex.value = i; showModelMenu.value = false }

const isRunningStep = (i) => !!(steps.value[i] && steps.value[i].running)
const isDoneStep = (i) => !isRunningStep(i)

const onModelChange = (e) => {
  modelIndex.value = Number(e.detail.value) || 0
}

/** 当前普通 chunk 该落到哪里：工具卡片的结果区 / 答案区 */
let chunkTarget = 'answer'

/** 任务规划是否折叠：运行中展开，完成后自动收起，避免长思考链把答案顶到很下面 */
const planCollapsed = ref(true)
/*
 * 步骤展示：默认折叠。展开=全部；折叠=只给「正在跑的那一轮」，
 * 避免一次跑 8 步时把整屏刷满（用户看的是进展，不是流水账）。
 */
const renderedSteps = computed(() => {
  const all = steps.value.map((st, i) => ({ st, i }))
  if (!planCollapsed.value) return all
  if (!running.value) return []
  const live = all.filter((x) => isRunningStep(x.i))
  return live.length ? [live[live.length - 1]] : all.slice(-1)
})


/** 实时计时用的心跳（只有运行中才走，避免无谓渲染） */
const nowTick = ref(Date.now())
let tickTimer = null
const startTick = () => {
  stopTick()
  tickTimer = setInterval(() => { nowTick.value = Date.now() }, 100)
}
const stopTick = () => {
  if (tickTimer) { clearInterval(tickTimer); tickTimer = null }
}

/** 本次任务开始/结束时间（用于总耗时） */
const runStartAt = ref(0)
const runEndAt = ref(0)

/** 毫秒 → 友好时长 */
const fmtMs = (ms) => {
  const n = Math.max(0, Math.round(ms || 0))
  return n >= 1000 ? (n / 1000).toFixed(1) + 's' : n + 'ms'
}

/** 步骤副标题：思考=已完成；工具=执行中（实时）/ 耗时 xxx */
const stepStatusText = (st) => {
  const label = st.type === 'thought' ? '思考中 ' : '执行中 '
  if (st.running) return label + fmtMs(nowTick.value - (st.startAt || nowTick.value))
  if (st.costMs != null) return '耗时 ' + fmtMs(st.costMs)
  return '已完成'
}

/** 总耗时（运行中实时，结束后定格） */
const totalElapsed = computed(() => {
  if (!runStartAt.value) return ''
  if (!running.value && runEndAt.value) return '总耗时 ' + fmtMs(runEndAt.value - runStartAt.value)
  if (!running.value) return ''
  return '总耗时 ' + fmtMs(nowTick.value - runStartAt.value)
})

const pushStep = (step) => {
  steps.value.push(step)
  scrollToBottom()
}

/** 追加流式答案分片 */
const appendAnswer = (text) => {
  if (!text) return
  answer.value += text
  scrollToBottom()
}

/** 流结束：收尾（保证最后一段已落地并滚到底） */
const flushAnswer = () => {
  scrollToBottom()
}

const scrollToBottom = async () => {
  await nextTick()
  // 用 scroll-into-view + 锚点元素（App 端 scroll-top 设大值不可靠）
  scrollAnchor.value = ''
  await nextTick()
  scrollAnchor.value = 'agent-bottom'
}

/** 统一收尾：停心跳、定格总耗时、折叠计划、清理进行中状态 */
const finishRun = () => {
  running.value = false
  steps.value.forEach((st) => { if (st.running) st.running = false })
  if (!runEndAt.value) runEndAt.value = Date.now()
  stopTick()
  if (steps.value.length) planCollapsed.value = true
  // 本轮结束后从服务端同步历史：既保证步骤可回放，也避免下一轮开始时把上一轮顶掉
  syncHistoryAfterRun()
}

/** 运行结束后拉取整段会话消息作为历史，然后清空本轮临时状态 */
const syncHistoryAfterRun = async () => {
  if (!sessionId.value) return
  // 中断/取消时保留用户已经看到的半截回答，不用历史的「[运行中断]」把它顶掉
  if (interrupted.value || cancelled.value) return
  try {
    const res = await listAgentMessages(sessionId.value, 200)
    const list = (res && res.data) || []
    if (list.length && list[list.length - 1].role === 'assistant') {
      historyMessages.value = list
      // 已经落到历史里了，清掉本轮缓存避免重复渲染
      sentGoal.value = ''
      answer.value = ''
      steps.value = []
      // 附件不清：用户上传过一次，下一轮继续可用（要移除由用户点 ×）
      turnImages.value = []
      planCollapsed.value = true
    }
  } catch (e) { /* 同步失败就保留本地渲染，不影响使用 */ }
}

/* ==================== 会话操作 ==================== */

const loadSessions = async () => {
  try {
    const res = await listAgentSessions(30)
    sessions.value = (res && res.data) || []
  } catch (e) { /* 未登录/失败：侧栏留空 */ }
}

const confirmDelSession = (s) => {
  if (!s || !s.sessionId) return
  showModal({
    title: '删除对话',
    content: '删除后无法恢复，确定删除「' + (s.title || '这条对话') + '」吗？',
    confirmText: '删除',
    confirmColor: '#e64340',
    success: async (r) => {
      if (!r.confirm) return
      try {
        await deleteAgentSession(s.sessionId)
        sessions.value = sessions.value.filter((x) => x.sessionId !== s.sessionId)
        if (sessionId.value === s.sessionId) {
          newSession()
        }
      } catch (e) {
        uni.showToast({ title: '删除失败，请重试', icon: 'none' })
      }
    }
  })
}

const goAdminProfiles = () => {
  drawerOpen.value = false
  uni.navigateTo({ url: '/pages/admin-profiles' })
}

const goProfile = () => {
  drawerOpen.value = false
  uni.navigateTo({ url: '/pages/agent-profile' })
}

const openDrawer = () => {
  drawerOpen.value = true
  loadSessions()
}

/** 新建对话：清空当前会话与所有对话态 */
const newSession = () => {
  if (running.value) return
  sessionId.value = ''
  historyMessages.value = []
  histOpen.value = {}
  ctxTokens.value = 0
  drawerOpen.value = false
  reset()
}

/** 打开历史会话：加载消息并进入对话态 */
const openSession = async (s) => {
  if (running.value) return
  drawerOpen.value = false
  sessionId.value = s.sessionId
  drawerOpen.value = false
  histOpen.value = {}
  try {
    const res = await listAgentMessages(s.sessionId, 200)
    historyMessages.value = (res && res.data) || []
  } catch (e) {
    historyMessages.value = []
  }
  // 进入对话态，但清空「本轮」状态（历史消息单独渲染）
  started.value = true
  sentGoal.value = ''
  goal.value = ''
  quotedText.value = ''
  attachments.value = []
  turnFiles.value = []
  turnImages.value = []
  regenMode.value = false
  answer.value = ''
  steps.value = []
  errorMsg.value = ''
  scrollToBottom()
}

const onStart = async () => {
  const typed = goal.value.trim()
  if (running.value || (!typed && !quotedText.value)) return
  // 引用块随消息一起发出（拼在用户问题前面，便于模型理解上下文）
  sentGoal.value = quotedText.value
    ? (quotedText.value + (typed ? '\n\n' + typed : ''))
    : typed
  // 记下本轮附件：气泡要展示，重新生成也要用
  turnFiles.value = attachments.value.slice()
  turnSkill.value = pickedSkill.value
  pickedSkill.value = null
  turnTemplate.value = pickedTemplate.value
  turnDocStyle.value = pickedDocStyle.value || { code: 'academic', name: '学术论文' }
  regenMode.value = false
  goal.value = ''
  quotedText.value = ''
  return runAgent()
}

/** 用同一条用户消息重跑（重新生成） */
const regenerate = async () => {
  if (running.value || !sentGoal.value) return
  // 重新生成：附件由后端按会话最后一条用户消息还原，这里只需声明意图
  regenMode.value = true
  return runAgent()
}

/** 复制最终答案（保留 Markdown 原文） */
const copyAnswer = () => {
  copyRaw(answer.value, '回答')
}

/** 引用答案：在输入框上方生成引用块，随下一条消息一起发送 */
const quoteAnswer = () => {
  const text = String(answer.value || '').replace(/\s+/g, ' ').trim()
  if (!text) return
  quotedText.value = text.length > 300 ? text.slice(0, 300) + '…' : text
}

/** 真正发起一次运行（首次发送与重新生成共用） */
const runAgent = async () => {
  started.value = true
  running.value = true
  errorMsg.value = ''
  answer.value = ''
  steps.value = []
  turnImages.value = []
  outFiles.value = []
  interrupted.value = false
  cancelled.value = false
  sawDone = false
  // 运行期间保持折叠：只显示「正在跑的那一步」，避免多轮工具调用铺满整屏
  planCollapsed.value = true
  runStartAt.value = Date.now()
  runEndAt.value = 0
  nowTick.value = Date.now()
  startTick()
  chunkTarget = 'answer'

  try {
    agentRun(
      {
        sessionId: sessionId.value || undefined,
        goal: sentGoal.value,
        modelCode: modelCodes[modelIndex.value] || '',
        skillCode: turnSkill.value ? turnSkill.value.code : undefined,
        templateCode: turnTemplate.value ? turnTemplate.value.code : undefined,
        docStyleCode: turnDocStyle.value ? turnDocStyle.value.code : 'academic',
        regenerate: regenMode.value,
        files: regenMode.value ? [] : attachments.value.map(a => ({ name: a.name, url: a.url }))
      },
      {
        onMarker: (marker) => {
          const idx = marker.indexOf(':')
          const kind = idx >= 0 ? marker.slice(0, idx) : marker
          const body = idx >= 0 ? marker.slice(idx + 1) : ''
          if (kind === '运行') {
            // 首帧：拿到 runId（取消接口的入参）
            runId.value = body
          } else if (kind === '会话') {
            // 后端创建的会话ID：记录下来并刷新侧栏
            if (body && body !== sessionId.value) {
              sessionId.value = body
              historyMessages.value = []
            }
            loadSessions()
          } else if (kind === '图片') {
            if (body) turnImages.value.push(body)
          } else if (kind === '文件') {
            // 格式：url|文件名
            if (body) {
              const idxBar = body.indexOf('|')
              const url = idxBar >= 0 ? body.slice(0, idxBar) : body
              const name = idxBar >= 0 ? body.slice(idxBar + 1) : '文件'
              // 同名产物只保留最后一份：模型偶尔会把同一个构建工具调两次，
              // 两帧都推会渲染成两张一模一样的下载卡
              const dup = outFiles.value.findIndex(f => f.name === name)
              if (dup >= 0) outFiles.value.splice(dup, 1)
              outFiles.value.push({ url, name })
            }
          } else if (kind === '上下文') {
            const parts = String(body).split(':')
            const tokens = Number(parts[0]) || 0
            const win = Number(parts[1]) || 0
            ctxTokens.value = tokens
            if (win > 0) ctxWindow.value = win
          } else if (kind === '思考开始') {
            // 模型开始思考：插入进行中的步骤，本地计时
            // 防御：上一条思考步还没收尾时直接复用，避免出现两条并行的「正在思考」
            const lastStep = steps.value[steps.value.length - 1]
            if (lastStep && lastStep.type === 'thought' && lastStep.running) {
              lastStep.startAt = Date.now()
              lastStep.text = '正在思考…'
            } else {
              pushStep({ type: 'thought', text: '正在思考…', running: true, startAt: Date.now() })
            }
          } else if (kind === '思考') {
            chunkTarget = 'answer'
            const last = steps.value[steps.value.length - 1]
            if (last && last.type === 'thought' && last.running) {
              last.text = body
            } else {
              pushStep({ type: 'thought', text: body, running: true, startAt: Date.now() })
            }
          } else if (kind === '思考耗时') {
            // 本步思考结束：写入最终耗时
            const last = steps.value[steps.value.length - 1]
            if (last && last.running) {
              last.running = false
              last.costMs = Number(body) || (Date.now() - (last.startAt || Date.now()))
            }
          } else if (kind === '工具开始') {
            // 工具刚开跑：立刻插入一条进行中的步骤，前端本地计时
            pushStep({ type: 'tool', title: body, result: '', running: true, startAt: Date.now() })
          } else if (kind === '工具') {
            chunkTarget = 'tool'
            // 工具执行结束：把开始帧插入的那条步骤收尾，并写入最终耗时
            const m = /耗时\s*(\d+)\s*ms/.exec(body)
            const last = steps.value[steps.value.length - 1]
            if (last && last.type === 'tool' && last.running) {
              last.running = false
              last.costMs = m ? Number(m[1]) : (Date.now() - (last.startAt || Date.now()))
              last.title = body.replace(/\s*耗时\s*\d+\s*ms\s*$/, '')
            } else {
              pushStep({ type: 'tool', title: body, result: '', running: false, costMs: m ? Number(m[1]) : null })
            }
          } else if (kind === '工具结果结束') {
            chunkTarget = 'answer'
          } else if (kind === '答案') {
            chunkTarget = 'answer'
          } else if (kind === '完成') {
            sawDone = true
            finishRun()
          }
        },
        onChunk: (text) => {
          if (!text) return
          if (chunkTarget === 'tool' && steps.value.length) {
            const last = steps.value[steps.value.length - 1]
            if (last.type === 'tool') {
              last.result += text
              scrollToBottom()
              return
            }
          }
          appendAnswer(text)
        },
        onDone: () => {
          flushAnswer()
          // 关键：正常结束必须有「完成」帧。没有就是被中断（进程被杀 / 网关断开），
          // 此时 HTTP 层仍是 200，拿不到任何错误回调 —— 必须自己判定并提示。
          if (!sawDone) {
            interrupted.value = true
            errorMsg.value = answer.value
              ? '回答被中断，以上内容可能不完整，请重试'
              : '回答被中断，请重试'
          }
          finishRun()
        },
        onError: (err) => {
          flushAnswer()
          const msg = (err && err.message) || '智能体运行失败，请重试'
          if (/取消|cancel/i.test(msg)) {
            // 用户主动停止：不是错误，不显示红字
            cancelled.value = true
            errorMsg.value = ''
          } else if (answer.value) {
            interrupted.value = true
            errorMsg.value = msg + '（以上内容可能不完整，可重试）'
          } else {
            errorMsg.value = msg
          }
          finishRun()
        }
      }
    )
  } catch (e) {
    running.value = false
    errorMsg.value = (e && e.message) || '智能体运行失败，请重试'
  }
}

/** 取消本次运行 */
const onCancel = async () => {
  if (!runId.value || !running.value) return
  try {
    await cancelAgentRun(runId.value)
    uni.showToast({ title: '已发送取消请求', icon: 'none' })
  } catch (e) {
    uni.showToast({ title: (e && e.message) || '取消失败', icon: 'none' })
  }
}

const reset = () => {
  started.value = false
  running.value = false
  steps.value = []
  answer.value = ''
  errorMsg.value = ''
  goal.value = ''
  sentGoal.value = ''
  quotedText.value = ''
  attachments.value = []
  runStartAt.value = 0
  runEndAt.value = 0
  stopTick()
  runId.value = ''
  typing.value = false
  chunkTarget = 'answer'
}
</script>

<style lang="scss" scoped>
$ref-orange: #F5671D;
$ref-ink: var(--text-primary);
$ref-sub: var(--text-secondary);

.page {
  position: relative;
  height: 100vh;
  /* #ifdef H5 */
  height: calc(100vh - var(--window-bottom, 0px));
  /* #endif */
  background: var(--bg-page);
  display: flex;
  flex-direction: column;
  padding-top: var(--status-bar-height, 0px);
}

.topbar {
  position: relative;
  height: 136rpx;
  padding: 0 32rpx;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14rpx;
  flex-shrink: 0;
}
.topbar__text { display: flex; flex-direction: column; }
.topbar__title { font-size: 34rpx; font-weight: 700; color: $ref-ink; }
.topbar__sub { font-size: 22rpx; color: $ref-sub; margin-top: 4rpx; }

/* 欢迎态 */
.welcome {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 40rpx 56rpx 0;
}
.welcome--plain { padding-top: 120rpx; }
/* 欢迎态没有形象图了：整体下移一点，避免标题贴在顶栏下 */
.welcome { padding-top: 120rpx; }
.welcome__eyebrow {
  font-size: 20rpx; letter-spacing: 3rpx; color: #8A8A8A; font-weight: 600;
  margin-bottom: 10rpx; align-self: flex-start;
}
.welcome__t1 { margin-top: 0; font-size: 38rpx; font-weight: 700; color: $ref-ink; }
.welcome__t2 { margin-top: 10rpx; font-size: 28rpx; color: $ref-sub; }
.sugs__label {
  margin-top: 44rpx;
  font-size: 24rpx;
  color: $ref-sub;
  align-self: flex-start;
}
.sugs { margin-top: 16rpx; width: 100%; display: flex; flex-direction: column; gap: 18rpx; }
.sug {
  background: var(--bg-card);
  border-radius: 999rpx;
  padding: 22rpx 24rpx;
  font-size: 26rpx;
  text-align: left;
  color: $ref-ink;
  display: flex;
  align-items: center;
  gap: 16rpx;
  min-height: 96rpx;
  box-sizing: border-box;
}
.sug__ico { width: 34rpx; height: 34rpx; flex-shrink: 0; }
.sug__t { flex: 1; min-width: 0; font-size: 26rpx; color: $ref-ink; }
.sug__chev { font-size: 30rpx; color: #111111; opacity: .55; }
.sug:active { opacity: .9; }

/* 对话态 */
.chat { flex: 1; min-height: 0; padding: 8rpx 32rpx 24rpx; }
.msg { display: flex; margin-bottom: 22rpx; }
.msg--me { justify-content: flex-end; }
.me-col { display: flex; flex-direction: column; align-items: flex-end; max-width: 76%; }
.msg--ai { display: block; }

.bubble--me {
  max-width: 100%;
  /* 底色固定浅暖色，文字必须固定深色 —— 用 token 会在深色主题下变成浅字压浅底 */
  background: #FBE3D5;
  color: #3D2B20;
  font-size: 27rpx;
  line-height: 1.6;
  padding: 20rpx 24rpx;
  border-radius: 24rpx 24rpx 6rpx 24rpx;
}
.attach-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 12rpx;
  /* 与输入框外框同一条左边线（composer 的 margin 是 24rpx），否则附件会缩进一截 */
  padding: 0 24rpx 14rpx;
  flex-shrink: 0;
}
.attach-chip {
  display: flex;
  align-items: center;
  gap: 10rpx;
  max-width: 100%;
  padding: 10rpx 18rpx;
  border-radius: 999rpx;
  background: var(--bg-gray);
}
.attach-chip__n {
  font-size: 22rpx;
  color: var(--text-secondary);
  max-width: 380rpx;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}
.attach-chip__x {
  font-size: 26rpx;
  line-height: 1;
  color: var(--text-tertiary);
}
.attach-chip__ico {
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  color: var(--brand-primary);
}
.attach-ico {
  width: 26rpx;
  height: 26rpx;
}

.files { display: flex; flex-direction: column; gap: 10rpx; align-items: flex-end; }
.file {
  background: var(--bg-card); border-radius: 14rpx; padding: 12rpx 16rpx;
  display: flex; align-items: center; gap: 12rpx; font-size: 24rpx;
}
.file__x { color: $ref-sub; }
.file__ico { display: flex; align-items: center; flex-shrink: 0; color: var(--brand-primary); }

.ai-avatar-wrap {
  position: relative;
  width: 104rpx;
  height: 104rpx;
  flex-shrink: 0;
}
.topbar__avatar {
  display: flex;
  align-items: center;
}
.ai-avatar {
  width: 96rpx;
  height: 96rpx;
  border-radius: 22rpx;
  background: #FFFFFF;
  border: 2rpx solid #111111;
  display: flex;
  align-items: center;
  justify-content: center;
  box-sizing: border-box;
}
.ai-avatar__img {
  width: 100%;
  height: 100%;
  display: block;
  border-radius: inherit;
}
.ai-avatar__svg { width: 68%; height: 68%; display: none; }
.ai-badge {
  position: absolute;
  right: -4rpx;
  top: -4rpx;
  width: 42rpx;
  height: 42rpx;
  border-radius: 50%;
  background: var(--bg-card);
  border: 2rpx solid $ref-orange;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 2rpx 6rpx rgba(0,0,0,.08);
}
.ai-badge__q { font-size: 22rpx; font-weight: 700; color: $ref-orange; line-height: 1; }
.ai-badge__ico { width: 22rpx; height: 22rpx; }
/* 三态：同一张图，只改动效，保证颗粒一致 */
.ai-avatar-wrap.is-thinking { animation: botThink 2.2s ease-in-out infinite; }
.ai-avatar-wrap.is-idea     { animation: botIdea 1.1s ease-out infinite; }
@keyframes botThink {
  0%, 100% { transform: scale(1);    opacity: .85; }
  50%      { transform: scale(1.08); opacity: 1; }
}
@keyframes botIdea {
  0%   { transform: scale(1)    rotate(0deg); }
  25%  { transform: scale(1.16) rotate(-6deg); }
  50%  { transform: scale(1.04) rotate(4deg); }
  100% { transform: scale(1)    rotate(0deg); }
}
.ai-body { width: 100%; display: flex; flex-direction: column; gap: 16rpx; }

.card { background: var(--bg-card); border-radius: 24rpx; padding: 24rpx; }
.card__title { font-size: 26rpx; font-weight: 700; color: $ref-ink; margin-bottom: 16rpx; }
.card__title--toggle { display: flex; align-items: center; justify-content: space-between; }
.card__meta { display: flex; align-items: center; gap: 8rpx; }
.card__count { font-size: 22rpx; font-weight: 400; color: $ref-sub; }
.card__count--total { color: $ref-orange; }
.card__chev { width: 28rpx; height: 28rpx; color: $ref-sub; transition: transform 0.2s ease; }
.card__chev--collapsed { transform: rotate(180deg); }
.card--answer { font-size: 27rpx; color: $ref-ink; line-height: 1.7; }
.quote-bar {
  display: flex;
  align-items: flex-start;
  gap: 12rpx;
  margin-bottom: 14rpx;
  padding: 12rpx 16rpx;
  border-radius: 12rpx;
  background: var(--bg-gray);
  border-left: 6rpx solid var(--brand-primary);
}
.quote-bar__txt {
  flex: 1;
  font-size: 22rpx;
  line-height: 1.5;
  color: var(--text-secondary);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.quote-bar__x {
  flex-shrink: 0;
  font-size: 26rpx;
  line-height: 1.2;
  color: var(--text-tertiary);
}
.ans-foot {
  margin-top: 20rpx;
  padding-top: 18rpx;
  border-top: 1rpx solid var(--border-color);
}
.ans-disclaimer {
  display: block;
  font-size: 22rpx;
  line-height: 1.5;
  color: var(--text-tertiary);
}
.img-cards { display: flex; flex-direction: column; gap: 16rpx; margin-top: 16rpx; }
.img-card {
  background: var(--bg-card);
  border-radius: 24rpx;
  overflow: hidden;
}
.img-card__img { display: block; width: 100%; }
.img-card__bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16rpx 20rpx;
}
.img-card__name { font-size: 22rpx; color: var(--text-tertiary); }
.img-card__dl {
  display: flex;
  align-items: center;
  gap: 8rpx;
  padding: 8rpx 18rpx;
  border-radius: 999rpx;
  background: var(--bg-gray);
}
.img-card__dl svg {
  width: 26rpx; height: 26rpx; fill: none;
  stroke: var(--brand-primary); stroke-width: 1.8;
  stroke-linecap: round; stroke-linejoin: round;
}
.img-card__dl text { font-size: 22rpx; color: var(--brand-primary); }

.ans-acts { display: flex; gap: 16rpx; margin-top: 16rpx; }
.ans-act {
  width: 68rpx;
  height: 68rpx;
  border-radius: 18rpx;
  background: var(--bg-gray);
  display: flex;
  align-items: center;
  justify-content: center;
}
.ans-act:active { opacity: 0.65; }
/* 重新生成固定在最右侧 */
.ans-act--right { margin-left: auto; }
.ans-act svg {
  width: 34rpx;
  height: 34rpx;
  flex-shrink: 0;
  fill: none;
  stroke: var(--brand-primary);
  stroke-width: 1.8;
  stroke-linecap: round;
  stroke-linejoin: round;
}

.tl { display: flex; gap: 16rpx; padding: 12rpx 0; align-items: flex-start; }
.tl__dot {
  width: 44rpx; height: 44rpx; border-radius: 50%;
  background: $ref-orange;
  display: flex; align-items: center; justify-content: center;
  flex-shrink: 0;
}
.tl__ico { width: 26rpx; height: 26rpx; }
.tl--run .tl__dot { background: var(--bg-card); border: 3rpx solid $ref-orange; }
.tl--wait .tl__dot { background: #EFEFF3; }
.tl__ring,
.tl__spin {
  width: 30rpx; height: 30rpx;
  flex-shrink: 0;
  animation: spin .9s linear infinite;
  transform-origin: 50% 50%;
}
@keyframes spin { to { transform: rotate(360deg); } }
/* 执行中的步骤：文字亮度呼吸（1 → 0.35 → 1），提示「正在处理」 */
@keyframes step-breathe {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.45; }
}
.tl__t--live {
  animation: step-breathe 2s ease-in-out infinite;
}
/* 历史里的思考文本可能较长，最多展示两行 */
.tl__t--hist {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
/* 历史回放：工具步骤里同时保留了当时的思考，展开任务规划时一并显示 */
.tl__thought {
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
  margin-top: 4rpx;
  font-size: 22rpx;
  line-height: 1.55;
  color: $ref-sub;
}

.tl__body { flex: 1; min-width: 0; }
.tl__t { display: block; font-size: 26rpx; font-weight: 600; color: $ref-ink; }
.tl__s { display: block; margin-top: 4rpx; font-size: 22rpx; color: $ref-sub; }
.tl--run .tl__s { color: $ref-orange; }
.tl__empty { display: flex; align-items: center; gap: 12rpx; padding: 8rpx 0; }
.tl__empty-t { font-size: 25rpx; color: $ref-sub; }

.typing { display: flex; align-items: center; gap: 10rpx; padding-left: 6rpx; }
.typing__t { font-size: 24rpx; color: $ref-sub; }
.typing__dots { display: flex; gap: 6rpx; }
.typing__dots i {
  width: 8rpx; height: 8rpx; border-radius: 50%; background: #C9C9D2;
  animation: blink 1.2s infinite;
}
.typing__dots i:nth-child(2) { animation-delay: .2s; }
.typing__dots i:nth-child(3) { animation-delay: .4s; }
@keyframes blink { 0%,60%,100% { opacity: .3 } 30% { opacity: 1 } }

.err { font-size: 24rpx; color: #C0392B; }

/* 错误块（带「重试」） */
.err-box {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16rpx;
  margin-top: 12rpx;
  padding: 16rpx 20rpx;
  border-radius: 14rpx;
  background: rgba(224, 49, 49, 0.08);
}
.err-box__t { flex: 1; font-size: 24rpx; line-height: 1.5; color: #C0392B; }
.err-box__btn {
  flex-shrink: 0;
  padding: 8rpx 22rpx;
  border-radius: 999rpx;
  background: var(--brand-primary);
  color: #fff;
  font-size: 24rpx;
}

/* 半截回答的中断提示 */
.ans-broken {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16rpx;
  margin-top: 16rpx;
  padding-top: 16rpx;
  border-top: 1rpx dashed var(--border-color);
}
.ans-broken__t { flex: 1; font-size: 22rpx; color: var(--text-tertiary); }
.ans-broken__btn {
  flex-shrink: 0;
  padding: 8rpx 22rpx;
  border-radius: 999rpx;
  border: 1rpx solid var(--brand-primary);
  color: var(--brand-primary);
  font-size: 22rpx;
}
.ans-broken--cancel .ans-broken__t { color: var(--text-tertiary); }

/* 输入条（两行：输入 + 工具栏） */
.composer {
  flex-shrink: 0;
  margin: 0 24rpx 16rpx;
  background: var(--bg-card);
  border-radius: 32rpx;
  padding: 20rpx 24rpx 16rpx;
}
.composer__input {
  width: 100%;
  height: 108rpx;
  padding: 10rpx 0;
  box-sizing: border-box;
  font-size: 29rpx;
  line-height: 44rpx;
  color: $ref-ink;
  overflow-y: auto;
  resize: none;
}
.composer__row {
  display: flex;
  align-items: center;
  margin-top: 12rpx;
}
.composer__plus {
  width: 64rpx; height: 64rpx; border-radius: 50%;
  display: flex; align-items: center; justify-content: center;
  font-size: 38rpx; color: #4A4A54;
  background: var(--bg-gray);
}
.composer__ring {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0 6rpx 0 4rpx;
  flex-shrink: 0;
}
.composer__ctx-ring {
  width: 30rpx;
  height: 30rpx;
  flex-shrink: 0;
}
.composer__skill {
  display: flex; align-items: center;
  height: 52rpx; padding: 0 18rpx; margin-left: 12rpx;
  border-radius: 26rpx;
  background: var(--bg-gray);
  max-width: 240rpx;
}
.composer__skill--on { background: rgba(255, 122, 51, .12); }
.composer__skill-t {
  font-size: 24rpx; color: $ref-sub;
  white-space: nowrap; overflow: hidden; text-overflow: ellipsis;
}
.composer__skill--on .composer__skill-t { color: $ref-orange; }
.composer__gap { flex: 1; }

/* ---------- 技能选择浮层 ---------- */
.skill-bar {
  display: flex; align-items: center; gap: 10rpx;
  margin-bottom: 12rpx; padding: 10rpx 16rpx;
  border-radius: 12rpx;
  background: rgba(255, 122, 51, .1);
}
.skill-bar__k { font-size: 20rpx; color: $ref-orange; letter-spacing: 1rpx; }
.skill-bar__n { flex: 1; font-size: 23rpx; color: $ref-ink; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.skill-bar__x { font-size: 26rpx; color: $ref-sub; padding: 0 4rpx; }

/* 浮层贴视口底部定位：
   absolute 是相对滚动容器算的，页面一滚动 bottom 就不准，会压到输入条上。
   用 fixed + 限宽居中，桌面端也落在 750 的内容框里。 */
.skill-menu {
  position: fixed;
  left: 50%;
  transform: translateX(-50%);
  width: min(calc(100% - 48rpx), 702px);
  bottom: 200rpx;
  z-index: 21;
  max-height: 72vh;
  display: flex; flex-direction: column;
  background: var(--bg-card);
  border-radius: 24rpx;
  box-shadow: 0 10rpx 32rpx rgba(0, 0, 0, .14);
  overflow: hidden;
}
.skill-menu--tpl { max-height: 66vh; }
.tpl-gallery { display: flex; flex-wrap: wrap; gap: 16rpx; padding: 8rpx 20rpx 20rpx; }
.tpl-card {
  width: calc(33.33% - 12rpx); box-sizing: border-box;
  border-radius: 14rpx; overflow: hidden;
  border: 2rpx solid var(--border-color);
  background: var(--bg-card);
}
.tpl-card--on { border-color: $ref-orange; box-shadow: 0 0 0 2rpx rgba(255,122,51,.35); }
.tpl-card__img {
  width: 100%; aspect-ratio: 16 / 9; height: auto;
  background-color: var(--bg-gray);
  background-size: cover; background-position: center top; background-repeat: no-repeat;
}
.tpl-card__foot { display: flex; align-items: center; justify-content: space-between; padding: 8rpx 12rpx; }
.tpl-card__img--swatch { display: flex; flex-direction: column; align-items: flex-start;
  justify-content: flex-end; gap: 6rpx; padding: 12rpx 14rpx; box-sizing: border-box; }
.tpl-swatch__bar { height: 10rpx; border-radius: 2rpx; }
.tpl-swatch__bar:nth-child(1) { width: 60%; }
.tpl-swatch__bar:nth-child(2) { width: 38%; }
.tpl-swatch__bar:nth-child(3) { width: 22%; }
.skill-menu__upload { margin-left: auto; font-size: 24rpx; color: var(--brand-primary);
  padding: 4rpx 10rpx; border: 1rpx solid var(--brand-primary); border-radius: 8rpx; }
.tpl-card__code { flex: 1; min-width: 0; overflow: hidden; white-space: nowrap;
  text-overflow: ellipsis; font-size: 22rpx; color: $ref-ink; font-family: Consolas, monospace; }
.tpl-card__ok { font-size: 22rpx; color: $ref-orange; }
.tpl-card__preview { font-size: 20rpx; color: var(--text-tertiary); padding: 0 8rpx; }
.doc-thumb {
  width: 100%; aspect-ratio: 3 / 4; background: #fff; box-sizing: border-box;
  display: flex; flex-direction: column; align-items: stretch; gap: 4rpx; overflow: hidden;
}
.doc-thumb__title { font-size: 8px; font-weight: 700; color: #111; text-align: center; margin-bottom: 2px; }
.doc-thumb__line { height: 2px; background: #BDBDBD; border-radius: 1px; }
.doc-thumb__line--h1 { height: 3px; background: #333; width: 55%; margin-top: 2px; }
.doc-thumb__line--h2 { height: 3px; background: #333; width: 42%; margin-top: 2px; }
.doc-thumb__line--short { width: 70%; }

.theme-item {
  display: flex; align-items: center; gap: 14rpx;
  padding: 14rpx 24rpx;
}
.theme-item--on { background: rgba(255, 122, 51, .08); }
.theme-item:active { background: var(--bg-gray); }
.theme-item__dots { display: flex; gap: 6rpx; flex-shrink: 0; }
.theme-dot { width: 26rpx; height: 26rpx; border-radius: 50%; }
.theme-item__main { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2rpx; }
.theme-item__t { font-size: 25rpx; color: $ref-ink; }
.theme-item__d { font-size: 20rpx; color: var(--text-tertiary); }
.skill-menu__head { display: flex; align-items: baseline; gap: 12rpx; padding: 22rpx 24rpx 8rpx; }
.skill-menu__title { font-size: 27rpx; font-weight: 600; color: $ref-ink; }
.skill-menu__hint { font-size: 21rpx; color: var(--text-tertiary); }
.skill-menu__search {
  margin: 8rpx 20rpx 12rpx; height: 64rpx; padding: 0 18rpx;
  font-size: 25rpx; color: $ref-ink;
  background: var(--bg-gray); border-radius: 14rpx;
}
/* 列表区给确定高度：uni 的 scroll-view 内层 height:100% 需要宿主有确定高度，
   否则内容溢出被浮层裁掉（之前 5 个技能只能看到 4 个） */
/* 必须给确定高度，uni 的 scroll-view 内层才会跟着约束；否则内容会溢出浮层被裁剪 */
.skill-menu__body { flex: 1 1 auto; min-height: 0; height: 56vh; }
.skill-quick { display: flex; flex-wrap: wrap; gap: 12rpx; padding: 4rpx 24rpx 14rpx; }
.skill-quick__chip {
  display: flex; align-items: center; gap: 10rpx;
  padding: 12rpx 18rpx; border-radius: 16rpx;
  background: var(--bg-gray);
}
.skill-quick__chip--on { background: rgba(255, 122, 51, .14); }
.skill-quick__ico {
  width: 36rpx; height: 36rpx; border-radius: 10rpx;
  display: flex; align-items: center; justify-content: center;
  font-size: 19rpx; color: $ref-orange; background: rgba(255, 122, 51, .12);
}
.skill-quick__meta { display: none; }
.skill-quick__t { font-size: 23rpx; color: $ref-ink; }
.skill-menu__group {
  padding: 14rpx 24rpx 6rpx;
  font-size: 21rpx; color: var(--text-tertiary);
}
.skill-item {
  display: flex; align-items: center; gap: 14rpx;
  padding: 14rpx 24rpx;
}
.skill-item:active { background: var(--bg-gray); }
.skill-item__ico {
  width: 52rpx; height: 52rpx; border-radius: 14rpx; flex-shrink: 0;
  display: flex; align-items: center; justify-content: center;
  font-size: 24rpx; color: $ref-orange;
  background: rgba(255, 122, 51, .1);
}
.skill-item__main { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2rpx; }
.skill-item__t { font-size: 25rpx; color: $ref-ink; }
.skill-item__d {
  font-size: 21rpx; color: var(--text-tertiary);
  display: -webkit-box; -webkit-line-clamp: 1; -webkit-box-orient: vertical; overflow: hidden;
}
.skill-item__ok { font-size: 24rpx; color: $ref-orange; }
.skill-menu__empty { padding: 28rpx 24rpx; font-size: 23rpx; color: var(--text-tertiary); text-align: center; }
.composer__model {
  display: flex;
  align-items: center;
  gap: 6rpx;
  padding: 0 12rpx;
  max-width: 260rpx;
}
.composer__model-t {
  font-size: 27rpx;
  color: $ref-ink;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.composer__chev { font-size: 28rpx; color: $ref-sub; }
.composer__send {
  width: 72rpx; height: 72rpx; border-radius: 50%;
  background: $ref-orange; color: #fff;
  display: flex; align-items: center; justify-content: center;
  margin-left: 12rpx;
}
.send-arrow { font-size: 34rpx; font-weight: 700; line-height: 1; }
.composer__stop {
  width: 72rpx; height: 72rpx; border-radius: 50%;
  background: #E14B3B;
  display: flex; align-items: center; justify-content: center;
  margin-left: 12rpx;
}
.stop-square { width: 26rpx; height: 26rpx; border-radius: 5rpx; background: var(--bg-card); }

.ctx-menu {
  position: absolute;
  right: 250rpx;
  bottom: 200rpx;
  z-index: 21;
  min-width: 260rpx;
  background: var(--bg-card);
  border-radius: 20rpx;
  padding: 18rpx 24rpx;
  box-shadow: 0 8rpx 28rpx rgba(0, 0, 0, 0.12);
  display: flex;
  flex-direction: column;
  gap: 6rpx;
}
.ctx-menu__t { font-size: 24rpx; color: var(--text-primary); }
.ctx-menu__s { font-size: 20rpx; color: var(--text-tertiary); }
.model-mask {
  position: absolute; left: 0; right: 0; top: 0; bottom: 0; z-index: 20;
}
.model-menu {
  position: absolute;
  right: 32rpx;
  bottom: 200rpx;
  z-index: 21;
  min-width: 260rpx;
  max-width: 420rpx;
  background: var(--bg-card);
  border-radius: 20rpx;
  padding: 6rpx 0;
  box-shadow: 0 8rpx 28rpx rgba(0, 0, 0, .12);
}
.model-menu__item {
  display: flex; align-items: center;
  padding: 16rpx 22rpx;
  font-size: 25rpx; color: $ref-ink;
}
.model-menu__item:active { background: #F6F6F9; }
.model-menu__t { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.model-menu__ok { color: $ref-ink; font-size: 24rpx; margin-left: 12rpx; }

.bottom-anchor { height: 1rpx; }

/* ==================== 会话抽屉 ==================== */
.topbar__left { display: flex; align-items: center; gap: 14rpx; min-width: 0; }
.topbar__menu {
  width: 64rpx;
  height: 64rpx;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 14rpx;
}
.topbar__menu:active { background: var(--bg-gray); }
.topbar__menu svg {
  width: 40rpx;
  height: 40rpx;
  fill: none;
  stroke: var(--text-primary);
  stroke-width: 1.8;
  stroke-linecap: round;
}

.drawer-mask {
  position: fixed;
  inset: 0;
  background: rgba(0, 0, 0, 0.35);
  z-index: 40;
}
.drawer {
  position: fixed;
  top: 0;
  left: 0;
  bottom: 0;
  width: 560rpx;
  background: var(--bg-card);
  z-index: 41;
  transform: translateX(-100%);
  transition: transform 0.25s ease;
  display: flex;
  flex-direction: column;
  box-shadow: 6rpx 0 24rpx rgba(0, 0, 0, 0.12);
}
.drawer--open { transform: translateX(0); }
.drawer__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 40rpx 32rpx 16rpx;
}
.drawer__title { font-size: 30rpx; font-weight: 700; color: var(--text-primary); }
.drawer__close { font-size: 40rpx; line-height: 1; color: var(--text-tertiary); }
.drawer__new {
  display: flex;
  align-items: center;
  gap: 10rpx;
  margin: 8rpx 24rpx 16rpx;
  padding: 20rpx 24rpx;
  border-radius: 16rpx;
  background: var(--bg-gray);
  color: var(--brand-primary);
  font-size: 26rpx;
  font-weight: 600;
}
.drawer__new-ic { font-size: 30rpx; line-height: 1; }
.drawer__list { flex: 1 1 auto; height: 0; min-height: 0; padding: 0 16rpx 32rpx; }
.drawer__item { position: relative; padding: 20rpx 56rpx 20rpx 16rpx; border-radius: 14rpx; margin-bottom: 8rpx; }
.drawer__item-main { display: flex; flex-direction: column; }
.drawer__item-del {
  position: absolute; right: 8rpx; top: 50%; transform: translateY(-50%);
  width: 44rpx; height: 44rpx; line-height: 44rpx; text-align: center;
  font-size: 26rpx; color: var(--text-tertiary); border-radius: 50%;
}
.drawer__item-del:active { background: var(--bg-gray); }
.drawer__item--on { background: var(--bg-gray); }
.drawer__item-t {
  display: block;
  font-size: 26rpx;
  color: var(--text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.drawer__item-time { display: block; margin-top: 6rpx; font-size: 20rpx; color: var(--text-tertiary); }
.drawer__empty { padding: 48rpx 16rpx; text-align: center; font-size: 24rpx; color: var(--text-tertiary); }
.drawer__foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 0 24rpx 32rpx;
  padding: 22rpx 24rpx;
  border-radius: 16rpx;
  background: var(--bg-gray);
  font-size: 26rpx;
  color: var(--text-primary);
}
.drawer__foot-chev { color: var(--text-tertiary); }

/* 工具产出的文件卡（docx/pdf 等） */
.file-cards { display: flex; flex-direction: column; gap: 12rpx; margin-top: 16rpx; }
.file-card-out {
  display: flex; align-items: center; gap: 16rpx;
  padding: 20rpx 24rpx; border-radius: 18rpx;
  background: var(--bg-gray);
}
.file-card-out__ico { width: 56rpx; height: 56rpx; color: var(--brand-primary); flex-shrink: 0; }
.file-card-out__ico svg { width: 100%; height: 100%; }
.file-card-out__body { flex: 1; min-width: 0; }
.file-card-out__name { display: block; font-size: 26rpx; color: var(--text-primary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.file-card-out__tip { display: block; margin-top: 4rpx; font-size: 21rpx; color: var(--text-tertiary); }
.file-card-out__dl { width: 56rpx; height: 56rpx; color: var(--brand-primary); flex-shrink: 0; }
.file-card-out__dl svg { width: 100%; height: 100%; }

/* 机器人配色：默认跟随当前主题的品牌色 */
.ai-avatar {
  --ai-line: var(--text-primary);
  --ai-accent: var(--brand-primary);
  --ai-face: var(--bg-card, #FFFFFF);
  --ai-mask: var(--text-primary);
  --ai-eye: var(--bg-card, #FFFFFF);
}
.ai-avatar__svg .ai-av-line { stroke: var(--ai-line); }
.ai-avatar__svg .ai-av-accent { fill: var(--ai-accent); stroke: var(--ai-line); }
.ai-avatar__svg .ai-av-face { fill: var(--ai-face); stroke: var(--ai-line); }
.ai-avatar__svg .ai-av-mask { fill: var(--ai-mask); }
.ai-avatar__svg .ai-av-eye { fill: var(--ai-eye); }


/* 失败卡片：独立于答案卡渲染 */
.err-card {
  border-color: #C0392B !important;
  box-shadow: 4px 4px 0 #C0392B !important;
}
.err-card__head {
  display: flex;
  align-items: baseline;
  gap: 12rpx;
  margin-bottom: 10rpx;
}
.err-card__t {
  font-size: 30rpx;
  font-weight: 800;
  color: #111111;
}
.err-card__s {
  font-size: 22rpx;
  font-weight: 700;
  color: #C0392B;
  border: 2px solid #C0392B;
  padding: 2rpx 10rpx;
}
.err-card__msg {
  display: block;
  font-size: 25rpx;
  line-height: 1.6;
  color: #3A3A3A;
  word-break: break-word;
}
.err-card__why {
  display: block;
  margin-top: 16rpx;
  font-size: 22rpx;
  font-weight: 700;
  color: #6B6B6B;
}
.err-card__h {
  display: flex;
  gap: 8rpx;
  margin-top: 6rpx;
}
.err-card__dot { color: #C0392B; font-size: 22rpx; }
.err-card__ht {
  flex: 1;
  font-size: 23rpx;
  line-height: 1.5;
  color: #3A3A3A;
}
.err-card__acts { margin-top: 18rpx; display: flex; }
.err-card__btn {
  padding: 10rpx 26rpx;
  border: 2px solid #111111;
  background: #FFFFFF;
  font-size: 24rpx;
  font-weight: 700;
  color: #111111;
  box-shadow: 3px 3px 0 #111111;
}
</style>
