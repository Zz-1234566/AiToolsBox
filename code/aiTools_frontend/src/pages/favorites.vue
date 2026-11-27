<template>
  <view class="fav-page">
    <!-- 头部 -->
    <view class="fav-head">
      <text class="fav-head__title">我的收藏</text>
    </view>

    <!-- 工具 / 提示词 -->
    <view class="fav-tabs">
      <text class="fav-tab" :class="{ 'fav-tab--active': activeTab === 'tool' }" @click="switchTab('tool')">工具</text>
      <text class="fav-tab" :class="{ 'fav-tab--active': activeTab === 'prompt' }" @click="switchTab('prompt')">提示词</text>
    </view>

    <!-- 搜索 -->
    <view class="fav-search">
      <svg class="fav-search__icon" viewBox="0 0 24 24">
        <circle cx="11" cy="11" r="7" fill="none" stroke="#9A9AA4" stroke-width="1.8"/>
        <path d="M20 20l-3.5-3.5" fill="none" stroke="#9A9AA4" stroke-width="1.8" stroke-linecap="round"/>
      </svg>
      <input class="fav-search__input" v-model="keyword" placeholder="搜索收藏的工具或提示词..." placeholder-class="fav-ph" />
    </view>

    <!-- 空态 -->
    <view v-if="loading" class="redesign-empty"><text class="redesign-empty__text">加载中…</text></view>
    <view v-else-if="filtered.length === 0" class="redesign-empty">
      <view class="redesign-empty__icon">
        <svg viewBox="0 0 24 24" style="width:76rpx;height:76rpx;fill:none;stroke:var(--text-tertiary);stroke-width:1.6;stroke-linecap:round;stroke-linejoin:round"><path d="M12 3l2.9 5.9 6.5.9-4.7 4.6 1.1 6.5L12 17.8 6.2 20.9l1.1-6.5L2.6 9.8l6.5-.9L12 3z"/></svg>
      </view>
      <text class="redesign-empty__text">还没有收藏{{ activeTab === 'tool' ? '工具' : '提示词' }}</text>
    </view>

    <!-- 工具：2 列网格 -->
    <block v-else-if="activeTab === 'tool'">
      <view class="fav-section">收藏的工具 ({{ filtered.length }})</view>
      <view class="fav-grid">
        <view v-for="item in filtered" :key="item.id" class="fav-tool">
          <view class="fav-tool__top">
            <view class="tool-avatar" :class="'tool-avatar--' + iconType(item.toolCode)">
              <svg class="ta-svg" viewBox="0 0 24 24"><path d="M14 3H7a2 2 0 00-2 2v14a2 2 0 002 2h10a2 2 0 002-2V8l-5-5z" fill="none" stroke="#fff" stroke-width="1.8" stroke-linejoin="round"/><path d="M14 3v5h5" fill="none" stroke="#fff" stroke-width="1.8" stroke-linejoin="round"/></svg>
            </view>
            <text class="fav-tool__name">{{ item.toolName }}</text>
          </view>
          <text class="fav-tool__desc">{{ item.toolDesc || '暂无描述' }}</text>
          <view class="fav-tool__acts">
            <view class="fav-tool__btn" @click="openTool(item)">
              <text>去使用</text>
            </view>
            <view class="fav-tool__cancel" @click="onCancelTool(item)">
              <text>取消收藏</text>
            </view>
          </view>
        </view>
      </view>
    </block>

    <!-- 提示词：横向卡片 -->
    <block v-else>
      <view class="fav-section">收藏的提示词 ({{ filtered.length }})</view>
      <view v-for="item in filtered" :key="item.id" class="fav-prompt">
        <view class="tool-avatar" :class="'tool-avatar--' + iconType(item.belongToolCode)">
          <svg class="ta-svg" viewBox="0 0 24 24"><path d="M14 3H7a2 2 0 00-2 2v14a2 2 0 002 2h10a2 2 0 002-2V8l-5-5z" fill="none" stroke="#fff" stroke-width="1.8" stroke-linejoin="round"/><path d="M14 3v5h5" fill="none" stroke="#fff" stroke-width="1.8" stroke-linejoin="round"/></svg>
        </view>
        <view class="fav-prompt__body">
          <text class="fav-prompt__name">{{ item.promptName || '未命名' }}</text>
          <view class="fav-prompt__tags">
            <text class="redesign-tag">{{ toolNameOf(item.belongToolCode) }}</text>
            <text class="redesign-tag">{{ item.promptUse === 'format' ? '格式' : '生成内容' }}</text>
          </view>
        </view>
        <view class="fav-prompt__cancel" @click="onCancel(item)">取消收藏</view>
      </view>
    </block>

    <view class="safe-bottom"></view>
  </view>
</template>

<script setup>
import { refreshTabBarStyle } from '@/utils/theme'
import { showModal } from '@/utils/dialog'
import { ref, computed } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { favoriteListApi, favoriteRemoveApi } from '@/api/favorite'
import { requireLogin } from '@/utils/auth'
import { TOOLS, toolDetailUrl } from '@/config/tools'

const loading = ref(false)
const list = ref([])
const activeTab = ref('tool')
const keyword = ref('')

const filtered = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) return list.value
  return list.value.filter(i =>
    (i.toolName || '').toLowerCase().includes(kw) ||
    (i.promptName || '').toLowerCase().includes(kw) ||
    (i.promptText || '').toLowerCase().includes(kw)
  )
})

const toolNameOf = (code) => {
  const t = TOOLS[code]
  return t ? t.name : (code || '')
}

const iconType = (code) => {
  const c = code || ''
  if (c.includes('ocr') || c.includes('recognize')) return 'ocr'
  if (c.includes('image') || c.includes('photo') || c.includes('qr')) return 'image'
  if (c.includes('doc') || c.includes('file-reader')) return 'doc'
  return 'text'
}
const emoji = (code) => {
  const m = { ocr: '🖨', image: '🖼️', doc: '📄', text: '📝' }
  return m[iconType(code)] || '📝'
}

const fetchList = async () => {
  loading.value = true
  try {
    const res = await favoriteListApi(activeTab.value)
    list.value = res.data || []
  } catch (e) {
    list.value = []
  } finally {
    loading.value = false
  }
}

const switchTab = (t) => {
  activeTab.value = t
  fetchList()
}

onShow(() => {
  // tabBar 配色与主题同步（主题是在 settings 这个非 tabBar 页切换的）
  refreshTabBarStyle()
  if (!requireLogin()) return
  fetchList()
})

/** 去使用：跳转到该工具详情页（image-bg-remover 走专属页） */
const openTool = (item) => {
  uni.navigateTo({ url: toolDetailUrl(item.toolCode) })
}

/** 取消收藏工具 */
const onCancelTool = (item) => {
  showModal({
    title: '取消收藏',
    content: `确定取消收藏「${item.toolName || '该工具'}」吗？`,
    success: async (res) => {
      if (!res.confirm) return
      try {
        await favoriteRemoveApi('tool', item.targetId)
        list.value = list.value.filter(i => i.id !== item.id)
        uni.showToast({ title: '已取消收藏', icon: 'none' })
      } catch (e) { /* request.js 已统一提示 */ }
    }
  })
}

/** 取消收藏提示词 */
const onCancel = (item) => {
  showModal({
    title: '取消收藏',
    content: `确定取消收藏「${item.promptName || '该提示词'}」吗？`,
    success: async (res) => {
      if (!res.confirm) return
      try {
        await favoriteRemoveApi('prompt', item.targetId)
        list.value = list.value.filter(i => i.id !== item.id)
        uni.showToast({ title: '已取消收藏', icon: 'none' })
      } catch (e) {
        // request.js 已统一提示
      }
    }
  })
}
</script>

<style lang="scss" scoped>
@import '@/styles/redesign.scss';

.fav-page {
  min-height: 100vh;
  background: var(--bg-page);
  padding-bottom: 40rpx;
}

/* App 端自绘导航栏（navigationStyle: custom）：顶部避让状态栏/刘海。
   ⚠️ 用四值简写，避免后续 padding 简写把 padding-top 重置掉。 */
.fav-head { padding: calc(32rpx + var(--status-bar-height, 0px)) 32rpx 16rpx; }
.fav-head__title { font-size: 48rpx; font-weight: 700; color: var(--text-primary); }

.fav-tabs {
  display: flex;
  gap: 40rpx;
  padding: 0 32rpx;
  border-bottom: 2rpx solid var(--border-color);
}
.fav-tab { padding: 24rpx 0; font-size: 28rpx; color: var(--text-tertiary); position: relative; }
.fav-tab--active { color: var(--text-primary); font-weight: 600; }
.fav-tab--active::after {
  content: '';
  position: absolute;
  left: 0; right: 0; bottom: -2rpx;
  height: 4rpx;
  background: var(--brand-primary);
}

.fav-search {
  display: flex;
  align-items: center;
  gap: 16rpx;
  margin: 24rpx 32rpx;
  height: 80rpx;
  padding: 0 24rpx;
  background: var(--bg-gray);
  border-radius: 9999rpx;
}
.fav-search__icon { width: 30rpx; height: 30rpx; flex-shrink: 0; }
.fav-search__input { flex: 1; font-size: 26rpx; background: transparent; }
.fav-ph { color: var(--text-tertiary); }

.fav-section {
  font-size: 28rpx;
  font-weight: 600;
  color: var(--text-primary);
  padding: 8rpx 32rpx 16rpx;
}

.fav-grid {
  display: flex;
  flex-direction: column;
  gap: 24rpx;
  padding: 0 32rpx;
}
.fav-tool {
  width: 100%;
  background: var(--bg-card);
  border-radius: 24rpx;
  padding: 28rpx;
  box-shadow: 0 2rpx 4rpx rgba(0, 0, 0, 0.04);
  border: 2rpx solid var(--border-color);
  box-sizing: border-box;
}
.fav-tool__top { display: flex; gap: 20rpx; align-items: center; }
.fav-tool__name {
  flex: 1;
  font-size: 30rpx;
  font-weight: 600;
  color: var(--text-primary);
}
.fav-tool__desc {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  font-size: 24rpx;
  color: var(--text-tertiary);
  margin-top: 14rpx;
  line-height: 1.5;
}
.fav-tool__acts {
  display: flex;
  align-items: center;
  gap: 16rpx;
  margin-top: 20rpx;
}
.fav-tool__btn,
.fav-tool__cancel {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  height: 64rpx;
  border-radius: 9999rpx;
  font-size: 24rpx;
  white-space: nowrap;
}
.fav-tool__btn {
  background: var(--brand-primary-light);
  color: var(--brand-primary);
}
.fav-tool__cancel {
  background: var(--color-danger-bg);
  color: var(--color-danger);
}

.fav-prompt {
  display: flex;
  align-items: center;
  gap: 24rpx;
  background: var(--bg-card);
  border-radius: 24rpx;
  padding: 24rpx;
  margin: 0 32rpx 24rpx;
  box-shadow: 0 2rpx 4rpx rgba(0, 0, 0, 0.04);
}
.fav-prompt__body { flex: 1; min-width: 0; }
.fav-prompt__name {
  display: block;
  font-size: 28rpx;
  font-weight: 600;
  color: var(--text-primary);
}
.fav-prompt__tags { display: flex; gap: 12rpx; margin-top: 12rpx; }
.fav-prompt__cancel {
  height: 56rpx;
  padding: 0 24rpx;
  border-radius: 9999rpx;
  background: var(--bg-gray);
  color: var(--text-secondary);
  font-size: 22rpx;
  display: flex;
  align-items: center;
  flex-shrink: 0;
}

.safe-bottom { height: 40rpx; }
</style>
