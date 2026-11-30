<template>
  <view class="page">
    <view class="ap-top">
      <view class="ap-top__back" @click="goBack">
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"
             stroke-linecap="round" stroke-linejoin="round"><path d="M15 18l-6-6 6-6"/></svg>
      </view>
      <view class="ap-top__text">
        <text class="ap-top__title">用户画像管理</text>
        <text class="ap-top__sub">管理用户画像，提供更精准的服务</text>
      </view>
      <view class="ap-top__act">
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"
             stroke-linecap="round" stroke-linejoin="round" style="fill:none">
          <circle cx="12" cy="12" r="8.5" style="fill:none"/><path d="M12 7.5v5l3 1.8" style="fill:none"/>
        </svg>
      </view>
    </view>

    <view class="ap-search">
      <input v-model="keyword" class="ap-search__input" placeholder="搜索账号或昵称" @confirm="load" />
      <view class="ap-search__btn" @click="load">搜索</view>
    </view>

    <scroll-view scroll-y class="ap-list">
      <view v-if="loading" class="ap-empty">加载中…</view>
      <view v-else-if="!rows.length" class="ap-empty">没有匹配的用户</view>

      <view v-for="u in rows" :key="u.userId" class="ap-card">
        <view class="ap-card__head" @click="toggle(u.userId)">
          <view class="ap-card__ava"><app-icon name="user" size="32rpx" /></view>
          <view class="ap-card__who">
            <text class="ap-card__name">{{ u.username || '未命名' }}</text>
            <text class="ap-card__acc">@{{ u.account }}</text>
            <text v-if="u.role === 'admin'" class="ap-card__badge">管理员</text>
          </view>
          <text class="ap-card__chev">{{ openId === u.userId ? '收起' : '展开' }}</text>
        </view>

        <view v-if="openId === u.userId" class="ap-card__body">
          <text class="ap-label">词条（{{ chipList(u).length }} 条）</text>
          <view v-if="chipList(u).length" class="ap-chips">
            <view v-for="c in chipList(u)" :key="c.k" class="ap-chip">
              <text class="ap-chip__k">{{ labelOf(c.k) }}</text>
              <input class="ap-chip__in" v-model="c.v" placeholder="请输入" />
              <text class="ap-chip__x" @click="removeChip(u, c.k)">×</text>
            </view>
          </view>
          <text v-else class="ap-none">暂无词条</text>

          <view class="ap-add-line" @click="drafts['_'] = drafts[u.userId] || ''">
            <input v-model="drafts[u.userId]" class="ap-add__in" placeholder="新增属性，如：语气=简洁" />
            <view class="ap-add__btn" @click="addChip(u)">+ 添加属性</view>
          </view>

          <text class="ap-label">画像摘要</text>
          <textarea v-model="texts[u.userId]" class="ap-text" placeholder="画像摘要（可留空）" />

          <view class="ap-btns">
            <view class="ap-btn ap-btn--ghost" @click="preview(u)">预览提示词</view>
            <view class="ap-btn ap-btn--primary" @click="save(u)">保存</view>
          </view>
        </view>
      </view>
    </scroll-view>
  </view>
</template>

<script setup>
import { ref, reactive } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import { showModal } from '@/utils/dialog'
import { onLoad } from '@dcloudio/uni-app'
import { listAdminProfiles, updateAdminProfile } from '@/api/admin'
import { isAdmin } from '@/utils/auth'

const goBack = () => uni.navigateBack()

const KEY_LABELS = {
  output_style: '输出风格',
  answer_length: '回答长度',
  tone: '语气',
  language: '语言',
  format: '格式偏好',
  tool_pref: '工具习惯'
}
const labelOf = (k) => KEY_LABELS[k] || k

const keyword = ref('')
const rows = ref([])
const loading = ref(false)
const openId = ref(null)
/** 每个用户的编辑态（展开时初始化，避免直接改列表数据） */
const edit = reactive({})
const drafts = reactive({})
const texts = reactive({})

const chipList = (u) => (edit[u.userId] ? edit[u.userId].list : [])

const initEdit = (u) => {
  const prefs = u.preferences && typeof u.preferences === 'object' ? u.preferences : {}
  edit[u.userId] = { list: Object.keys(prefs).map((k) => ({ k, v: String(prefs[k]) })) }
  texts[u.userId] = u.profileText || ''
}

const toggle = (userId) => {
  if (openId.value === userId) {
    openId.value = null
    return
  }
  const u = rows.value.find((x) => x.userId === userId)
  if (u && !edit[userId]) initEdit(u)
  openId.value = userId
}

const removeChip = (u, k) => {
  edit[u.userId].list = edit[u.userId].list.filter((c) => c.k !== k)
}

const addChip = (u) => {
  const raw = (drafts[u.userId] || '').trim()
  if (!raw) return
  const i = raw.indexOf('=')
  if (i <= 0) {
    uni.showToast({ title: '格式：键=值', icon: 'none' })
    return
  }
  const k = raw.slice(0, i).trim()
  const v = raw.slice(i + 1).trim()
  const list = edit[u.userId].list.filter((c) => c.k !== k)
  list.push({ k, v })
  edit[u.userId].list = list
  drafts[u.userId] = ''
}

const preview = (u) => {
  const prefs = (edit[u.userId] ? edit[u.userId].list : []).filter((c) => c.v).map((c) => labelOf(c.k) + '：' + c.v).join('；')
  showModal({ title: '画像预览', content: prefs || '暂无属性', showCancel: false })
}

const save = async (u) => {
  const prefs = {}
  for (const c of edit[u.userId].list) {
    if (c.v !== '' && c.v != null) prefs[c.k] = c.v
  }
  try {
    await updateAdminProfile(u.userId, { profileText: texts[u.userId] || '', preferences: prefs })
    u.preferences = prefs
    u.profileText = texts[u.userId] || ''
    uni.showToast({ title: '已保存', icon: 'success' })
  } catch (e) {
    uni.showToast({ title: '保存失败', icon: 'none' })
  }
}

const load = async () => {
  loading.value = true
  try {
    const res = await listAdminProfiles(keyword.value.trim())
    rows.value = res.data || []
  } catch (e) {
    rows.value = []
  } finally {
    loading.value = false
  }
}

onLoad(() => {
  if (!isAdmin()) {
    uni.showToast({ title: '仅管理员可访问', icon: 'none' })
    setTimeout(() => uni.navigateBack(), 800)
    return
  }
  load()
})
</script>

<style scoped>
.page { min-height: 100vh; background: var(--bg-page); display: flex; flex-direction: column; }
.ap-top { display: flex; align-items: center; gap: 8rpx; padding: 24rpx 24rpx 20rpx; }
.ap-top__back {
  width: 56rpx; height: 56rpx; display: flex; align-items: center; justify-content: center;
  color: var(--text-primary);
}
.ap-top__back svg { width: 40rpx; height: 40rpx; }
.ap-top__text { flex: 1; display: flex; flex-direction: column; gap: 4rpx; min-width: 0; }
.ap-top__title { font-size: 34rpx; font-weight: 700; color: var(--text-primary); }
.ap-top__sub { font-size: 22rpx; color: var(--text-tertiary); }
.ap-top__act {
  width: 56rpx; height: 56rpx; display: flex; align-items: center; justify-content: center;
  color: var(--text-secondary);
}
.ap-top__act svg { width: 40rpx; height: 40rpx; }
.ap-search { display: flex; gap: 16rpx; padding: 0 32rpx 16rpx; }
.ap-search__input { flex: 1; height: 72rpx; padding: 0 24rpx; border-radius: 16rpx; background: var(--bg-card); font-size: 26rpx; color: var(--text-primary); }
.ap-search__btn { padding: 0 28rpx; height: 72rpx; line-height: 72rpx; border-radius: 16rpx; background: var(--brand-primary); color: #fff; font-size: 26rpx; }
.ap-list { flex: 1; padding: 0 32rpx 40rpx; box-sizing: border-box; }
.ap-empty { padding: 80rpx 0; text-align: center; color: var(--text-tertiary); font-size: 26rpx; }
.ap-card { background: var(--bg-card); border-radius: 20rpx; padding: 24rpx; margin-bottom: 20rpx; }
.ap-card__head { display: flex; align-items: center; justify-content: space-between; }
.ap-card__who { display: flex; align-items: center; gap: 10rpx; }
.ap-card__name { font-size: 28rpx; color: var(--text-primary); font-weight: 600; }
.ap-card__acc { font-size: 22rpx; color: var(--text-tertiary); }
.ap-card__badge { font-size: 18rpx; padding: 2rpx 10rpx; border-radius: 8rpx; background: var(--brand-primary); color: #fff; }
.ap-card__chev { font-size: 22rpx; color: var(--brand-primary); }
.ap-card__body { margin-top: 20rpx; }
.ap-label { display: block; margin: 18rpx 0 10rpx; font-size: 22rpx; color: var(--text-secondary); }
.ap-chips { display: flex; flex-direction: column; gap: 12rpx; }
.ap-chip { display: flex; align-items: center; gap: 12rpx; background: var(--bg-gray); border-radius: 12rpx; padding: 10rpx 16rpx; }
.ap-chip__k { font-size: 22rpx; color: var(--text-secondary); width: 150rpx; }
.ap-chip__in { flex: 1; font-size: 24rpx; color: var(--text-primary); }
.ap-chip__x { font-size: 28rpx; color: var(--text-tertiary); padding: 0 8rpx; }
.ap-none { font-size: 22rpx; color: var(--text-tertiary); }
.ap-add { display: flex; gap: 12rpx; margin-top: 16rpx; }
.ap-add__in { flex: 1; height: 68rpx; padding: 0 20rpx; border-radius: 12rpx; background: var(--bg-gray); font-size: 24rpx; }
.ap-add__btn { padding: 0 24rpx; height: 68rpx; line-height: 68rpx; border-radius: 12rpx; border: 1rpx solid var(--brand-primary); color: var(--brand-primary); font-size: 24rpx; }
.ap-text { width: 100%; min-height: 140rpx; box-sizing: border-box; padding: 18rpx; border-radius: 12rpx; background: var(--bg-gray); font-size: 24rpx; color: var(--text-primary); }
.ap-save { margin-top: 24rpx; height: 80rpx; line-height: 80rpx; text-align: center; border-radius: 16rpx; background: var(--brand-primary); color: #fff; font-size: 28rpx; }

/* 属性行：属性 / 值 / 删除，与参考稿一致的层级 */
.ap-add-line { display: flex; align-items: center; gap: 12rpx; margin-top: 18rpx; }
.ap-btns { display: flex; gap: 16rpx; margin-top: 28rpx; }
.ap-btn { flex: 1; height: 84rpx; line-height: 84rpx; text-align: center; border-radius: 42rpx; font-size: 28rpx; }
.ap-btn--ghost { background: var(--bg-card); border: 1rpx solid var(--border-color); color: var(--text-secondary); }
.ap-btn--primary { background: var(--brand-primary); color: #fff; }
</style>
