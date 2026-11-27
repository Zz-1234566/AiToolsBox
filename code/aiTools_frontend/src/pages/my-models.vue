<template>
  <view class="page page--no-tabbar">
    <!-- 顶部导航：复用 my.vue / favorites.vue 的 topbar 风格 -->
    <view class="topbar">
      <view class="topbar__back" hover-class="topbar__back--hover" @click="goBack">
        <WfIcon name="back" :size="36" />
      </view>
      <text class="topbar__title">我的 AI 模型</text>
    </view>

    <scroll-view scroll-y class="content" :style="{ '--kb': keyboardHeight + 'px' }">
      <!-- 顶部说明：复用 redesign-card -->
      <view class="redesign-card notice">
        <text class="notice__title">BYOK（Bring Your Own Key）</text>
        <text class="notice__desc">你添加的 Key 仅你自己可见，后端 AES-256-GCM 加密落库。列表只展示前 4 位 prefix，不会泄露完整 Key。</text>
      </view>

      <!-- 列表 -->
      <view class="section-title">
        <text>已添加（{{ models.length }}）</text>
        <text class="section-title__action" @click="loadList">刷新</text>
      </view>
      <view v-if="loading" class="redesign-empty"><text>加载中…</text></view>
      <view v-else-if="models.length === 0" class="redesign-empty">
        <view class="redesign-empty__icon"><svg viewBox="0 0 24 24" style="width:80rpx;height:80rpx;fill:none;stroke:var(--text-tertiary);stroke-width:1.5;stroke-linecap:round;stroke-linejoin:round"><rect x="4" y="4" width="16" height="16" rx="3"/><path d="M9 9h6v6H9z"/><path d="M12 2v2M12 20v2M2 12h2M20 12h2"/></svg></view>
        <text class="redesign-empty__text">还没有添加任何模型，填写下方表单加一个</text>
      </view>
      <view v-else class="me-list">
        <view v-for="m in models" :key="m.id" class="model-row">
          <view class="tool-avatar" :class="'tool-avatar--' + avatarType(m.capability)">
            <svg class="ta-svg" viewBox="0 0 24 24"><path d="M14 3H7a2 2 0 00-2 2v14a2 2 0 002 2h10a2 2 0 002-2V8l-5-5z" fill="none" stroke="#F5671D" stroke-width="1.8" stroke-linejoin="round"/><path d="M14 3v5h5" fill="none" stroke="#fff" stroke-width="1.8" stroke-linejoin="round"/></svg>
          </view>
          <view class="model-row__body">
            <view class="model-row__head">
              <text class="model-row__name">{{ m.nickname || m.modelCode }}</text>
              <text v-if="m.isDefault === 1" class="redesign-tag model-row__default">默认</text>
            </view>
            <text class="model-row__meta">
              {{ m.modelCode }} · {{ capLabel(m.capability) }}
              <text v-if="m.apiKeyPrefix" class="model-row__prefix"> · {{ m.apiKeyPrefix }}…</text>
            </text>
          </view>
          <view class="model-row__actions">
            <view v-if="m.isDefault !== 1" class="btn-xs" @click="onSetDefault(m)">设为默认</view>
            <view class="btn-xs btn-xs--danger" @click="onDelete(m)">删除</view>
          </view>
        </view>
      </view>

      <!-- 添加表单：复用 redesign-card + me-item 输入行 -->
      <view class="section-title"><text>添加新模型</text></view>
      <view class="redesign-card form-card">
        <view class="form-row">
          <text class="form-row__label">模型编码 *</text>
          <input class="form-row__input" v-model="form.modelCode" placeholder="如 glm-4-flash / deepseek-chat"
                 :cursor-spacing="24" />
        </view>
        <view class="form-row">
          <text class="form-row__label">API Key *</text>
          <input class="form-row__input" v-model="form.apiKey" password placeholder="只在这里输入，仅写入本次保存"
                 :cursor-spacing="24" />
        </view>
        <view class="form-row">
          <text class="form-row__label">能力 *</text>
          <view class="form-row__picker" @click="capPickerVisible = true">
            <text>{{ capLabel(form.capability) || '请选择' }}</text>
            <WfIcon name="chevron-down" :size="28" />
          </view>
          <AppPicker
            :visible="capPickerVisible"
            title="能力"
            :options="capOptions"
            :model-value="form.capability"
            @close="capPickerVisible = false"
            @select="onCapPick"
          />
        </view>
        <view class="form-row">
          <text class="form-row__label">别名</text>
          <input class="form-row__input" v-model="form.nickname" placeholder="如 我的 GLM / 公司 DeepSeek"
                 :cursor-spacing="24" />
        </view>
        <view class="form-row">
          <text class="form-row__label">API URL（可选）</text>
          <input class="form-row__input" v-model="form.apiUrl" placeholder="留空走系统默认"
                 :cursor-spacing="24" />
        </view>
        <view class="form-row form-row--inline">
          <text class="form-row__label">设为默认</text>
          <switch :checked="form.isDefault === 1" @change="(e) => form.isDefault = e.detail.value ? 1 : 0" />
        </view>
        <button class="btn-solid" :disabled="saving" @click="onSave">{{ saving ? '保存中…' : '保存' }}</button>
      </view>

      <view class="safe-area-bottom"></view>
    </scroll-view>
  </view>
</template>

<script setup>
import AppPicker from '@/components/AppPicker.vue'
import { ref, reactive, onMounted } from 'vue'
import { showModal } from '@/utils/dialog'
import WfIcon from '@/components/WfIcon.vue'
import {
  listUserAiModels,
  saveUserAiModel,
  deleteUserAiModel,
  setDefaultUserAiModel,
} from '@/api/aiModel.js'
import { safeBack } from '@/utils/pageTransition'
import { useKeyboardHeight } from '@/utils/keyboardHeight'

const models = ref([])
const loading = ref(false)
const saving = ref(false)

/**
 * 键盘高度（App 端）。
 * iOS webview 不因键盘弹起而 resize，键盘会盖住页面底部 →
 * 「保存」按钮（在输入框下方）被挡住。
 * 这里量出键盘高度，给滚动内容加同等底部内边距，
 * 凭空多出一段可滚动空间，用户就能把「保存」按钮滚到键盘上方。
 */
const { keyboardHeight } = useKeyboardHeight()
const capPickerVisible = ref(false)

const capOptions = [
  { value: 'text',   label: '文本生成' },
  { value: 'vision', label: '视觉理解' },
  { value: 'asr',    label: '语音转写' },
  { value: 'ocr',    label: 'OCR' },
]

const form = reactive({
  modelCode: '',
  apiKey: '',
  capability: 'text',
  nickname: '',
  apiUrl: '',
  isDefault: 0,
})

const onCapPick = (v) => { form.capability = v }
const capLabel = (v) => capOptions.find((c) => c.value === v)?.label || v || ''
// 复用 redesign.scss 的 tool-avatar 渐变色（text/doc/audio/image/ocr/code）
const avatarType = (cap) => ({ text: 'text', vision: 'image', asr: 'audio', ocr: 'doc' }[cap] || 'code')
const avatarEmoji = (cap) => ({ text: '📝', vision: '🖼️', asr: '🎤', ocr: '📄' }[cap] || '🧠')


/**
 * 返回：用项目的 safeBack。
 * H5 端 navigateBack 走 history.back()，页面栈为空时（刷新本页 / 热更新重载后）
 * 既不报错也不触发 fail，点返回会完全没反应；safeBack 主动判断栈深度并 reLaunch 兜底。
 */
const goBack = () => {
  safeBack('/pages/my')
}

const loadList = async () => {
  loading.value = true
  try {
    const res = await listUserAiModels()
    const list = (res && res.data) || res || []
    models.value = Array.isArray(list) ? list : []
  } catch (e) {
    models.value = []
    uni.showToast({ title: '加载失败', icon: 'none' })
  } finally {
    loading.value = false
  }
}

const onSave = async () => {
  if (!form.modelCode || !form.apiKey || !form.capability) {
    uni.showToast({ title: '请填写必填项', icon: 'none' }); return
  }
  saving.value = true
  try {
    await saveUserAiModel({
      modelCode: form.modelCode.trim(),
      apiKey: form.apiKey,
      apiUrl: form.apiUrl || undefined,
      apiModel: form.modelCode.trim(),
      nickname: form.nickname || undefined,
      capability: form.capability,
      isDefault: form.isDefault,
    })
    uni.showToast({ title: '保存成功', icon: 'success' })
    form.apiKey = ''
    await loadList()
  } catch (e) {
    uni.showToast({ title: e.message || '保存失败', icon: 'none' })
  } finally {
    saving.value = false
  }
}

const onDelete = async (m) => {
  const ok = await new Promise((resolve) => {
    showModal({ title: '确认删除', content: `删除「${m.nickname || m.modelCode}」？`, success: (r) => resolve(r.confirm) })
  })
  if (!ok) return
  try {
    await deleteUserAiModel(m.id)
    uni.showToast({ title: '已删除', icon: 'success' })
    await loadList()
  } catch (e) {
    uni.showToast({ title: '删除失败', icon: 'none' })
  }
}

const onSetDefault = async (m) => {
  try {
    await setDefaultUserAiModel(m.id)
    uni.showToast({ title: '已设为默认', icon: 'success' })
    await loadList()
  } catch (e) {
    uni.showToast({ title: '设置失败', icon: 'none' })
  }
}

onMounted(loadList)
</script>

<style lang="scss" scoped>
@import '@/styles/buttons.scss';

.page {
  /* 必须是 height 而非 min-height —— 见 search.vue 同名处的说明：
     min-height 时 scroll-view 拿不到确定高度 → 不产生内部滚动。 */
  height: 100vh;
  background: var(--bg-page);
  padding-bottom: 0;
  display: flex;
  flex-direction: column;
}

.topbar {
  /* App 端自绘导航栏需避开状态栏/刘海（uni 注入 --status-bar-height，H5 端为 0）
     ⚠️ 必须用四值简写：`padding: 0 24rpx` 这类简写会重置 padding-top，
        把状态栏避让覆盖成 0（此行原本与 padding-top 同行，最隐蔽）。 */
  padding: var(--status-bar-height, 0px) 24rpx 0;
  display: flex; align-items: center; height: 88rpx; background: var(--bg-card);
  border-bottom: 1rpx solid var(--border-color);
  &__back { width: 60rpx; height: 60rpx; @include btn-base; color: var(--text-primary); }
  &__title { flex: 1; text-align: center; font-size: 32rpx; font-weight: 600; color: var(--text-primary); }
}
.content {
  flex: 1;
  /* flex 子项 min-height 归零，否则 scroll-view 长高而不滚动 */
  min-height: 0;
  /* App 端键盘高度（px）：iOS webview 不因键盘 resize，键盘盖住页面底部 →
     「保存」按钮被挡。这里加同等底部内边距，多出一段可滚动空间，
     用户可把按钮滚到键盘上方。H5/小程序该变量为 0，行为不变。 */
  /* 底部再叠加 env(safe-area-inset-bottom)：iOS Home 指示条高 34px，
     而 60rpx(=30px) 不足以避开它 → 「保存」按钮会被压住。
     范式同 tool-common.vue / PromptPickerDrawer.vue。 */
  padding-bottom: calc(60rpx + env(safe-area-inset-bottom, 0px) + var(--kb, 0px));
}

// 复用 redesign-card（背景白 + 圆角 24rpx + 轻阴影）—— 不 import，全局类在 scoped 不生效
.redesign-card {
  background: var(--bg-card);
  border-radius: 24rpx;
  padding: 32rpx;
  box-shadow: 0 2rpx 4rpx rgba(0, 0, 0, 0.04);
}
.redesign-tag {
  display: inline-flex; align-items: center; height: 44rpx;
  padding: 0 16rpx; border-radius: 8rpx;
  background: var(--bg-page); color: var(--text-secondary); font-size: 24rpx;
}
.redesign-empty {
  display: flex; flex-direction: column; align-items: center; padding: 64rpx 32rpx;
  &__icon {
    width: 192rpx; height: 192rpx; border-radius: 24rpx;
    background: var(--brand-primary-light);
    display: flex; align-items: center; justify-content: center;
    margin-bottom: 32rpx;
  }
  &__emoji { font-size: 88rpx; }
  &__text { font-size: 28rpx; color: var(--text-tertiary); }
}
// 复用 tool-avatar 结构，但模型卡统一浅橙底 + 橙线稿（去掉绿色系）
.tool-avatar {
  background: #FFF1EA !important;
  width: 88rpx; height: 88rpx; border-radius: 24rpx;
  display: flex; align-items: center; justify-content: center; flex-shrink: 0;
  &--text  { background: var(--gradient-text); }
  &--doc   { background: linear-gradient(135deg, #E9BFA9 0%, var(--brand-primary) 100%); }
  &--audio { background: var(--gradient-audio); }
  &--image { background: linear-gradient(135deg, #E8D3D9 0%, var(--brand-secondary) 100%); }
}
/* 模型卡统一浅橙底 + 橙线稿，避免出现绿色/紫色块 */
.tool-avatar--text,
.tool-avatar--doc,
.tool-avatar--audio,
.tool-avatar--image,
.tool-avatar--code { background: #FFF1EA !important; }
.tool-avatar .ta-svg path { stroke: #F5671D; }
.ta-emoji { font-size: 40rpx; line-height: 1; }

.notice {
  margin: 24rpx 32rpx 0;
  &__title { display: block; font-size: 28rpx; color: var(--brand-primary-pressed); font-weight: 600; margin-bottom: 8rpx; }
  &__desc { font-size: 24rpx; color: var(--text-secondary); line-height: 1.5; }
}

.section-title {
  display: flex; justify-content: space-between; align-items: center;
  padding: 32rpx 32rpx 8rpx; font-size: 24rpx; color: var(--text-secondary); font-weight: 600;
  &__action { font-size: 24rpx; color: var(--brand-primary); }
}

.me-list {
  margin: 0 32rpx;
  background: var(--bg-card);
  border-radius: 24rpx;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.06);
  overflow: hidden;
}
.model-row {
  display: flex; align-items: center; gap: 24rpx;
  padding: 24rpx 32rpx;
  border-bottom: 1rpx solid var(--border-color);
  &:last-child { border-bottom: 0; }
  &__body { flex: 1; min-width: 0; }
  &__head { display: flex; align-items: center; gap: 12rpx; }
  &__name { font-size: 30rpx; font-weight: 600; color: var(--text-primary); }
  &__default { flex-shrink: 0; }
  &__meta { display: block; margin-top: 6rpx; font-size: 22rpx; color: var(--text-secondary); }
  &__prefix { font-family: monospace; color: var(--text-tertiary); }
  &__actions { display: flex; gap: 12rpx; flex-shrink: 0; }
}

// 复用 buttons.scss 的 btn-xs（次按钮），并扩展一个红色变体
.btn-xs {
  @include btn(xs, secondary);
  &--danger {
    @include btn-base;
    height: 52rpx; padding: 0 20rpx; font-size: 23rpx; font-weight: 600;
    border-radius: 8rpx; line-height: 1;
    background: var(--color-danger-bg); color: var(--color-danger); border: 1rpx solid #FECACA;
    &:active { background: var(--color-danger-bg); }
  }
}
// 复用 redesign 的主按钮（圆形主色）
.btn-solid {
  height: 96rpx; border-radius: 9999rpx; background: var(--brand-primary); color: #fff;
  font-size: 32rpx; font-weight: 600;
  display: flex; align-items: center; justify-content: center; width: 100%;
  border: 0;
  &:active { background: var(--brand-primary-pressed); }
}

.form-card { margin: 0 32rpx 24rpx; }
.form-row {
  margin-bottom: 24rpx;
  &__label { display: block; font-size: 24rpx; color: var(--text-secondary); margin-bottom: 8rpx; }
  &__input {
    width: 100%; box-sizing: border-box; height: 80rpx; padding: 0 24rpx;
    background: var(--bg-page); border: 1rpx solid var(--border-color); border-radius: 12rpx;
    font-size: 28rpx; color: var(--text-primary);
  }
  &__picker {
    height: 80rpx; padding: 0 24rpx; background: var(--bg-page); border: 1rpx solid var(--border-color); border-radius: 12rpx;
    display: flex; justify-content: space-between; align-items: center;
    font-size: 28rpx; color: var(--text-primary);
  }
  &--inline { display: flex; align-items: center; justify-content: space-between; }
}
.safe-area-bottom { height: 60rpx; }

/* ===== v6 统一：24px 左对齐标题 ===== */
.topbar {
  background: var(--bg-page) !important;
  border-bottom: none !important;
  justify-content: flex-start !important;
  padding-left: 32rpx !important;
  padding-right: 32rpx !important;
}
.topbar__title {
  position: static !important;
  left: auto !important;
  right: auto !important;
  transform: none !important;
  flex: 1 !important;
  min-width: 0 !important;
  text-align: left !important;
  font-size: 48rpx !important;
  font-weight: 700 !important;
  letter-spacing: -1rpx !important;
  color: var(--text-primary) !important;
  margin: 0 !important;
}
</style>
