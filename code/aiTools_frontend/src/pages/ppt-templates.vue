<template>
  <view class="page">
    <view class="pt-head">
      <text class="pt-title">我的 PPT 模板</text>
      <text class="pt-sub">上传 .pptx：先拆成 HTML 结构，再把结构重建为 pptx 版式。</text>
      <view class="pt-warn">
        <text class="pt-warn__t">已支持：拆解 + 重建</text>
        <text class="pt-warn__d">形状、坐标、配色、字号按原文件重建（实测封面 98%、内容页 97% 像素一致）。
          还差一步：文字块的角色标注没做，所以现在选它出稿以配色/字体为主；版式套用随后补上。</text>
      </view>
      <view class="pt-actions">
        <view class="pt-btn pt-btn--primary" @click="onImport">{{ importing ? '转换中…' : '新增模板（.pptx / .html）' }}</view>
        <view class="pt-btn" @click="load">刷新</view>
      </view>
    </view>

    <view class="pt-section">
      <text class="pt-section__t">我上传的 · {{ mine.length }}</text>
      <view v-if="!mine.length" class="pt-empty">还没有上传过模板。点上方按钮，选一个 pptx 或 html 就行。</view>
      <view v-for="t in mine" :key="t.code" class="pt-card">
        <view class="pt-card__swatch" :style="{ background: (t.colors && t.colors.bg) || '#eee' }">
          <view class="pt-swatch-bar" :style="{ background: t.colors && t.colors.ink }"></view>
          <view class="pt-swatch-bar" :style="{ background: t.colors && t.colors.blue }"></view>
          <view class="pt-swatch-bar" :style="{ background: t.colors && t.colors.yellow }"></view>
        </view>
        <view class="pt-card__body">
          <text class="pt-card__name">{{ t.name }}</text>
          <text class="pt-card__meta">{{ t.code }} · {{ t.source || '上传' }}</text>
          <text class="pt-card__fonts">{{ fontLine(t) }}</text>
        </view>
        <text class="pt-card__del" @click="onDelete(t)">删除</text>
      </view>
    </view>

    <view class="pt-section">
      <text class="pt-section__t">内置 · {{ builtin.length }} 套</text>
      <view class="pt-grid">
        <view v-for="t in builtin" :key="t.code" class="pt-mini" @click="openPreview(t)">
          <view class="pt-mini__img" :style="{ backgroundImage: 'url(' + cover(t.cover) + ')' }"></view>
          <text class="pt-mini__name">{{ t.name }}</text>
        </view>
      </view>
    </view>
  </view>
  <TemplatePreview
    :visible="previewVisible"
    :name="previewData.name"
    :images="previewData.images"
    @close="previewVisible = false"
    @use="previewVisible = false"
  />
</template>

<script setup>
import { ref } from 'vue'
import { showModal } from '@/utils/dialog'
import { onShow } from '@dcloudio/uni-app'
import { listPptStyles, listMyPptTemplates, importPptTemplate, deletePptTemplate, templateCoverUrl } from '@/api/pptTemplate'
import { pickFiles } from '@/utils/filePicker'
import TemplatePreview from '@/components/TemplatePreview.vue'

const mine = ref([])
const builtin = ref([])
const importing = ref(false)
const previewVisible = ref(false)
const previewData = ref({ name: '', images: [] })
const openPreview = (t) => {
  const src = (t.previews && t.previews.length) ? t.previews : (t.cover ? [t.cover] : [])
  previewData.value = { name: t.name || ('模板 ' + t.code), images: src.map(u => templateCoverUrl(u)) }
  previewVisible.value = true
}
const cover = (c) => templateCoverUrl(c)
const fontLine = (t) => (t.fonts ? `${t.fonts.display || ''} / ${t.fonts.display_cjk || ''}` : '')

const load = async () => {
  mine.value = await listMyPptTemplates().then(r => r.data || []).catch(() => [])
  builtin.value = await listPptStyles().then(r => r.data || []).catch(() => [])
}

const onImport = async () => {
  if (importing.value) return
  const res = await pickFiles({ count: 1, fileType: 'file', fileLabel: 'PPT 模板' })
  if (!res.ok) {
    if (res.reason !== 'cancelled') uni.showToast({ title: res.message || '选择失败', icon: 'none' })
    return
  }
  importing.value = true
  uni.showLoading({ title: '解析模板…', mask: true })
  try {
    const up = await importPptTemplate(res.files[0])
    if (!up || up.code !== 200) {
      uni.showToast({ title: (up && up.message) || '转换失败', icon: 'none' })
      return
    }
    uni.showToast({ title: '已转换：' + up.data.name, icon: 'none' })
    await load()
  } catch (e) {
    uni.showToast({ title: '转换失败', icon: 'none' })
  } finally {
    importing.value = false
    uni.hideLoading()
  }
}

const onDelete = (t) => {
  showModal({
    title: '删除模板',
    content: `删除「${t.name}」？已用它生成的稿子不受影响。`,
    success: async (r) => {
      if (!r.confirm) return
      await deletePptTemplate(t.code)
      await load()
    }
  })
}

onShow(load)
</script>

<style scoped>
.page { min-height: 100vh; background: var(--bg-page); padding: 24rpx; box-sizing: border-box; }
.pt-head { background: var(--bg-card); border-radius: 20rpx; padding: 28rpx; }
.pt-title { display: block; font-size: 36rpx; font-weight: 600; color: var(--text-primary); }
.pt-sub { display: block; margin-top: 10rpx; font-size: 26rpx; line-height: 1.6; color: var(--text-secondary); }
.pt-warn { margin-top: 18rpx; padding: 16rpx 18rpx; border-radius: 14rpx; background: rgba(232, 64, 42, .08); }
.pt-warn__t { display: block; font-size: 26rpx; font-weight: 600; color: #E8402A; }
.pt-warn__d { display: block; margin-top: 6rpx; font-size: 24rpx; line-height: 1.6; color: var(--text-secondary); }
.pt-actions { display: flex; gap: 16rpx; margin-top: 22rpx; }
.pt-btn { padding: 16rpx 26rpx; border-radius: 999rpx; font-size: 26rpx; color: var(--text-secondary);
  border: 1rpx solid var(--border-color); }
.pt-btn--primary { background: var(--brand-primary); color: #fff; border-color: transparent; }
.pt-section { margin-top: 28rpx; }
.pt-section__t { display: block; font-size: 28rpx; font-weight: 600; color: var(--text-primary); margin-bottom: 14rpx; }
.pt-empty { font-size: 24rpx; color: var(--text-secondary); padding: 20rpx 0; }
.pt-card { display: flex; align-items: center; gap: 18rpx; background: var(--bg-card); border-radius: 18rpx;
  padding: 18rpx; margin-bottom: 14rpx; }
.pt-card__swatch { width: 150rpx; height: 92rpx; border-radius: 12rpx; display: flex; flex-direction: column;
  justify-content: flex-end; gap: 6rpx; padding: 10rpx; box-sizing: border-box; }
.pt-swatch-bar { height: 8rpx; border-radius: 2rpx; }
.pt-swatch-bar:nth-child(1) { width: 62%; }
.pt-swatch-bar:nth-child(2) { width: 40%; }
.pt-swatch-bar:nth-child(3) { width: 24%; }
.pt-card__body { flex: 1; }
.pt-card__name { display: block; font-size: 28rpx; color: var(--text-primary); font-weight: 500; }
.pt-card__meta { display: block; margin-top: 4rpx; font-size: 22rpx; color: var(--text-secondary); }
.pt-card__fonts { display: block; margin-top: 2rpx; font-size: 22rpx; color: var(--text-secondary); }
.pt-card__del { font-size: 24rpx; color: #E8402A; padding: 10rpx; }
.pt-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 12rpx; }
.pt-mini { background: var(--bg-card); border-radius: 14rpx; overflow: hidden; }
.pt-mini__img { width: 100%; aspect-ratio: 16 / 9; background-size: cover; background-position: center top; }
.pt-mini__name { display: block; font-size: 20rpx; color: var(--text-secondary); padding: 8rpx; }
</style>
