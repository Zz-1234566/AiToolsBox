/**
 * 统一弹窗：替换 uni.showModal。
 *
 * 原生 showModal 的样式由系统层固定，跟不了页面主题（浅色/深色/黑白橙）。
 * 这里在 H5 用自绘 DOM 渲染，样式吃主题变量；
 * 非 H5（App/小程序）没有 document，退回原生 showModal，行为不变。
 *
 * 用法与 uni.showModal 兼容：
 *   showModal({ title, content, confirmText, cancelText, showCancel, success })
 *   也可 await showModal(...) 拿到 { confirm, cancel }
 */
let host = null

function buildHost() {
  if (host) return host
  host = document.createElement('div')
  host.className = 'app-dialog-host'
  document.body.appendChild(host)
  return host
}

function cleanup() {
  if (host) {
    host.remove()
    host = null
  }
}

function h5Modal(opts) {
  return new Promise((resolve) => {
    const root = buildHost()
    const mask = document.createElement('div')
    mask.className = 'app-dialog-mask'

    const box = document.createElement('div')
    box.className = 'app-dialog'

    const head = document.createElement('div')
    head.className = 'app-dialog__head'
    const title = document.createElement('div')
    title.className = 'app-dialog__title'
    title.textContent = opts.title || ''
    const close = document.createElement('div')
    close.className = 'app-dialog__close'
    close.textContent = '×'
    head.appendChild(title)
    head.appendChild(close)

    const body = document.createElement('div')
    body.className = 'app-dialog__body'
    body.textContent = opts.content || ''

    const actions = document.createElement('div')
    actions.className = 'app-dialog__actions'

    document.body.style.overflow = 'hidden'
    const done = (confirm) => {
      cleanup()
      document.body.style.overflow = ''
      const res = { confirm, cancel: !confirm }
      if (typeof opts.success === 'function') opts.success(res)
      if (typeof opts.complete === 'function') opts.complete(res)
      resolve(res)
    }

    const showCancel = opts.showCancel !== false
    if (showCancel) {
      const cancel = document.createElement('div')
      cancel.className = 'app-dialog__btn app-dialog__btn--cancel'
      cancel.textContent = opts.cancelText || '取消'
      cancel.addEventListener('click', () => done(false))
      actions.appendChild(cancel)
    }
    const ok = document.createElement('div')
    ok.className = 'app-dialog__btn app-dialog__btn--ok'
    ok.textContent = opts.confirmText || '确定'
    ok.addEventListener('click', () => done(true))
    actions.appendChild(ok)

    close.addEventListener('click', () => done(false))
    mask.addEventListener('click', (e) => {
      if (e.target === mask && opts.maskClosable !== false) done(false)
    })

    box.appendChild(head)
    box.appendChild(body)
    box.appendChild(actions)
    mask.appendChild(box)
    root.appendChild(mask)
  })
}

export function showModal(opts = {}) {
  // #ifdef H5
  if (typeof document !== 'undefined') {
    return h5Modal(opts)
  }
  // #endif
  return new Promise((resolve) => {
    uni.showModal({
      ...opts,
      success: (res) => {
        if (typeof opts.success === 'function') opts.success(res)
        resolve(res)
      },
      complete: (res) => {
        if (typeof opts.complete === 'function') opts.complete(res)
      }
    })
  })
}

export default showModal
