<template>
  <view class="themed-page" :style="themeVarsFor('brutal')">
    <NotificationCenter skin="brutal" />
  </view>
</template>

<script setup>
import { themeVarsFor } from '@/utils/theme'
import NotificationCenter from '@/components/notification/NotificationCenter.vue'
</script>

<style scoped>
.themed-page { min-height: 100vh; background: var(--bg-page); }
</style>
