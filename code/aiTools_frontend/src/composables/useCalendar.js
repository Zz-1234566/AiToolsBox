import { computed, ref } from 'vue'
import { scheduleListApi, scheduleDeleteApi } from '@/api/schedule'

const pad = (n) => String(n).padStart(2, '0')

export function dateKey(d) {
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

function startOfDay(d) {
  return new Date(d.getFullYear(), d.getMonth(), d.getDate(), 0, 0, 0)
}

export function useCalendar() {
  const cursor = ref(new Date())
  const selected = ref(dateKey(new Date()))
  const items = ref([])
  const loading = ref(false)

  const monthLabel = computed(() => `${cursor.value.getFullYear()} 年 ${cursor.value.getMonth() + 1} 月`)

  /** 6×7 网格，周一开头 */
  const days = computed(() => {
    const first = new Date(cursor.value.getFullYear(), cursor.value.getMonth(), 1)
    const offset = (first.getDay() + 6) % 7 // 周一=0
    const start = new Date(first)
    start.setDate(first.getDate() - offset)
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

  const selectedItems = computed(() =>
    items.value.filter((it) => it.startTime && String(it.startTime).slice(0, 10) === selected.value)
  )

  const load = async () => {
    loading.value = true
    try {
      const from = new Date(cursor.value.getFullYear(), cursor.value.getMonth(), 1, 0, 0, 0)
      const to = new Date(cursor.value.getFullYear(), cursor.value.getMonth() + 1, 0, 23, 59, 59)
      const res = await scheduleListApi(toLocalIso(from), toLocalIso(to))
      items.value = (res && res.data) || []
    } catch (e) {
      items.value = []
    } finally {
      loading.value = false
    }
  }

  const select = (day) => {
    selected.value = day.key
  }

  const prevMonth = async () => {
    cursor.value = new Date(cursor.value.getFullYear(), cursor.value.getMonth() - 1, 1)
    await load()
  }

  const nextMonth = async () => {
    cursor.value = new Date(cursor.value.getFullYear(), cursor.value.getMonth() + 1, 1)
    await load()
  }

  const remove = async (id) => {
    await scheduleDeleteApi(id)
    await load()
  }

  return { cursor, selected, items, loading, monthLabel, days, selectedItems, load, select, prevMonth, nextMonth, remove }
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
