import { computed, ref } from 'vue'
import { scheduleListApi, scheduleDeleteApi } from '@/api/schedule'

const pad = (n) => String(n).padStart(2, '0')

export function dateKey(d) {
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

function startOfDay(d) {
  return new Date(d.getFullYear(), d.getMonth(), d.getDate(), 0, 0, 0)
}

/** 6×7 网格的周一格子起点 */
function gridStart(base) {
  const first = new Date(base.getFullYear(), base.getMonth(), 1)
  const offset = (first.getDay() + 6) % 7 // 周一=0
  return new Date(first.getFullYear(), first.getMonth(), first.getDate() - offset)
}

function defaultSelected(base) {
  const today = new Date()
  if (today.getFullYear() === base.getFullYear() && today.getMonth() === base.getMonth()) {
    return dateKey(today)
  }
  return dateKey(new Date(base.getFullYear(), base.getMonth(), 1))
}

export function useCalendar() {
  const cursor = ref(new Date())
  const selected = ref(dateKey(new Date()))
  const items = ref([])
  const loading = ref(false)

  const monthLabel = computed(() => `${cursor.value.getFullYear()} 年 ${cursor.value.getMonth() + 1} 月`)
  let loadSeq = 0

  /** 6×7 网格，周一开头 */
  const days = computed(() => {
    const start = gridStart(cursor.value)
    const today = dateKey(new Date())
    return Array.from({ length: 42 }, (_, i) => {
      const d = new Date(start.getFullYear(), start.getMonth(), start.getDate() + i)
      const key = dateKey(d)
      return {
        key,
        day: d.getDate(),
        inMonth: d.getMonth() === cursor.value.getMonth(),
        isToday: key === today
      }
    })
  })

  const selectedItems = computed(() => {
    const day = selected.value
    return items.value.filter((it) => {
      if (!it.startTime) return false
      const start = String(it.startTime).slice(0, 10)
      const end = it.endTime ? String(it.endTime).slice(0, 10) : start
      return day >= start && day <= end
    })
  })

  const load = async () => {
    const seq = ++loadSeq
    loading.value = true
    try {
      // 一次性取满 42 格（含邻月灰格），否则点灰格会显示成“当天没有日程”。
      const from = gridStart(cursor.value)
      const to = new Date(from.getFullYear(), from.getMonth(), from.getDate() + 41, 23, 59, 59)
      const res = await scheduleListApi(toLocalIso(from), toLocalIso(to))
      if (seq !== loadSeq) return
      items.value = (res && res.data) || []
    } catch (e) {
      if (seq === loadSeq) items.value = []
    } finally {
      if (seq === loadSeq) loading.value = false
    }
  }

  const select = (day) => {
    selected.value = day.key
  }

  const moveMonth = async (delta) => {
    cursor.value = new Date(cursor.value.getFullYear(), cursor.value.getMonth() + delta, 1)
    // 切月后 selected 必须落到新月份，否则“新建/编辑”会继续用上个月选中的日期。
    selected.value = defaultSelected(cursor.value)
    await load()
  }

  const prevMonth = () => moveMonth(-1)

  const nextMonth = () => moveMonth(1)

  /** 保存后把视图与选中日期移到目标月份/日期 */
  const focusDate = (date) => {
    if (!date) return
    selected.value = dateKey(date)
    cursor.value = new Date(date.getFullYear(), date.getMonth(), 1)
  }

  const remove = async (id) => {
    await scheduleDeleteApi(id)
    await load()
  }

  return { cursor, selected, items, loading, monthLabel, days, selectedItems, load, select, prevMonth, nextMonth, focusDate, remove }
}

/** Date → 本地 ISO（不带时区后缀），后端 LocalDateTime 可直接解析 */
export function toLocalIso(d) {
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}:00`
}

export function parseLocal(value) {
  if (!value) return null
  const d = new Date(String(value).replace(' ', 'T'))
  return Number.isNaN(d.getTime()) ? null : d
}

export function formatTime(value) {
  const d = parseLocal(value)
  return d ? `${pad(d.getHours())}:${pad(d.getMinutes())}` : ''
}

export function formatDay(value) {
  const d = parseLocal(value)
  return d ? `${d.getMonth() + 1}/${d.getDate()}` : ''
}

export function minutesOf(value) {
  const d = parseLocal(value)
  return d ? d.getHours() * 60 + d.getMinutes() : 0
}

export { startOfDay }
