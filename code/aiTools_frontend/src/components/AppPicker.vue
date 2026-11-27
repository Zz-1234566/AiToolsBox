<template>
  <view v-if="visible" class="ap-mask" @click="$emit('close')">
    <view class="ap-sheet" @click.stop>
      <view class="ap-head">
        <text class="ap-title">{{ title }}</text>
        <text class="ap-cancel" @click="$emit('close')">取消</text>
      </view>
      <scroll-view scroll-y class="ap-body">
        <view
          v-for="opt in options"
          :key="opt.value"
          class="ap-item"
          :class="{ 'ap-item--on': opt.value === modelValue }"
          @click="$emit('select', opt.value); $emit('close')"
        >
          <text class="ap-item-t">{{ opt.label }}</text>
          <text v-if="opt.value === modelValue" class="ap-item-ok">✓</text>
        </view>
      </scroll-view>
    </view>
  </view>
</template>

<script setup>
/** 主题化底部选择器：替代原生 <picker>（原生弹层是系统 UI，跟不了主题） */
defineProps({
  visible: { type: Boolean, default: false },
  title: { type: String, default: '请选择' },
  options: { type: Array, default: () => [] },
  modelValue: { type: [String, Number], default: '' }
})
defineEmits(['close', 'select'])
</script>

<style scoped>
.ap-mask {
  position: fixed;
  inset: 0;
  background: rgba(0, 0, 0, .45);
  z-index: 9998;
  display: flex;
  align-items: flex-end;
}
.ap-sheet {
  width: 100%;
  max-height: 62vh;
  background: var(--bg-card, #fff);
  border-radius: 24rpx 24rpx 0 0;
  padding-bottom: env(safe-area-inset-bottom);
  display: flex;
  flex-direction: column;
}
.ap-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 26rpx 32rpx;
  border-bottom: 1rpx solid var(--border-color, #eee);
}
.ap-title { font-size: 30rpx; font-weight: 700; color: var(--text-primary, #17171A); }
.ap-cancel { font-size: 28rpx; color: var(--text-secondary, #5C5C66); }
.ap-body { flex: 1; }
.ap-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 28rpx 32rpx;
  border-bottom: 1rpx solid var(--border-light, #f2f2f7);
}
.ap-item-t { font-size: 28rpx; color: var(--text-primary, #17171A); }
.ap-item--on .ap-item-t { color: var(--brand-primary, #F5671D); font-weight: 700; }
.ap-item-ok { font-size: 28rpx; color: var(--brand-primary, #F5671D); }
</style>
