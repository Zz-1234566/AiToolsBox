import { ref } from 'vue'
import {
  notificationListApi,
  notificationUnreadCountApi,
  notificationReadApi,
  notificationReadAllApi,
  notificationDeleteApi
} from '@/api/notification'
import { goThemedPage } from '@/utils/themedPages'

const PAGE_SIZE = 20

export function useNotifications() {
  const list = ref([])
  const loading = ref(false)
  const finished = ref(false)
  const unread = ref(0)
  const unreadOnly = ref(false)

  const load = async (reset = true) => {
    if (loading.value) return
    loading.value = true
    if (reset) {
      list.value = []
      finished.value = false
    }
    try {
      const res = await notificationListApi(PAGE_SIZE, reset ? 0 : list.value.length, unreadOnly.value)
      const rows = (res && res.data) || []
      list.value = reset ? rows : list.value.concat(rows)
      finished.value = rows.length < PAGE_SIZE
    } catch (e) {
      finished.value = true
    } finally {
      loading.value = false
    }
  }

  const refreshUnread = async () => {
    try {
      const res = await notificationUnreadCountApi()
      unread.value = Number((res && res.data && res.data.count) || 0)
    } catch (e) {
      unread.value = 0
    }
  }

  const markRead = async (item) => {
    if (!item || item.read) return
    item.read = true
    if (unread.value > 0) unread.value -= 1
    try {
      await notificationReadApi(item.id)
    } catch (e) { /* 下一次刷新会纠正 */ }
  }

  const readAll = async () => {
    try {
      await notificationReadAllApi()
      list.value.forEach((it) => { it.read = true })
      unread.value = 0
    } catch (e) { /* request.js 已提示 */ }
  }

  const remove = async (item) => {
    try {
      await notificationDeleteApi(item.id)
      list.value = list.value.filter((it) => it.id !== item.id)
      if (!item.read) refreshUnread()
    } catch (e) { /* request.js 已提示 */ }
  }

  const open = async (item) => {
    await markRead(item)
    if (item.linkType === 'schedule') {
      goThemedPage('calendar')
    } else if (item.linkType === 'history' && item.linkId) {
      uni.navigateTo({ url: `/pages/history-detail?id=${item.linkId}` })
    } else if (item.linkType === 'agent') {
      uni.navigateTo({ url: '/pages/agent-history' })
    } else if (item.linkType === 'workflow') {
      const url = item.linkId
        ? `/pages/workflow-run?mode=detail&runId=${encodeURIComponent(item.linkId)}`
        : '/pages/workflow'
      uni.navigateTo({ url })
    } else if (item.linkType === 'batch') {
      uni.navigateTo({ url: '/pages/history' })
    }
  }

  return { list, loading, finished, unread, unreadOnly, load, refreshUnread, markRead, readAll, remove, open }
}

export function formatNotifyTime(value) {
  if (!value) return ''
  const s = String(value).replace('T', ' ')
  return s.length >= 16 ? s.slice(0, 16) : s
}
