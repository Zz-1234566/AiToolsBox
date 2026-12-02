<template>
  <view class="themed-page" :style="themeVarsFor('light')">
    <CalendarView skin="light" />
  </view>
</template>

<script setup>
import { themeVarsFor } from '@/utils/theme'
import CalendarView from '@/components/calendar/CalendarView.vue'
</script>

<style scoped>
.themed-page { min-height: 100vh; background: var(--bg-page); }
</style>
