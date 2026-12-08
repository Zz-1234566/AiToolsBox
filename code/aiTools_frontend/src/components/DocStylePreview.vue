<template>
  <view v-if="visible" class="dp-mask" @click="$emit('close')">
    <view class="dp-panel" @click.stop>
      <view class="dp-head">
        <view class="dp-head__text">
          <text class="dp-title">{{ current.name || '文档样式' }}</text>
          <text class="dp-sub">{{ current.summary || 'A4 正式文档' }}</text>
        </view>
        <text class="dp-close" @click="$emit('close')">关闭</text>
      </view>

      <scroll-view scroll-y class="dp-body">
        <view class="dp-paper" :style="paperStyle">
          <view class="dp-content" :style="contentStyle">
            <text class="dp-doc-title" :style="titleStyle">项目实施方案</text>
            <text class="dp-h1" :style="h1Style">1. 项目背景与目标</text>
            <text class="dp-p" :style="bodyStyle">
              本文档用于说明项目建设背景、目标与总体安排，供项目组及相关人员统一执行口径。
            </text>
            <text class="dp-h2" :style="h2Style">1.1 总体思路</text>
            <text class="dp-p" :style="bodyStyle">
              围绕业务目标拆分任务，明确责任边界、交付节点与验收标准，保证项目按计划推进。
            </text>
            <view class="dp-table" :style="tableStyle">
              <view class="dp-tr dp-tr--head">
                <text class="dp-td">阶段</text>
                <text class="dp-td">交付物</text>
                <text class="dp-td">时间</text>
              </view>
              <view class="dp-tr">
                <text class="dp-td">需求</text>
                <text class="dp-td">需求说明</text>
                <text class="dp-td">第 1 周</text>
              </view>
              <view class="dp-tr">
                <text class="dp-td">开发</text>
                <text class="dp-td">系统实现</text>
                <text class="dp-td">第 2–4 周</text>
              </view>
            </view>
          </view>
          <text v-if="current.pageNumber" class="dp-page">1</text>
        </view>
      </scroll-view>

      <view class="dp-foot">
        <view class="dp-meta">
          <text class="dp-meta__item">A4</text>
          <text class="dp-meta__item">页边距 {{ marginsLabel }}</text>
          <text class="dp-meta__item">正文 {{ current.bodySize }}pt</text>
          <text class="dp-meta__item">行距 {{ lineSpacingLabel }}</text>
        </view>
        <view class="dp-use" @click="$emit('use')">用这套</view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  visible: { type: Boolean, default: false },
  styleData: { type: Object, default: () => ({}) }
})
defineEmits(['close', 'use'])

const current = computed(() => props.styleData || {})
const paperWidth = 320
const marginsLabel = computed(() => {
  const s = current.value
  if (!s.marginTopCm) return '—'
  return `${s.marginTopCm}/${s.marginBottomCm}/${s.marginLeftCm}/${s.marginRightCm}cm`
})
const lineSpacingLabel = computed(() => {
  const s = current.value
  return s.exactLineSpacingPt ? `${s.exactLineSpacingPt}pt 固定` : `${s.lineSpacing || 1.5} 倍`
})
const paperStyle = computed(() => {
  const s = current.value
  const h = Math.round(paperWidth * (s.pageHeightMm || 297) / (s.pageWidthMm || 210))
  return { width: paperWidth + 'px', height: h + 'px' }
})
const contentStyle = computed(() => {
  const s = current.value
  const pxPerCm = paperWidth / 21
  return {
    paddingTop: Math.max(18, (s.marginTopCm || 2.3) * pxPerCm * 0.72) + 'px',
    paddingBottom: Math.max(18, (s.marginBottomCm || 2.3) * pxPerCm * 0.72) + 'px',
    paddingLeft: Math.max(18, (s.marginLeftCm || 3.17) * pxPerCm * 0.72) + 'px',
    paddingRight: Math.max(16, (s.marginRightCm || 2.59) * pxPerCm * 0.72) + 'px'
  }
})
const fontOf = (s) => [s.bodyFontCn, s.bodyFontEn].filter(Boolean).join(', ') || 'serif'
const titleStyle = computed(() => ({
  fontFamily: fontOf(current.value),
  fontSize: Math.max(15, (current.value.titleSize || 18) * 0.9) + 'px',
  fontWeight: 700
}))
const h1Style = computed(() => ({
  fontFamily: [current.value.h1FontCn, current.value.bodyFontEn].filter(Boolean).join(', '),
  fontSize: Math.max(12, (current.value.h1Size || 14) * 0.86) + 'px',
  fontWeight: 700,
  textAlign: current.value.h1Center ? 'center' : 'left'
}))
const h2Style = computed(() => ({
  fontFamily: [current.value.h2FontCn, current.value.bodyFontEn].filter(Boolean).join(', '),
  fontSize: Math.max(11, (current.value.h2Size || 12) * 0.86) + 'px',
  fontWeight: 700
}))
const bodyStyle = computed(() => ({
  fontFamily: fontOf(current.value),
  fontSize: Math.max(9, (current.value.bodySize || 12) * 0.82) + 'px',
  lineHeight: current.value.exactLineSpacingPt ? '1.65' : String(current.value.lineSpacing || 1.5),
  textIndent: '2em'
}))
const tableStyle = computed(() => ({
  fontFamily: fontOf(current.value),
  fontSize: Math.max(8, (current.value.bodySize || 12) * 0.72) + 'px'
}))
</script>

<style scoped>
.dp-mask { position: fixed; inset: 0; background: rgba(0,0,0,.72); z-index: 9997;
  display: flex; align-items: center; justify-content: center; padding: 0 20rpx; box-sizing: border-box; }
.dp-panel { width: 100%; max-width: 760px; max-height: 88vh; display: flex; flex-direction: column;
  background: var(--bg-card, #fff); border-radius: 20rpx; overflow: hidden; }
.dp-head { display: flex; align-items: center; justify-content: space-between; padding: 22rpx 28rpx 16rpx; }
.dp-head__text { display: flex; flex-direction: column; gap: 4rpx; }
.dp-title { font-size: 30rpx; font-weight: 700; color: var(--text-primary, #17171A); }
.dp-sub { font-size: 22rpx; color: var(--text-tertiary, #86868F); }
.dp-close { font-size: 26rpx; color: var(--text-secondary, #5C5C66); }
.dp-body { flex: 1; min-height: 0; background: #E9E9E9; padding: 20rpx 0; }
.dp-paper { position: relative; margin: 0 auto; background: #fff; box-shadow: 0 4rpx 20rpx rgba(0,0,0,.16);
  overflow: hidden; box-sizing: border-box; }
.dp-content { height: 100%; box-sizing: border-box; color: #111; overflow: hidden; }
.dp-doc-title { display: block; margin-bottom: 14px; }
.dp-h1 { display: block; margin: 10px 0 6px; }
.dp-h2 { display: block; margin: 8px 0 4px; }
.dp-p { display: block; margin: 0 0 6px; white-space: normal; }
.dp-table { width: 100%; border-collapse: collapse; margin-top: 8px; border: 1px solid #999; }
.dp-tr { display: flex; border-bottom: 1px solid #999; }
.dp-tr:last-child { border-bottom: none; }
.dp-tr--head { background: #EFEFEF; font-weight: 700; }
.dp-td { flex: 1; padding: 3px 4px; border-right: 1px solid #999; }
.dp-td:last-child { border-right: none; }
.dp-page { position: absolute; left: 0; right: 0; bottom: 8px; text-align: center;
  font-size: 9px; color: #333; }
.dp-foot { display: flex; align-items: center; gap: 16rpx; padding: 18rpx 28rpx 24rpx; }
.dp-meta { flex: 1; display: flex; flex-wrap: wrap; gap: 8rpx 14rpx; }
.dp-meta__item { font-size: 21rpx; color: var(--text-tertiary, #86868F); }
.dp-use { flex-shrink: 0; padding: 12rpx 30rpx; border-radius: 999rpx;
  background: var(--brand-primary, #F5671D); color: #fff; font-size: 26rpx; font-weight: 600; }
</style>
