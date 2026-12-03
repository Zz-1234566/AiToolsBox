<template>
  <view class="nc" :class="{ 'nc--brutal': skin === 'brutal' }">
    <PageHeader title="消息通知" subtitle="站内消息" showBack>
      <template #actions>
        <text v-if="unread > 0" class="nc-readall" @click="readAll">全部已读</text>
      </template>
    </PageHeader>

    <view class="nc-scroll">
      <view class="nc-tabs">
        <text class="nc-tab" :class="{ 'nc-tab--on': !unreadOnly }" @click="switchTab(false)">全部</text>
        <text class="nc-tab" :class="{ 'nc-tab--on': unreadOnly }" @click="switchTab(true)">未读{{ unread ? `(${unread})` : '' }}</text>
      </view>

      <view v-if="loading && !list.length" class="nc-empty"><text>加载中…</text></view>
      <view v-else-if="!list.length" class="nc-empty">
        <text class="nc-empty__title">暂无消息</text>
        <text class="nc-empty__sub">日程提醒和系统通知会出现在这里</text>
      </view>

      <view
        v-for="item in list"
        :key="item.id"
        class="nc-item"
        :class="{ 'nc-item--unread': !item.read }"
        @click="open(item)"
      >
        <view class="nc-dot" :class="{ 'nc-dot--on': !item.read }"></view>
        <view class="nc-body">
          <view class="nc-top">
            <text class="nc-title">{{ item.title }}</text>
            <text class="nc-time">{{ formatNotifyTime(item.createTime) }}</text>
          </view>
          <text v-if="item.content" class="nc-content">{{ item.content }}</text>
          <view class="nc-meta">
            <text class="nc-type">{{ typeLabel(item.type) }}</text>
            <text class="nc-del" @click.stop="confirmDelete(item)">删除</text>
          </view>
        </view>
      </view>

      <view v-if="list.length && !finished" class="nc-more" @click="load(false)">加载更多</view>
      <view class="safe-bottom"></view>
    </view>
  </view>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import PageHeader from '@/components/PageHeader.vue'
import { showModal } from '@/utils/dialog'
import { useNotifications, formatNotifyTime } from '@/composables/useNotifications'

defineProps({
  skin: { type: String, default: 'light' }
})

const { list, loading, finished, unread, unreadOnly, load, refreshUnread, readAll, remove, open } =
  useNotifications()
const ready = ref(false)

/** 页面 onShow 回到通知页时刷新；首次 onShow 早于 onMounted 时不重复请求。 */
const refresh = () => {
  if (!ready.value) return
  load(true)
  refreshUnread()
}
defineExpose({ refresh })

const TYPE_LABELS = {
  system: '系统',
  schedule_reminder: '日程提醒',
  workflow: '工作流',
  agent: '智能体',
  batch: '批量任务'
}
const typeLabel = (t) => TYPE_LABELS[t] || '通知'

const switchTab = (onlyUnread) => {
  if (unreadOnly.value === onlyUnread) return
  unreadOnly.value = onlyUnread
  load(true)
}

const confirmDelete = (item) => {
  showModal({
    title: '删除通知',
    content: '确定删除这条通知吗？',
    confirmColor: 'var(--color-danger)',
    success: (res) => {
      if (res.confirm) remove(item)
    }
  })
}

onMounted(async () => {
  await load(true)
  refreshUnread()
  ready.value = true
})
</script>

<style lang="scss" scoped>
.nc {
  min-height: 100vh;
  background: var(--bg-page);
  display: flex;
  flex-direction: column;
}
.nc-scroll { padding: 0 24rpx 40rpx; box-sizing: border-box; }
.nc-readall { font-size: 24rpx; color: var(--brand-primary); font-weight: 600; }

.nc-tabs { display: flex; gap: 16rpx; padding: 12rpx 0 20rpx; }
.nc-tab {
  padding: 10rpx 26rpx;
  border-radius: 999rpx;
  font-size: 26rpx;
  color: var(--text-secondary);
  background: var(--bg-white);
  border: 1rpx solid var(--border-color);
}
.nc-tab--on { color: #fff; background: var(--brand-primary); border-color: var(--brand-primary); }

.nc-item {
  display: flex;
  gap: 16rpx;
  padding: 24rpx 22rpx;
  margin-bottom: 18rpx;
  background: var(--bg-card);
  border-radius: var(--radius-card, 20rpx);
  box-shadow: 0 4rpx 16rpx rgba(0, 0, 0, 0.04);
  border: 1rpx solid var(--border-color);
}
.nc-item--unread { border-color: var(--brand-primary); }
.nc-dot { width: 14rpx; height: 14rpx; border-radius: 50%; margin-top: 10rpx; background: transparent; flex-shrink: 0; }
.nc-dot--on { background: var(--brand-primary); }
.nc-body { flex: 1; min-width: 0; }
.nc-top { display: flex; justify-content: space-between; gap: 16rpx; align-items: baseline; }
.nc-title { font-size: 30rpx; font-weight: 600; color: var(--text-primary); flex: 1; }
.nc-time { font-size: 22rpx; color: var(--text-tertiary); flex-shrink: 0; }
.nc-content {
  display: block;
  margin-top: 10rpx;
  font-size: 26rpx;
  color: var(--text-secondary);
  line-height: 1.5;
  word-break: break-all;
}
.nc-meta { display: flex; justify-content: space-between; margin-top: 14rpx; }
.nc-type { font-size: 22rpx; color: var(--text-tertiary); }
.nc-del { font-size: 22rpx; color: var(--color-danger); }

.nc-empty { padding: 120rpx 0; text-align: center; display: flex; flex-direction: column; gap: 12rpx; }
.nc-empty__title { font-size: 30rpx; color: var(--text-secondary); }
.nc-empty__sub { font-size: 24rpx; color: var(--text-tertiary); }
.nc-more { text-align: center; padding: 24rpx; font-size: 26rpx; color: var(--brand-primary); }

/* 黑白橙：0 圆角 + 2px 黑边 + 硬阴影 */
.nc--brutal {
  :deep(.page-header) { background: var(--bg-page); }
  .nc-tab { border-radius: 0; border-width: 2rpx; }
  .nc-item { border-radius: 0; border: var(--border-w, 2px) solid var(--border-color); box-shadow: var(--shadow-hard, 4px 4px 0 #111); }
  .nc-item--unread { border-color: var(--border-color); }
  .nc-title { font-weight: 800; }
}
</style>
