<template>
  <view class="app-icon" :style="{ width: size, height: size }">
    <svg
      class="app-icon__svg"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      :stroke-width="stroke"
      stroke-linecap="round"
      stroke-linejoin="round"
      aria-hidden="true"
      v-html="body"
    ></svg>
  </view>
</template>

<script setup>
import { computed } from 'vue'
import { ICONS } from '@/utils/icons'

const props = defineProps({
  name: { type: String, required: true },
  size: { type: String, default: '32rpx' },
  stroke: { type: [String, Number], default: 2 }
})

const body = computed(() => ICONS[props.name] || ICONS['circle-check'] || '')
</script>

<style scoped>
.app-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  line-height: 0;
}
.app-icon__svg {
  width: 100%;
  height: 100%;
  display: block;
  overflow: visible;
}
</style>
