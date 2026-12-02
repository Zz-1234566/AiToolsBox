import { currentThemeId } from '@/utils/theme'

/**
 * 两套主题各一套页面：根据当前全局主题返回对应路径。
 * 页面内不提供主题切换，主题统一在设置页切换。
 */
export function themedPage(base) {
  const skin = currentThemeId() === 'brutal' ? 'brutal' : 'light'
  return `/pages/${base}-${skin}`
}

export function goThemedPage(base, query = '') {
  const url = themedPage(base) + (query ? `?${query}` : '')
  return uni.navigateTo({ url })
}
