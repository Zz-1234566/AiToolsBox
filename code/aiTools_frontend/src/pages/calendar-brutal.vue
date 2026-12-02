<template>
  <view class="themed-page" :style="themeStyle">
    <CalendarView skin="brutal" />
  </view>
</template>

<script setup>
import { themeStyle } from '@/utils/theme'
import CalendarView from '@/components/calendar/CalendarView.vue'
</script>

<style scoped>
.themed-page { min-height: 100vh; background: var(--bg-page); }
</style>
