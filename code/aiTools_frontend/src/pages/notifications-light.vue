<template>
  <view class="themed-page themed-page--light" :style="themeVarsFor('light')">
    <NotificationCenter ref="center" skin="light" />
  </view>
</template>

<script setup>
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { themeVarsFor } from '@/utils/theme'
import NotificationCenter from '@/components/notification/NotificationCenter.vue'

const center = ref(null)
let firstShow = true
onShow(() => {
  // 首次显示由 NotificationCenter.onMounted 负责；从详情页返回时再刷新列表/角标。
  if (firstShow) {
    firstShow = false
    return
  }
  center.value?.refresh()
})
</script>

<style scoped>
.themed-page { min-height: 100vh; background: var(--bg-page); }
</style>
