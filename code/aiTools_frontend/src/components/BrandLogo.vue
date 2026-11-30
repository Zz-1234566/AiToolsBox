<template>
  <view class="brand-logo" :class="{ 'brand-logo--row': row }">
    <view class="brand-logo__mark" :style="markStyle">
      <text class="brand-logo__ait" :style="{ fontSize: textSize }">AI<text class="brand-logo__t">T</text></text>
    </view>
    <text v-if="showName" class="brand-logo__name" :style="{ fontSize: nameSize }">AI Tools Box</text>
  </view>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  // 方块边长，如 '64rpx'
  size: { type: String, default: '64rpx' },
  // 是否显示右侧文字标
  showName: { type: Boolean, default: false },
  nameSize: { type: String, default: '26rpx' },
  // 横排（图标 + 文字），否则竖排
  row: { type: Boolean, default: false }
})

const markStyle = computed(() => ({ width: props.size, height: props.size }))
// 字号按方块边长的一半算（百分比是相对父级 font-size，不能用来定字号）
const textSize = computed(() => {
  const m = String(props.size).match(/^([\d.]+)(rpx|px)$/)
  return m ? `${parseFloat(m[1]) * 0.46}${m[2]}` : '30rpx'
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
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #FFFFFF;
  border: 2px solid #111111;
  box-shadow: 4px 4px 0 #F5671D;
  border-radius: 0;
  box-sizing: border-box;
  flex-shrink: 0;
}
.brand-logo__ait {
  font-family: 'JetBrains Mono', ui-monospace, 'Noto Sans Mono CJK SC', monospace;
  font-weight: 800;
  letter-spacing: 0;
  color: #111111;
  line-height: 1;
}
.brand-logo__t {
  color: #F5671D;
}
.brand-logo__name {
  font-weight: 800;
  color: #111111;
  letter-spacing: 0.5rpx;
  white-space: nowrap;
}
</style>
