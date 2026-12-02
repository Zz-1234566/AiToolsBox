<template>
  <view class="page-container">
    <!-- 左上角返回（App 端返回手势的唯一视觉提示；范式同 register.vue） -->
    <view class="auth-back" @click="goBack">
      <text class="auth-back__icon">‹</text>
    </view>
    <view class="forget-card animate-fade-in-up">
      <!-- 标题 -->
      <!-- 品牌 LOGO -->
      <image class="auth-logo-img" :class="{ 'auth-logo-img--dark': isDarkMode }" src="/static/ref/logo.png" mode="widthFix" />
    <brand-logo class="auth-logo-brutal" size="112rpx" />
      <view class="title-section">
        <text class="title">智汇工具箱</text>
        <text class="subtitle">找回账号</text>
      </view>

      <!-- 输入邮箱查询 -->
      <view class="form-section" v-if="!result">
        <view class="input-group" :class="{ shake: shakeField === 'email' }">
          <text class="input-label">邮箱</text>
          <view class="code-row">
            <input
              class="input-field code-input"
              type="text"
              v-model="email"
              maxlength="64"
              placeholder="请输入注册时使用的邮箱"
              placeholder-class="placeholder"
            />
            <button
              class="code-btn"
              :disabled="countdown > 0 || sendingCode"
              @click="handleSendCode"
            >
              {{ countdown > 0 ? `重新发送(${countdown}s)` : '发送验证码' }}
            </button>
          </view>
        </view>
        <view class="input-group" :class="{ shake: shakeField === 'code' }">
          <text class="input-label">邮箱验证码</text>
          <input
            class="input-field"
            type="text"
            v-model="code"
            maxlength="6"
            placeholder="请输入邮箱收到的验证码"
            placeholder-class="placeholder"
          />
        </view>
        <button class="btn-primary press-scale" @click="handleFind" :disabled="loading">
          {{ loading ? '查询中...' : '查 询' }}
        </button>
      </view>

      <!-- 查询结果 -->
      <view class="result-section animate-fade-in-up" v-else>
        <text class="result-label">你的账号是</text>
        <text class="result-account">{{ result.account }}</text>
        <text class="result-username">用户名：{{ result.username }}</text>
        <text class="result-hint">请牢记账号，登录时需要使用</text>
        <button class="btn-primary press-scale" @click="goToLogin">去登录</button>
      </view>

      <!-- 底部链接 -->
      <view class="footer-link">
        <text class="link-text">已想起账号？</text>
        <text class="link-action" @click="goBack">返回登录</text>
      </view>
    </view>
  </view>
</template>

<script setup>
import { STORAGE_KEYS } from '@/utils/auth'
import BrandLogo from '@/components/BrandLogo.vue'
import { ref, nextTick, onUnmounted } from 'vue'
import { findAccountApi, sendCodeApi } from '@/api/user'
import { safeBack } from '@/utils/pageTransition'
import { isDarkMode } from '@/utils/theme'

const email = ref('')
const code = ref('')
const loading = ref(false)
const sendingCode = ref(false)
const countdown = ref(0)
let countdownTimer = null

onUnmounted(() => {
  if (countdownTimer) clearInterval(countdownTimer)
})
const shakeField = ref('')
const result = ref(null)

// 表单校验失败：给对应输入框加 shake class，0.4s 后移除
const triggerShake = (field) => {
  shakeField.value = ''
  nextTick(() => {
    shakeField.value = field
  })
  setTimeout(() => {
    shakeField.value = ''
  }, 400)
}

const handleSendCode = async () => {
  if (!email.value) {
    triggerShake('email')
    uni.showToast({ title: '请输入邮箱', icon: 'none' })
    return
  }
  const emailRegex = /^[\w.%+-]+@[\w.-]+\.[A-Za-z]{2,}$/
  if (!emailRegex.test(email.value)) {
    triggerShake('email')
    uni.showToast({ title: '邮箱格式不正确', icon: 'none' })
    return
  }
  sendingCode.value = true
  try {
    await sendCodeApi({ email: email.value.trim(), type: 'find-account' })
    uni.showToast({ title: '验证码已发送', icon: 'success' })
    countdown.value = 60
    if (countdownTimer) clearInterval(countdownTimer)
    countdownTimer = setInterval(() => {
      countdown.value -= 1
      if (countdown.value <= 0) {
        clearInterval(countdownTimer)
        countdownTimer = null
      }
    }, 1000)
  } catch (e) {
    // request.js 已统一提示
  } finally {
    sendingCode.value = false
  }
}

const handleFind = async () => {
  if (!email.value) {
    triggerShake('email')
    uni.showToast({ title: '请输入邮箱', icon: 'none' })
    return
  }
  const emailRegex = /^[\w.%+-]+@[\w.-]+\.[A-Za-z]{2,}$/
  if (!emailRegex.test(email.value)) {
    triggerShake('email')
    uni.showToast({ title: '邮箱格式不正确', icon: 'none' })
    return
  }
  if (!code.value) {
    triggerShake('code')
    uni.showToast({ title: '请输入邮箱验证码', icon: 'none' })
    return
  }

  loading.value = true
  try {
    const res = await findAccountApi(email.value.trim(), code.value.trim())
    result.value = res.data
  } catch (e) {
    // request.js 已经统一弹出错误提示，页面无需重复提示
  } finally {
    loading.value = false
  }
}

const goToLogin = () => {
  // 回填账号：登录页 onShow 会读取 pendingAccount
  if (result.value) {
    uni.setStorageSync(STORAGE_KEYS.PENDING_ACCOUNT, result.value.account)
  }
  goBack()
}

/**
 * 返回登录页：用项目统一的 safeBack，而不是手写栈判断。
 * H5 端 navigateBack 走 history.back()，栈空时（刷新本页）既不报错也不触发
 * fail，手写判断容易漏；safeBack 内部已处理（栈底 → reLaunch）。
 */
const goBack = () => {
  safeBack('/pages/login')
}
</script>

<style lang="scss" scoped>
.auth-back {
  padding: 24rpx 0 8rpx;
  /* 触控热区 ≥ 44px（88rpx） */
  width: 88rpx;
  height: 88rpx;
  display: flex;
  align-items: center;
  justify-content: flex-start;
}
.auth-back__icon {
  font-size: 56rpx;
  color: var(--text-primary);
  line-height: 1;
}

.page-container {
  min-height: 100vh;
  background-color: $bg-color;
  display: flex;
  flex-direction: column;
  /* App 端刘海屏：顶部避让状态栏（H5 端该变量为 0）。
     ⚠️ 用四值简写，避免后续 padding 简写把 padding-top 重置掉。 */
  padding: var(--status-bar-height, 0px) $spacing-lg $spacing-lg;
}

.forget-card {
  width: 100%;
  max-width: 680rpx;
  margin: auto;
  background-color: $bg-white;
  border-radius: $radius-lg;
  padding: $spacing-xl $spacing-lg;
  box-shadow: $shadow-float;
}

.title-section {
  display: flex;
  flex-direction: column;
  align-items: center;
  margin-bottom: $spacing-xl;

  .title {
    font-size: $font-size-xxl;
    font-weight: 700;
    color: $text-primary;
    margin-bottom: $spacing-sm;
  }

  .subtitle {
    font-size: $font-size-md;
    color: $text-tertiary;
  }
}

.form-section {
  margin-bottom: $spacing-lg;
}

.input-group {
  margin-bottom: $spacing-md;

  .input-label {
    font-size: $font-size-sm;
    color: $text-secondary;
    margin-bottom: $spacing-xs;
    display: block;
  }

  .input-field {
    width: 100%;
    height: 96rpx;
    padding: 0 $spacing-md;
    font-size: $font-size-md;
    color: $text-primary;
    background-color: $bg-gray;
    border-radius: $radius-md;
    border: 2rpx solid transparent;
    transition: border-color 0.2s;

    &:focus {
      border-color: $text-primary;
    }
  }
}

.placeholder {
  color: $text-tertiary;
  font-size: $font-size-md;
}

.code-row {
  display: flex;
  align-items: center;

  .code-input {
    flex: 1;
    width: auto;
  }

  .code-btn {
    flex-shrink: 0;
    height: 96rpx;
    line-height: 96rpx;
    padding: 0 $spacing-md;
    margin-left: $spacing-sm;
    font-size: $font-size-sm;
    font-weight: 600;
    color: #FFFFFF;
    background-color: var(--brand-primary);
    border-radius: $radius-md;
    border: none;
    transition: opacity 0.2s;

    &:active {
      opacity: 0.8;
    }

    &[disabled] {
      opacity: 0.5;
    }
  }
}

.btn-primary {
  width: 100%;
  height: 96rpx;
  line-height: 96rpx;
  text-align: center;
  font-size: $font-size-lg;
  font-weight: 600;
  color: #FFFFFF;
  background-color: $brand-primary;
  border-radius: 9999rpx;
  border: none;
  margin-top: $spacing-md;
  transition: opacity 0.2s, transform 0.2s cubic-bezier(0.34, 1.56, 0.64, 1);

  &:active {
    opacity: 0.8;
  }

  &[disabled] {
    opacity: 0.5;
  }
}

.result-section {
  display: flex;
  flex-direction: column;
  align-items: center;
  margin-bottom: $spacing-lg;

  .result-label {
    font-size: $font-size-sm;
    color: $text-tertiary;
    margin-bottom: $spacing-lg;
  }

  .result-account {
    font-size: $font-size-xxl;
    font-weight: 700;
    color: $text-primary;
    letter-spacing: 2rpx;
    margin-bottom: $spacing-md;
  }

  .result-username {
    font-size: $font-size-md;
    color: $text-secondary;
    margin-bottom: $spacing-sm;
  }

  .result-hint {
    font-size: $font-size-sm;
    color: $text-tertiary;
    margin-bottom: $spacing-md;
  }
}

.footer-link {
  display: flex;
  align-items: center;
  justify-content: center;

  .link-text {
    font-size: $font-size-sm;
    color: $text-tertiary;
  }

  .link-action {
    font-size: $font-size-sm;
    color: $text-primary;
    font-weight: 600;
    margin-left: 8rpx;

    &:active {
      opacity: 0.7;
    }
  }
}
.auth-logo-img {
  display: block;
  width: 180rpx;
  height: auto;
  margin: 0 auto 28rpx;
}
.auth-logo-img--dark {
  filter: brightness(0) invert(1);
}
</style>
