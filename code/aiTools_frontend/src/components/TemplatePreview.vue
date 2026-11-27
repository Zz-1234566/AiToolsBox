<template>
  <view v-if="visible" class="tp-mask" @click="$emit('close')">
    <view class="tp-panel" @click.stop>
      <view class="tp-head">
        <text class="tp-title">{{ name }}</text>
        <text class="tp-close" @click="$emit('close')">关闭</text>
      </view>

      <view v-if="!images.length" class="tp-empty">
        <text class="tp-empty__t">这套模板还没有预览图</text>
        <text class="tp-empty__d">用户上传的模板只保存了配色与字体，没有成稿截图</text>
      </view>
      <swiper
        v-else
        class="tp-swiper"
        :current="current"
        @change="onChange"
        circular
      >
        <swiper-item v-for="(img, i) in images" :key="i">
          <image class="tp-img" :src="img" mode="widthFix" @click="current = i" />
        </swiper-item>
      </swiper>

      <view class="tp-foot">
        <text class="tp-counter">{{ images.length ? (current + 1) + ' / ' + images.length : '无预览' }}</text>
        <view class="tp-dots">
          <view
            v-for="(img, i) in images"
            :key="i"
            class="tp-dot"
            :class="{ 'tp-dot--on': i === current }"
          ></view>
        </view>
        <view class="tp-use" @click="$emit('use')">用这套</view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, watch } from 'vue'

const props = defineProps({
  visible: { type: Boolean, default: false },
  name: { type: String, default: '' },
  images: { type: Array, default: () => [] }
})
defineEmits(['close', 'use'])

const current = ref(0)
watch(() => props.visible, (v) => { if (v) current.value = 0 })

const onChange = (e) => { current.value = e.detail.current }
</script>

<style scoped>
.tp-mask {
  position: fixed;
  inset: 0;
  background: rgba(0, 0, 0, .72);
  z-index: 9997;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0 20rpx;
  box-sizing: border-box;
}
.tp-panel {
  width: 100%;
  max-width: 760px;
  background: var(--bg-card, #fff);
  border-radius: 20rpx;
  overflow: hidden;
}
.tp-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 24rpx 28rpx;
}
.tp-title { font-size: 30rpx; font-weight: 700; color: var(--text-primary, #17171A); }
.tp-close { font-size: 26rpx; color: var(--text-secondary, #5C5C66); }
.tp-empty {
  height: 56vw;
  max-height: 420px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 12rpx;
  background: var(--bg-gray, #f2f2f7);
}
.tp-empty__t { font-size: 28rpx; color: var(--text-secondary, #5C5C66); font-weight: 600; }
.tp-empty__d { font-size: 24rpx; color: var(--text-tertiary, #86868F); }
.tp-swiper { height: 56vw; max-height: 420px; background: var(--bg-gray, #f2f2f7); }
.tp-img { width: 100%; display: block; }
.tp-foot {
  display: flex;
  align-items: center;
  gap: 16rpx;
  padding: 20rpx 28rpx 26rpx;
}
.tp-counter { font-size: 24rpx; color: var(--text-tertiary, #86868F); }
.tp-dots { flex: 1; display: flex; gap: 8rpx; justify-content: center; }
.tp-dot { width: 12rpx; height: 12rpx; border-radius: 50%; background: var(--border-color, #ddd); }
.tp-dot--on { background: var(--brand-primary, #F5671D); }
.tp-use {
  padding: 12rpx 30rpx;
  border-radius: 999rpx;
  background: var(--brand-primary, #F5671D);
  color: #fff;
  font-size: 26rpx;
  font-weight: 600;
}
</style>
