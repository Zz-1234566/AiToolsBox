<template>
  <view class="brand-logo" :class="{ 'brand-logo--row': row }">
    <image class="brand-logo__mark" :style="markStyle"
           src="/static/ref/logo-brutal.png" mode="heightFix" />
    <text v-if="showName" class="brand-logo__name" :style="{ fontSize: nameSize }">AI Tools Box</text>
  </view>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  // 标志高度，如 '64rpx'（宽度按横版原图比例自动计算）
  size: { type: String, default: '64rpx' },
  // 是否显示右侧文字标
  showName: { type: Boolean, default: false },
  nameSize: { type: String, default: '26rpx' },
  // 横排（图标 + 文字），否则竖排
  row: { type: Boolean, default: false }
})

// 横版 AIT 标志的原始宽高比（1281×441）
const LOGO_RATIO = 1281 / 441
const markStyle = computed(() => {
  const m = String(props.size).match(/^([\d.]+)(rpx|px)$/)
  if (!m) return { height: props.size, width: 'auto' }
  return { height: `${parseFloat(m[1])}${m[2]}`, width: `${parseFloat(m[1]) * LOGO_RATIO}${m[2]}` }
})
</script>

<style scoped>
.brand-logo {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 16rpx;
}
.brand-logo--row {
  flex-direction: row;
}
.brand-logo__mark {
  display: block;
  flex-shrink: 0;
  object-fit: contain;
}
.brand-logo__name {
  font-weight: 800;
  color: #111111;
  letter-spacing: 0.5rpx;
  white-space: nowrap;
}
</style>
