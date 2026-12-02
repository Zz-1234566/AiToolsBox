<template>
  <view class="themed-page" :style="themeVarsFor('light')">
    <NotificationCenter skin="light" />
  </view>
</template>

<script setup>
import { themeVarsFor } from '@/utils/theme'
import NotificationCenter from '@/components/notification/NotificationCenter.vue'
</script>

<style scoped>
.themed-page { min-height: 100vh; background: var(--bg-page); }
</style>
