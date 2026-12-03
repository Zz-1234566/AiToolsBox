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
  let requestSeq = 0

  const load = async (reset = true) => {
    // 加载更多不能并发；reset（切 Tab/重进）可以抢占进行中的请求，避免旧响应覆盖新筛选。
    if (loading.value && !reset) return
    const seq = ++requestSeq
    const onlyUnread = unreadOnly.value
    const offset = reset ? 0 : list.value.length
    loading.value = true
    if (reset) {
      list.value = []
      finished.value = false
    }
    try {
      const res = await notificationListApi(PAGE_SIZE, offset, onlyUnread)
      if (seq !== requestSeq) return
      const rows = (res && res.data) || []
      list.value = reset ? rows : list.value.concat(rows)
      finished.value = rows.length < PAGE_SIZE
    } catch (e) {
      if (seq === requestSeq) finished.value = true
    } finally {
      if (seq === requestSeq) loading.value = false
    }
  }

  /** 本地列表被清空/删除后，让在途分页响应失效，避免旧数据被 concat 回来。 */
  const invalidateLoad = () => {
    requestSeq += 1
    loading.value = false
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
    // 未读过滤下列表长度必须等于服务端未读前缀，否则下一页 offset 会跳过剩余未读。
    if (unreadOnly.value) {
      invalidateLoad()
      list.value = list.value.filter((it) => it.id !== item.id)
    }
    try {
      await notificationReadApi(item.id)
    } catch (e) { /* 下一次刷新会纠正 */ }
  }

  const readAll = async () => {
    try {
      await notificationReadAllApi()
      invalidateLoad()
      if (unreadOnly.value) {
        list.value = []
        finished.value = true
      } else {
        list.value.forEach((it) => { it.read = true })
      }
      unread.value = 0
    } catch (e) { /* request.js 已提示 */ }
  }

  const remove = async (item) => {
    try {
      await notificationDeleteApi(item.id)
      invalidateLoad()
      list.value = list.value.filter((it) => it.id !== item.id)
      if (!item.read) refreshUnread()
    } catch (e) { /* request.js 已提示 */ }
  }

  const open = async (item) => {
    await markRead(item)
    if (item.linkType === 'schedule') {
      // 新提醒的 linkId 形如 "12@2026-12-05"；旧数据是纯数字，仍可打开日历。
      const parts = String(item.linkId || '').split('@')
      const date = parts.length > 1 ? parts[1] : ''
      goThemedPage('calendar', date ? `date=${encodeURIComponent(date)}` : '')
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
