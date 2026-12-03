<template>
  <view class="themed-page themed-page--light" :style="themeVarsFor('light')">
    <CalendarView skin="light" :initial-date="initialDate" />
  </view>
</template>

<script setup>
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { themeVarsFor } from '@/utils/theme'
import CalendarView from '@/components/calendar/CalendarView.vue'

const initialDate = ref('')
onLoad((options) => {
  initialDate.value = (options && options.date) || ''
})
</script>

<style scoped>
.themed-page { min-height: 100vh; background: var(--bg-page); }
</style>
