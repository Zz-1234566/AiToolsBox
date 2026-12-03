/**
 * 页面主题（浅色 / 黑白橙）变量与切换。
 *
 * 【为什么不能只写 document.documentElement】
 * App 端（app-vue）是「逻辑层(jscore) / 视图层(webview)」分离架构：
 * 逻辑层**没有 document**，所以 `document.documentElement.style.setProperty()`
 * 在 App 端第一行就 return —— 主题只有 tabBar 变了，页面主体纹丝不动
 * （uni.scss 里 99 处 `var(--x, fallback)` 全部走浅色 fallback）。
 *
 * 【本文件的解法：数据驱动 + 视图层绑定】
 * CSS 自定义属性会**继承**，所以只要把变量写到页面根节点上，
 * 整棵子树都会拿到深色值。于是：
 *   - 维护一份响应式 `themeVars`（深/浅两套值）；
 *   - 需要主题的页面在**根节点**绑 `:style="themeVars"`；
 *   - 视图层（webview）收到 style 绑定后由 Vue runtime 执行
 *     `style.setProperty('--x', v)`（实测产物里就有
 *     `t.startsWith("--")?e.setProperty(t,n)` 这段），**逻辑层全程不碰 DOM**。
 *
 * H5 端仍保留 document 写入：因为页面根节点不一定都绑了 themeStyle，
 * documentElement 是全局兜底，两条路径并存不冲突（值相同）。
 */
import { reactive, computed } from 'vue'

const LEGACY_DARK_KEY = 'isDarkTheme'
const THEME_KEY = 'pageThemeId'   // 'light' | 'brutal'
export const THEMES = [
  { id: 'light', name: '浅色', desc: '默认白底，柔和圆角' },
  { id: 'brutal', name: '黑白橙', desc: '黑边硬阴影 · 新粗野风' },
]

const lightVars = {
  '--bg-color': '#F6F6FB',
  '--bg-page': '#F6F6FB',
  '--bg-white': '#FFFFFF',
  '--bg-card': '#FFFFFF',
  '--bg-gray': '#F2F2F7',
  '--bg-hover': '#F2F2F7',
  '--bg-disabled': '#E8E8EF',
  '--text-primary': '#17171A',
  '--text-secondary': '#5C5C66',
  '--text-tertiary': '#86868F',
  '--border-color': '#ECECF2',
  '--border-light': '#F2F2F7',
  '--divider-color': '#F2F2F7',
  '--brand-primary': '#F5671D',
  '--brand-primary-hover': '#E85A12',
  '--brand-primary-pressed': '#D24F0F',
  '--brand-primary-light': '#F2F2F7',
  '--brand-secondary': '#8E5A6E',
  '--accent': '#F5671D',
  '--color-primary': '#F5671D',
  // 工具图标块：实色
  '--gradient-brand': '#F5671D',
  '--gradient-doc': '#B08A3E',
  '--gradient-image': '#F5671D',
  '--gradient-dev': '#4F7A6D',
  '--gradient-audio': '#8E5A6E',
  '--gradient-video': '#9A6A4A',
  '--gradient-ocr': '#5B7391',
  '--gradient-text': '#6B7A4F',
  '--gradient-code': '#46596B',
  // 语义色：浅色版
  '--color-success': '#3F7D5A',
  '--color-success-bg': '#E8F7EF',
  '--color-danger': '#B4433A',
  '--color-danger-bg': '#FDECEA',
  '--color-danger-soft': '#FEF6F5',
  '--color-warning': '#A87A2E',
  '--color-warning-bg': '#FEF4E4',
  '--color-warning-text': '#8A5A12',
  // 与 brutalVars 保持同一组键：固定浅色页面直接打开时不会继承全局黑白橙的硬阴影/方角。
  '--radius-card': '20rpx',
  '--radius-btn': '16rpx',
  '--border-w': '1px',
  '--shadow-hard': 'none',
}


/**
 * 黑白橙（新粗野风）：白底 / 2px 黑边 / 4px 位移阴影 / 橙色强调。
 * 只作为「可切换的页面主题」存在，默认不启用，不影响现有浅色/深色。
 */
const brutalVars = {
  '--bg-color': '#F3F1EC',
  '--bg-page': '#F3F1EC',
  '--bg-white': '#FFFFFF',
  '--bg-card': '#FFFFFF',
  '--bg-gray': '#E9E6DE',
  '--bg-hover': '#E9E6DE',
  '--bg-disabled': '#DDD9D0',
  '--text-primary': '#111111',
  '--text-secondary': '#3A3A3A',
  '--text-tertiary': '#6B6B6B',
  '--border-color': '#111111',
  '--border-light': '#111111',
  '--divider-color': '#111111',
  '--brand-primary': '#F5671D',
  '--brand-primary-hover': '#E85A12',
  '--brand-primary-pressed': '#D24F0F',
  '--brand-primary-light': '#FFE9DA',
  '--brand-secondary': '#111111',
  '--accent': '#F5671D',
  '--color-primary': '#F5671D',
  '--gradient-brand': '#F5671D',
  '--gradient-doc': '#111111',
  '--gradient-image': '#F5671D',
  '--gradient-dev': '#111111',
  '--gradient-audio': '#111111',
  '--gradient-video': '#111111',
  '--gradient-ocr': '#111111',
  '--gradient-text': '#111111',
  '--gradient-code': '#111111',
  '--color-success': '#1F7A3E',
  '--color-success-bg': '#E4F5E9',
  '--color-danger': '#C0392B',
  '--color-danger-bg': '#FBE7E4',
  '--color-danger-soft': '#FDEEEC',
  '--color-warning': '#A26A00',
  '--color-warning-bg': '#FFF1D6',
  '--color-warning-text': '#7A4E00',
  // 粗野风专用：圆角 0、边框 2px、硬阴影
  '--radius-card': '0px',
  '--radius-btn': '0px',
  '--border-w': '2px',
  '--shadow-hard': '4px 4px 0 #111111',
}


/**
 * 当前生效的主题变量（内部状态，响应式）。
 */
const currentVars = reactive({ ...lightVars })

/**
 * 供页面绑定的主题变量（computed，**每次返回新对象**）。
 *
 * 用法：在需要主题的页面根节点绑 `:style="themeStyle"`，CSS 变量沿 DOM 继承下去。
 * 例：`<view class="page" :style="themeStyle">`
 *
 * 【为什么不用 reactive 对象直接绑】
 * App 端逻辑层 → 视图层是**跨层传值**（序列化后发到 webview）。
 * reactive 对象的**引用不变**，只有内部字段变了 ——
 * 跨层 diff 时若按引用比对，可能判定「没变」而不下发新值。
 * computed 每次重算都返回**全新对象**，引用必变 → 一定能触发视图层更新。
 */
export const themeStyle = computed(() => ({ ...currentVars }))

/**
 * 指定主题的变量快照：供“两套主题各一页”的页面固定自己的皮肤，
 * 不受全局当前主题影响（页面内也不提供切换）。
 */
export function themeVarsFor(id) {
  return { ...(id === 'brutal' ? brutalVars : lightVars) }
}

/**
 * H5 端兜底：把变量写到 documentElement。
 *
 * App 端逻辑层没有 document，这里直接跳过（App 端靠 themeStyle 绑定生效）。
 */
function setCSSVars(vars) {
  if (typeof document === 'undefined') return
  Object.entries(vars).forEach(([key, value]) => {
    document.documentElement.style.setProperty(key, value)
  })
}

const TAB_ITEMS = [
  { index: 0, key: 'home' },
  { index: 1, key: 'category' },
  { index: 2, key: 'workflow' },
  { index: 3, key: 'agent' },
  { index: 4, key: 'my' },
]

function updateTabBarStyle() {
  // 某些平台在非 tabBar 页调用 setTabBarStyle 会静默失败 —— 包 try/catch，
  // 避免「切主题」这个动作因为一个装饰性调用而整体失败。
  try {
    uni.setTabBarStyle({
      color: '#9A9AA3',
      selectedColor: '#F5671D',
      backgroundColor: '#FFFFFF',
      borderStyle: 'white',
      // 非 tabBar 页调用会失败（H5 下是 Promise reject，try/catch 抓不到）：
      // 传 fail 回调后 uni 不再返回 Promise，从根上消除未捕获拒绝
      fail: () => {},
    })
  } catch (e) {
    // 忽略：tabBar 配色只是装饰，CSS 变量才是主题的主体
  }
  // 图标是 PNG，固定使用浅色版；路径前缀：H5 下 setTabBarItem 按「当前路由」解析相对路径（会变成 /pages/static/... 而 404），
  // App 端则要求相对项目根目录的写法，两边不一致 —— 用条件编译各取一套。
  let iconBase = 'static/icons/'
  // #ifdef H5
  iconBase = '/static/icons/'
  // #endif
  TAB_ITEMS.forEach(({ index, key }) => {
    try {
      uni.setTabBarItem({
        index,
        iconPath: `${iconBase}${key}-v2.png`,
        selectedIconPath: `${iconBase}${key}-active-v2.png`,
        fail: () => {},
      })
    } catch (e) {
      // 同上：单项失败不影响其余
    }
  })
}

/**
 * 把当前主题的配色同步到 tabBar。
 *
 * <p>供 **tabBar 页的 onShow** 调用：主题是在 settings 页（**非 tabBar 页**）切换的，
 * 那次 setTabBarStyle 可能没生效 → 用户切回 tabBar 时仍是旧配色。
 * 在 tabBar 页每次 onShow 同步一次，保证 tabBar 与主题永远一致。
 */
/**
 * H5 专用：uni 的 tabBar 内部节点（.uni-tabbar）在路由切换时会被重建，
 * 重建时会把 pages.json 里的默认配色写回去 —— 表现为「页面主题变了，底栏还是旧的」。
 * 这里挂一个轻量监听：节点重建后若配色与当前主题不符，就补设一次。
 * （App 端 tabBar 在原生层，setTabBarStyle 本身就是持久的，不需要这段。）
 */
function watchTabBarRebuild() {
  // #ifdef H5
  if (typeof document === 'undefined' || typeof MutationObserver === 'undefined') return
  if (window.__tabbarWatcher) return
  let timer = null
  const obs = new MutationObserver(() => {
    if (timer) return
    timer = setTimeout(() => {
      timer = null
      const bar = document.querySelector('.uni-tabbar')
      if (!bar) return
      if (getComputedStyle(bar).backgroundColor !== 'rgb(255, 255, 255)') {
        updateTabBarStyle()
      }
    }, 50)
  })
  obs.observe(document.body, { childList: true, subtree: true })
  window.__tabbarWatcher = obs
  // #endif
}

export function refreshTabBarStyle() {
  updateTabBarStyle()
  watchTabBarRebuild()
}

export function initTheme() {
  applyTheme(currentThemeId())
  watchTabBarRebuild()
}

/** 当前页面主题 id；历史的 dark / isDarkTheme 存储统一迁移为 light */
export function currentThemeId() {
  const saved = uni.getStorageSync(THEME_KEY)
  if (saved === 'brutal' || saved === 'light') return saved
  // 旧版本可能存过 dark 或 isDarkTheme=true，迁移到 light 并清理
  if (saved === 'dark' || uni.getStorageSync(LEGACY_DARK_KEY)) {
    uni.setStorageSync(THEME_KEY, 'light')
    uni.removeStorageSync(LEGACY_DARK_KEY)
  }
  return 'light'
}

/** 切换页面主题：'light' | 'brutal'（其他值按 light 处理） */
export function setPageTheme(id) {
  const next = id === 'brutal' ? 'brutal' : 'light'
  uni.setStorageSync(THEME_KEY, next)
  uni.removeStorageSync(LEGACY_DARK_KEY)
  applyTheme(next)
}

function applyTheme(themeId) {
  const vars = themeId === 'brutal' ? brutalVars : lightVars
  // 数据驱动：App 端页面靠这个拿到主题变量
  Object.keys(currentVars).forEach((key) => {
    currentVars[key] = vars[key]
  })
  // H5 端兜底：全局写 documentElement
  setCSSVars(vars)
  if (typeof document !== 'undefined') {
    document.documentElement.setAttribute('data-page-theme', themeId)
  }
  updateTabBarStyle()
}
