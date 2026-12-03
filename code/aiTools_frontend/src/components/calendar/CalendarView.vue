<template>
  <view class="cal" :class="{ 'cal--brutal': skin === 'brutal' }">
    <PageHeader title="我的日程" subtitle="日历与提醒" showBack>
      <template #actions>
        <text class="cal-add" @click="openCreate()">＋ 新建</text>
      </template>
    </PageHeader>

    <view class="cal-scroll">
      <view class="cal-card">
        <view class="cal-month">
          <text class="cal-nav" @click="prevMonth">‹</text>
          <text class="cal-month__label">{{ monthLabel }}</text>
          <text class="cal-nav" @click="nextMonth">›</text>
        </view>

        <view class="cal-week">
          <text v-for="w in WEEK" :key="w" class="cal-week__item">{{ w }}</text>
        </view>
        <view class="cal-grid">
          <view
            v-for="day in days"
            :key="day.key"
            class="cal-day"
            :class="{
              'cal-day--out': !day.inMonth,
              'cal-day--today': day.isToday,
              'cal-day--on': day.key === selected
            }"
            @click="select(day)"
          >
            <text>{{ day.day }}</text>
          </view>
        </view>
      </view>

      <view class="cal-daylist">
        <view class="cal-daylist__head">
          <text class="cal-daylist__title">{{ selectedLabel }}</text>
          <text class="cal-daylist__add" @click="openCreate()">添加日程</text>
        </view>

        <view v-if="loading" class="cal-empty"><text>加载中…</text></view>
        <view v-else-if="!selectedItems.length" class="cal-empty">
          <text class="cal-empty__title">当天没有日程</text>
          <text class="cal-empty__sub">点击右上角「新建」添加</text>
        </view>

        <view v-for="item in selectedItems" :key="item.occurrenceKey || item.id" class="cal-event" @click="openEdit(item)">
          <view class="cal-event__time">
            <text>{{ item.allDay ? '全天' : formatTime(item.startTime) }}</text>
          </view>
          <view class="cal-event__body">
            <text class="cal-event__title">{{ item.title }}</text>
            <text v-if="item.description" class="cal-event__desc">{{ item.description }}</text>
            <text v-if="item.repeatType && item.repeatType !== 'none'" class="cal-event__tag">
              {{ repeatLabel(item.repeatType) }}
            </text>
          </view>
          <text class="cal-event__del" @click.stop="confirmDelete(item)">删除</text>
        </view>
      </view>

      <view class="safe-bottom"></view>
    </view>

    <!-- 新建/编辑 -->
    <view v-if="form.visible" class="cal-mask" @click.self="form.visible = false">
      <view class="cal-form">
        <!-- 标题输入固定在不滚动的头部：表单滚动时不会被顶出可视区域 -->
        <view class="cal-form__head">
          <text class="cal-form__title">{{ form.id ? '编辑日程' : '新建日程' }}</text>
          <input v-model="form.title" class="cal-input" maxlength="200" placeholder="日程标题"
                 :cursor-spacing="24" />
        </view>

        <view class="cal-form__body">
        <textarea v-model="form.description" class="cal-textarea" maxlength="1000" placeholder="备注（可选）"
                  :cursor-spacing="24" />

        <view class="cal-row">
          <text class="cal-label">日期</text>
          <picker mode="date" :value="form.date" @change="(e) => form.date = e.detail.value">
            <view class="cal-value">{{ form.date }}</view>
          </picker>
        </view>
        <view class="cal-row">
          <text class="cal-label">时间</text>
          <picker mode="time" :value="form.time" @change="onTimeChange">
            <view class="cal-value">{{ form.allDay ? '全天（点此选时间）' : form.time }}</view>
          </picker>
        </view>
        <view class="cal-row">
          <text class="cal-label">全天</text>
          <switch :checked="form.allDay === 1" @change="onAllDayChange" />
        </view>
        <view class="cal-row">
          <text class="cal-label">提醒</text>
          <picker mode="selector" :range="remindLabels" :value="form.remindIndex" @change="onRemind">
            <view class="cal-value">{{ remindLabels[form.remindIndex] }}</view>
          </picker>
        </view>
        <view class="cal-row">
          <text class="cal-label">重复</text>
          <picker mode="selector" :range="repeatLabels" :value="form.repeatIndex" @change="onRepeat">
            <view class="cal-value">{{ repeatLabels[form.repeatIndex] }}</view>
          </picker>
        </view>

        <view class="cal-form__acts">
          <text class="cal-cancel" @click="form.visible = false">取消</text>
          <text class="cal-save" :class="{ 'cal-save--busy': submitting }" @click="submit">{{ submitting ? '保存中…' : '保存' }}</text>
        </view>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import PageHeader from '@/components/PageHeader.vue'
import { showModal } from '@/utils/dialog'
import { scheduleSaveApi } from '@/api/schedule'
import { useCalendar, formatTime, parseLocal, toLocalIso, dateKey } from '@/composables/useCalendar'

const props = defineProps({
  skin: { type: String, default: 'light' },
  initialDate: { type: String, default: '' }
})

const WEEK = ['一', '二', '三', '四', '五', '六', '日']
const REMIND_VALUES = [0, 5, 15, 30, 60, 1440]
const REMIND_LABELS = ['不提醒', '提前 5 分钟', '提前 15 分钟', '提前 30 分钟', '提前 1 小时', '提前 1 天']
const REPEAT_VALUES = ['none', 'daily', 'weekly', 'monthly']
const REPEAT_LABELS = ['不重复', '每天', '每周', '每月']
const remindLabels = REMIND_LABELS
const repeatLabels = REPEAT_LABELS

const { selected, loading, monthLabel, days, selectedItems, load, select, prevMonth, nextMonth, focusDate, remove } =
  useCalendar()
const submitting = ref(false)

const selectedLabel = computed(() => {
  const d = parseLocal(`${selected.value}T00:00:00`)
  return d ? `${d.getMonth() + 1} 月 ${d.getDate()} 日` : selected.value
})

const form = reactive({
  visible: false,
  id: null,
  title: '',
  description: '',
  date: dateKey(new Date()),
  time: '09:00',
  allDay: 0,
  remindIndex: 2,
  repeatIndex: 0
})

const repeatLabel = (type) => {
  const i = REPEAT_VALUES.indexOf(type)
  return i >= 0 ? REPEAT_LABELS[i] : ''
}

const openCreate = () => {
  Object.assign(form, {
    visible: true,
    id: null,
    title: '',
    description: '',
    date: selected.value,
    time: '09:00',
    allDay: 0,
    remindIndex: 2,
    repeatIndex: 0
  })
}

const openEdit = (item) => {
  // 重复系列里点开任意一次 occurrence 时，表单回到系列原始开始时间，避免保存后整体平移。
  const seriesStart = item.seriesStartTime || item.startTime
  const start = parseLocal(seriesStart)
  const remindIndex = Math.max(0, REMIND_VALUES.indexOf(item.remindBeforeMinutes))
  const repeatIndex = Math.max(0, REPEAT_VALUES.indexOf(item.repeatType || 'none'))
  Object.assign(form, {
    visible: true,
    id: item.id,
    title: item.title,
    description: item.description || '',
    date: start ? dateKey(start) : selected.value,
    time: start ? formatTime(seriesStart) : '09:00',
    allDay: item.allDay ? 1 : 0,
    remindIndex,
    repeatIndex
  })
}

/** 选具体时间 = 自动关闭“全天”，否则选了时间仍显示全天 */
const onTimeChange = (e) => {
  form.time = e.detail.value
  form.allDay = 0
}

/** 开关全天：开时把时间归零，关时给一个默认上午时间，避免显示 00:00 */
const onAllDayChange = (e) => {
  form.allDay = e.detail.value ? 1 : 0
  if (form.allDay === 1) {
    form.time = '00:00'
  } else if (form.time === '00:00') {
    form.time = '09:00'
  }
}

const onRemind = (e) => { form.remindIndex = Number(e.detail.value) || 0 }
const onRepeat = (e) => { form.repeatIndex = Number(e.detail.value) || 0 }

const submit = async () => {
  if (submitting.value) return
  if (!form.title.trim()) {
    uni.showToast({ title: '请填写日程标题', icon: 'none' })
    return
  }
  const time = form.allDay === 1 ? '00:00' : form.time
  const start = new Date(`${form.date}T${time}:00`)
  if (Number.isNaN(start.getTime())) {
    uni.showToast({ title: '日期时间不合法', icon: 'none' })
    return
  }
  const end = new Date(start.getTime() + 60 * 60 * 1000)
  submitting.value = true
  try {
    await scheduleSaveApi({
      id: form.id || undefined,
      title: form.title.trim(),
      description: form.description || undefined,
      startTime: toLocalIso(start),
      endTime: toLocalIso(end),
      allDay: form.allDay,
      remindBeforeMinutes: REMIND_VALUES[form.remindIndex],
      repeatType: REPEAT_VALUES[form.repeatIndex]
    })
    form.visible = false
    uni.showToast({ title: '已保存', icon: 'success' })
    // 日期可能被 picker 改到其它月份：切到保存日期所在月再刷新，避免“保存成功但列表为空”。
    focusDate(start)
    await load()
  } catch (e) { /* request.js 已提示 */ } finally {
    submitting.value = false
  }
}

const confirmDelete = (item) => {
  const isSeries = item.repeatType && item.repeatType !== 'none'
  showModal({
    title: isSeries ? '删除重复日程' : '删除日程',
    content: isSeries
      ? `「${item.title}」是${repeatLabel(item.repeatType)}重复的日程，删除会同时清除整个系列和所有提醒。确定删除吗？`
      : `确定删除「${item.title}」吗？`,
    confirmColor: 'var(--color-danger)',
    success: async (res) => {
      if (!res.confirm) return
      try {
        await remove(item.id)
        uni.showToast({ title: '已删除', icon: 'none' })
      } catch (e) { /* request.js 已提示 */ }
    }
  })
}

onMounted(async () => {
  const q = props.initialDate
  if (q) {
    const d = parseLocal(q.length === 10 ? `${q}T00:00:00` : q)
    if (d) focusDate(d)
  }
  await load()
})
</script>

<style lang="scss" scoped>
.cal { min-height: 100vh; background: var(--bg-page); display: flex; flex-direction: column; }
.cal-scroll { padding: 24rpx 24rpx 40rpx; box-sizing: border-box; }
.cal-add { font-size: 26rpx; color: var(--brand-primary); font-weight: 600; }

.cal-card {
  background: var(--bg-card);
  border-radius: var(--radius-card, 20rpx);
  padding: 24rpx 20rpx 18rpx;
  border: 1rpx solid var(--border-color);
}
.cal-month { display: flex; align-items: center; justify-content: center; gap: 40rpx; padding-bottom: 18rpx; }
.cal-month__label { font-size: 32rpx; font-weight: 700; color: var(--text-primary); }
.cal-nav { font-size: 44rpx; color: var(--text-secondary); padding: 0 16rpx; }
.cal-week { display: flex; }
.cal-week__item { flex: 1; text-align: center; font-size: 22rpx; color: var(--text-tertiary); padding: 10rpx 0; }
.cal-grid { display: flex; flex-wrap: wrap; }
.cal-day {
  width: 14.285%;
  height: 76rpx;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 26rpx;
  color: var(--text-primary);
}
.cal-day--out { color: var(--text-tertiary); opacity: 0.45; }
.cal-day--today { color: var(--brand-primary); font-weight: 700; }
.cal-day--on { background: var(--brand-primary); color: #fff; border-radius: 50%; font-weight: 700; }

.cal-daylist { margin-top: 24rpx; }
.cal-daylist__head { display: flex; justify-content: space-between; align-items: baseline; padding: 8rpx 4rpx 16rpx; }
.cal-daylist__title { font-size: 28rpx; font-weight: 600; color: var(--text-primary); }
.cal-daylist__add { font-size: 24rpx; color: var(--brand-primary); }

.cal-empty { padding: 80rpx 0; text-align: center; display: flex; flex-direction: column; gap: 10rpx; }
.cal-empty__title { font-size: 28rpx; color: var(--text-secondary); }
.cal-empty__sub { font-size: 24rpx; color: var(--text-tertiary); }

.cal-event {
  display: flex;
  gap: 18rpx;
  padding: 22rpx;
  margin-bottom: 16rpx;
  background: var(--bg-card);
  border-radius: var(--radius-card, 20rpx);
  border: 1rpx solid var(--border-color);
}
.cal-event__time { width: 100rpx; font-size: 26rpx; font-weight: 700; color: var(--brand-primary); }
.cal-event__body { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 8rpx; }
.cal-event__title { font-size: 28rpx; font-weight: 600; color: var(--text-primary); }
.cal-event__desc { font-size: 24rpx; color: var(--text-secondary); word-break: break-all; }
.cal-event__tag {
  align-self: flex-start;
  font-size: 20rpx;
  color: var(--brand-primary);
  background: var(--brand-primary-light);
  padding: 2rpx 12rpx;
  border-radius: 999rpx;
}
.cal-event__del { font-size: 22rpx; color: var(--color-danger); align-self: center; }

.cal-mask {
  position: fixed; inset: 0; z-index: 999;
  background: rgba(0, 0, 0, 0.4);
  display: flex; align-items: flex-end;
}
.cal-form {
  width: 100%;
  max-height: 86vh;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  background: var(--bg-card);
  border-radius: 28rpx 28rpx 0 0;
  padding: 32rpx 28rpx calc(28rpx + env(safe-area-inset-bottom));
  box-sizing: border-box;
}
.cal-form__head { flex-shrink: 0; }
.cal-form__body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  -webkit-overflow-scrolling: touch;
}
.cal-form__title { display: block; font-size: 32rpx; font-weight: 700; color: var(--text-primary); margin-bottom: 20rpx; }
.cal-textarea {
  width: 100%; box-sizing: border-box;
  background: var(--bg-gray); color: var(--text-primary);
  border-radius: 14rpx; padding: 18rpx 20rpx; font-size: 28rpx; margin-bottom: 16rpx;
}
/* 标题输入：单独放大，避免“字号小 + 高度不够”导致输入内容看不清 */
.cal-input {
  width: 100%;
  height: 96rpx;
  min-height: 96rpx;
  box-sizing: border-box;
  background: var(--bg-gray);
  color: var(--text-primary);
  border-radius: 14rpx;
  padding: 0 24rpx;
  font-size: 32rpx;
  line-height: 96rpx;
  margin-bottom: 24rpx;
}
.cal-input :deep(input) { font-size: 32rpx; line-height: 96rpx; }
.cal-textarea { height: 140rpx; }
.cal-row { display: flex; align-items: center; justify-content: space-between; padding: 16rpx 4rpx; border-bottom: 1rpx solid var(--divider-color); }
.cal-label { font-size: 26rpx; color: var(--text-secondary); }
.cal-value {
  min-width: 180rpx; text-align: right;
  font-size: 26rpx; color: var(--text-primary);
  background: var(--bg-gray); padding: 10rpx 18rpx; border-radius: 10rpx;
}
.cal-form__acts { display: flex; gap: 16rpx; margin-top: 26rpx; }
.cal-cancel, .cal-save {
  flex: 1; height: 88rpx; line-height: 88rpx; text-align: center;
  border-radius: var(--radius-btn, 16rpx); font-size: 30rpx; font-weight: 600;
}
.cal-cancel { background: var(--bg-gray); color: var(--text-secondary); }
.cal-save { background: var(--brand-primary); color: #fff; }
.cal-save--busy { opacity: .6; }

/* 黑白橙 */
.cal--brutal {
  .cal-card, .cal-event { border-radius: 0; border: var(--border-w, 2px) solid var(--border-color); box-shadow: var(--shadow-hard, 4px 4px 0 #111); }
  .cal-day--on { border-radius: 0; }
  .cal-form { border-radius: 0; border-top: var(--border-w, 2px) solid var(--border-color); }
  .cal-cancel, .cal-save, .cal-value, .cal-input, .cal-textarea { border-radius: 0; }
  .cal-event__tag { border-radius: 0; }
}
</style>
