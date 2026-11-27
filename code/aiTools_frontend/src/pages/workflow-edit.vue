<template>
  <view class="wfedit-page" :style="themeStyle">
    <!-- 顶栏 -->
    <view class="wfe-topbar">
      <view class="wfe-back" @click="goBack"><text class="wfe-back__icon">‹</text></view>
      <text class="wfe-topbar__title">{{ isNew ? '创建工作流' : '编辑工作流' }}</text>
      <view class="wfe-topbar__spacer"></view>
    </view>

    <!-- 名称 -->
    <view class="wfe-field">
      <text class="wfe-label wfe-label--req">工作流名称</text>
      <input class="wfe-input" v-model="form.name" placeholder="请输入工作流名称" placeholder-class="wfe-ph" :maxlength="64" />
    </view>

    <!-- 描述 -->
    <view class="wfe-field">
      <text class="wfe-label">工作流描述</text>
      <textarea class="wfe-textarea" v-model="form.description" placeholder="请输入工作流描述（可选）" placeholder-class="wfe-ph" :maxlength="200" />
      <text class="wfe-counter">{{ (form.description || '').length }}/200</text>
    </view>

    <!-- 节点区 -->
    <view class="wfe-section">
      <text class="wfe-section__title">节点</text>
      <text class="wfe-section__hint">（按依赖顺序自动分层，最多 5 层）</text>
    </view>

    <view class="wfe-nodes">
      <view v-for="(node, idx) in form.nodes" :key="idx" class="wfe-node">
        <view class="wfe-node__idx">{{ idx + 1 }}</view>
        <view class="wfe-node__body">
          <view class="wfe-node__titlerow">
            <!-- 工具选择 -->
            <picker class="wfe-node__picker" :range="toolNames" :value="toolIndexOf(node.nodeRef)" @change="(e) => onToolChange(idx, e)">
              <view class="wfe-node__name">{{ toolName(node.nodeRef) || '选择工具' }}</view>
            </picker>
            <view class="wfe-node__order">
              <view class="wfe-node__mv" :class="{ 'is-disabled': idx === 0 }" @click.stop="moveNodeUp(idx)">
                <svg viewBox="0 0 24 24" fill="none" xmlns="http://www.w3.org/2000/svg">
                  <path d="M12 19V5" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>
                  <path d="M6 11L12 5L18 11" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/>
                </svg>
              </view>
              <view class="wfe-node__mv" :class="{ 'is-disabled': idx === form.nodes.length - 1 }" @click.stop="moveNodeDown(idx)">
                <svg viewBox="0 0 24 24" fill="none" xmlns="http://www.w3.org/2000/svg">
                  <path d="M12 5V19" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>
                  <path d="M6 13L12 19L18 13" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/>
                </svg>
              </view>
            </view>
            <text class="wfe-node__del" @click="removeNode(idx)">✕</text>
          </view>

          <!-- 输入/输出类型 -->
          <view v-if="toolByCode(node.nodeRef)" class="wfe-node__types">
            <text class="wfe-type">输入: <text class="wfe-type__val">{{ typeLabel(toolByCode(node.nodeRef).inputType) }}</text></text>
            <text class="wfe-type">输出: <text class="wfe-type__val">{{ typeLabel(toolByCode(node.nodeRef).outputType) }}</text></text>
          </view>

          <!-- AI 节点：提示词（点击打开抽屉选择，对齐工具详情页交互） -->
          <view v-if="needsPrompt(node.nodeRef)" class="wfe-node__prompts">
            <view class="wfe-prompt">
              <view class="wfe-prompt__head">
                <text class="wfe-prompt__label">格式提示词</text>
                <view class="wfe-prompt__pick" @click="openPromptPicker(idx, 'format')">选择提示词</view>
              </view>
              <view class="wfe-prompt__box" @click="openPromptPicker(idx, 'format')">
                <text class="wfe-prompt__text" :class="{ 'wfe-prompt__text--ph': !pickedPromptName(node, 'format') }">
                  {{ pickedPromptName(node, 'format') ? '已选：' + pickedPromptName(node, 'format') : '未选择，将使用系统默认提示词' }}
                </text>
              </view>
            </view>

            <view class="wfe-prompt">
              <view class="wfe-prompt__head">
                <text class="wfe-prompt__label">生成提示词</text>
                <view class="wfe-prompt__pick" @click="openPromptPicker(idx, 'generate')">选择提示词</view>
              </view>
              <view class="wfe-prompt__box" @click="openPromptPicker(idx, 'generate')">
                <text class="wfe-prompt__text" :class="{ 'wfe-prompt__text--ph': !pickedPromptName(node, 'generate') }">
                  {{ pickedPromptName(node, 'generate') ? '已选：' + pickedPromptName(node, 'generate') : '未选择，将使用系统默认提示词' }}
                </text>
              </view>
            </view>
          </view>

          <!-- 起始节点 or 输入来源 -->
          <view class="wfe-node__dep">
            <block v-if="!node.deps || node.deps.length === 0">
              <text class="wfe-dep__start">起始节点 · 运行时由你提供{{ inputLabelOf(node) }}</text>
            </block>
            <block v-else>
              <text class="wfe-dep__label">{{ inputLabelOf(node) }}来自：</text>
              <picker class="wfe-dep__picker" :range="depOptions(idx)" :value="depIndexOf(idx)" @change="(e) => onDepChange(idx, e)">
                <view class="wfe-dep__select">{{ depDisplay(idx) }} ▾</view>
              </picker>
            </block>
          </view>
        </view>
      </view>

      <view class="wfe-add" @click="addNode">
        <text>＋ 添加节点</text>
      </view>
    </view>

    <!-- 统计 + 保存 -->
    <view class="wfe-foot">
      <text>节点数：<text class="wfe-foot__val">{{ form.nodes.length }}</text></text>
      <text>预计层数：<text class="wfe-foot__val">{{ previewDepth }}</text></text>
    </view>
    <view class="wfe-save">
      <view class="btn-solid" :class="{ 'btn-solid--disabled': saving }" @click="saving ? null : save()">
        {{ saving ? '保存中...' : '保存工作流' }}
      </view>
    </view>

    <!-- 提示词选择抽屉（复用工具详情页组件） -->
    <PromptPickerDrawer
      v-model:show="showPromptPicker"
      :tool-name="pickerToolName"
      :tool-desc="pickerToolDesc"
      :system-prompts="systemPromptList"
      :user-prompts="userPromptList"
      @confirm="onPromptConfirm"
    />
  </view>
</template>

<script setup>
import { themeStyle } from '@/utils/theme'
import { showModal } from '@/utils/dialog'
import { ref, reactive, computed, watch, onUnmounted } from 'vue'
import { onLoad, onBackPress } from '@dcloudio/uni-app'
import { realizedToolListApi, systemPromptListApi, promptListApi } from '@/api/prompt'
import { workflowSaveApi, workflowDetailApi } from '@/api/workflow'
import { TOOLS } from '@/config/tools'
import { safeBack } from '@/utils/pageTransition'
import PromptPickerDrawer from '@/components/PromptPickerDrawer.vue'

const tools = ref([])
const saving = ref(false)
/**
 * 保存成功后的延迟跳转定时器句柄。
 * <p>⚠️ 必须在组件卸载时清掉：用户「保存后立刻手动返回」时，
 * 这个 600ms 的定时器仍会触发 goBack() → **二次导航**（页面已退过一次，再退一次）。
 */
let goBackTimer = null
const editingId = ref('')
const form = reactive({ name: '', description: '', nodes: [] })
/**
 * 载入时的表单快照（JSON 字符串），用于判断「有没有未保存的改动」。
 * <p>没有它的话，用户改了名字/节点后按返回键，改动直接丢失且无任何提示。
 */
const savedSnapshot = ref('')
/** 工具编码 → 系统默认提示词 { format, generate }，用于判断该工具是否需要提示词 */
const defaultPrompts = reactive({})
/** 已选提示词的展示名（内存）：键 `${nodeId}_${format|generate}`，不落库 */
const pickedNames = ref({})

const isNew = computed(() => !editingId.value)

/** 当前表单的快照字符串（只取会影响保存结果的字段） */
const snapshot = () => JSON.stringify({
  name: form.name,
  description: form.description,
  nodes: (form.nodes || []).map(n => ({
    nodeId: n.nodeId, nodeRef: n.nodeRef, name: n.name, deps: n.deps, params: n.params
  }))
})

/** 是否有未保存的改动 */
const isDirty = computed(() => !!savedSnapshot.value && snapshot() !== savedSnapshot.value)

const toolNames = computed(() => tools.value.map(t => t.toolName))
const toolByCode = (code) => tools.value.find(t => t.toolCode === code)
const toolName = (code) => { const t = toolByCode(code); return t ? t.toolName : '' }
const toolIndexOf = (code) => { const i = tools.value.findIndex(t => t.toolCode === code); return i < 0 ? 0 : i }

const TYPE_MAP = { text: '文本', audio: '音频', document: '文档', image: '图片', file: '文件', none: '无' }
const typeLabel = (s) => {
  if (!s) return '—'
  return s.split(',').map(x => TYPE_MAP[x.trim()] || x.trim()).join(' / ')
}

/**
 * 节点的输入语义标签（该节点接收什么）。
 * 取自 tools.js 的 inputLabel；无配置时按输入类型兜底。
 */
const inputLabelOf = (node) => {
  const t = TOOLS[node.nodeRef]
  if (t && t.inputLabel) return t.inputLabel
  const it = toolByCode(node.nodeRef)?.inputType || ''
  if (it.includes('audio')) return '录音'
  if (it.includes('image')) return '图片'
  if (it.includes('document') || it.includes('file')) return '文件'
  return '内容'
}

const nodeIdOf = (idx) => 'n' + (idx + 1)

/**
 * 该工具是否需要用户配置提示词。
 * 判断依据：该系统是否**确实配置了提示词**（format 或 generate 有内容）。
 * 纯转换工具（文档转文本 / 录音转写）由系统内部提供提示词或不调 AI，不应显示提示词框。
 */
const needsPrompt = (code) => {
  const d = defaultPrompts[code]
  return !!(d && (d.format || d.generate))
}

/** 懒加载某工具的系统默认提示词 */
const ensureDefaultPrompts = async (code) => {
  if (!code || defaultPrompts[code] !== undefined) return
  try {
    const res = await systemPromptListApi(code)
    const list = (res && res.data) || []
    const fmt = list.find(p => p.promptUse === 'format')
    const gen = list.find(p => p.promptUse === 'generate')
    defaultPrompts[code] = { format: fmt ? fmt.promptText : '', generate: gen ? gen.promptText : '' }
  } catch (e) {
    defaultPrompts[code] = { format: '', generate: '' }
  }
}

/** ========== 提示词抽屉（复用工具详情页 PromptPickerDrawer） ========== */
const showPromptPicker = ref(false)
const pickerNodeIdx = ref(-1)        // 当前编辑的节点下标
const pickerTarget = ref('format')   // format | generate
const systemPromptList = ref([])
const userPromptList = ref([])
const pickerToolName = computed(() => {
  const n = form.nodes[pickerNodeIdx.value]
  return n ? toolName(n.nodeRef) : ''
})
const pickerToolDesc = computed(() => {
  const n = form.nodes[pickerNodeIdx.value]
  const t = n ? toolByCode(n.nodeRef) : null
  return t ? (t.toolDesc || '') : ''
})

/** 打开抽屉：按节点工具 + 用途加载系统/用户提示词 */
const openPromptPicker = async (nodeIdx, target) => {
  pickerNodeIdx.value = nodeIdx
  pickerTarget.value = target
  const code = form.nodes[nodeIdx].nodeRef
  try {
    const [userRes, sysRes] = await Promise.all([
      promptListApi(code),
      systemPromptListApi(code)
    ])
    userPromptList.value = ((userRes && userRes.data) || []).filter(p => p.promptUse === target)
    systemPromptList.value = ((sysRes && sysRes.data) || []).filter(p => p.promptUse === target)
  } catch (e) {
    userPromptList.value = []
    systemPromptList.value = []
  }
  showPromptPicker.value = true
}

/**
 * 抽屉确认：记录「选中的提示词 id」（C 方案：只存 id，跟随提示词更新）。
 * 同时清掉可能残留的纯文本，避免文本优先把 id 覆盖掉。
 * 提示词名称只存内存（pickedNames），不写入 params，避免污染落库数据。
 */
const onPromptConfirm = (item) => {
  if (!item) return
  const node = form.nodes[pickerNodeIdx.value]
  if (!node) return
  if (!node.params) node.params = {}
  if (pickerTarget.value === 'format') {
    node.params.promptIdFormat = String(item.id)
    delete node.params.promptFormat
  } else {
    node.params.promptIdGenerate = String(item.id)
    delete node.params.promptGenerate
  }
  // 名称仅用于界面回显（按 nodeId + 用途 记在内存，不落库）
  pickedNames.value[`${node.nodeId}_${pickerTarget.value}`] = item.promptName || ''
}

/** 节点某用途已选提示词的展示名（内存） */
const pickedPromptName = (node, use) => pickedNames.value[`${node.nodeId}_${use}`] || ''

/** 上游候选：除自己外的所有节点 */
const depOptions = (idx) => form.nodes.map((n, i) => i === idx ? null : `${nodeIdOf(i)} · ${toolName(n.nodeRef) || '未选工具'}`).filter(Boolean)
const depIndexOf = (idx) => {
  const deps = form.nodes[idx].deps || []
  if (!deps.length) return 0
  const opts = depOptions(idx)
  const want = `${deps[0]} · ${toolName(form.nodes[Number(deps[0].slice(1)) - 1]?.nodeRef) || '未选工具'}`
  const pos = opts.indexOf(want)
  return pos < 0 ? 0 : pos
}
const depDisplay = (idx) => {
  const deps = form.nodes[idx].deps || []
  if (!deps.length) return '请选择'
  const opts = depOptions(idx)
  return opts[depIndexOf(idx)] || '请选择'
}

const onToolChange = (nodeIdx, e) => {
  const t = tools.value[Number(e.detail.value)]
  if (!t) return
  const node = form.nodes[nodeIdx]
  const changed = node.nodeRef !== t.toolCode
  node.nodeRef = t.toolCode
  if (changed) {
    // 换工具时清掉旧的提示词参数，避免张冠李戴
    node.params = {}
    // 节点显示名跟随工具，避免存下陈旧名称（如工具已改但仍显示旧名）
    node.name = t.toolName
  }
  ensureDefaultPrompts(t.toolCode)
}
const onDepChange = (nodeIdx, e) => {
  const opts = depOptions(nodeIdx)
  const chosen = opts[Number(e.detail.value)]
  if (!chosen) return
  const depId = chosen.split(' · ')[0]
  form.nodes[nodeIdx].deps = depId ? [depId] : []
}

/** 预计层数（与后端 validateAndPlan 同规则，后端保存时仍会严格校验） */
const previewDepth = computed(() => {
  const nodes = form.nodes
  if (!nodes.length) return 0
  const level = {}
  nodes.forEach(n => { if (!n.deps || !n.deps.length) level[n.nodeId] = 1 })
  let progressed = true
  while (progressed) {
    progressed = false
    nodes.forEach(n => {
      if (level[n.nodeId]) return
      const ds = n.deps || []
      if (ds.length && ds.every(d => level[d])) {
        level[n.nodeId] = Math.max(...ds.map(d => level[d])) + 1
        progressed = true
      }
    })
  }
  const vals = Object.values(level)
  return vals.length ? Math.max(...vals) : 0
})

const addNode = () => {
  if (form.nodes.length >= 50) {
    uni.showToast({ title: '节点数量过多', icon: 'none' })
    return
  }
  form.nodes.push({ nodeId: nodeIdOf(form.nodes.length), nodeRef: '', name: '', deps: [], params: {} })
}

const removeNode = (idx) => {
  const removed = nodeIdOf(idx)
  form.nodes.splice(idx, 1)
  const map = {}
  form.nodes.forEach((n, i) => { map[n.nodeId] = nodeIdOf(i) })
  form.nodes.forEach((n, i) => {
    n.nodeId = nodeIdOf(i)
    n.deps = (n.deps || []).filter(d => d !== removed && map[d] !== undefined).map(d => map[d])
  })
}

/**
 * 重映射 nodeId（位置派生 → 新位置），同步迁移 deps 与已选提示词名。
 * 上移/下移共用：先重排数组，再按新下标重写 nodeId。
 */
const remapNodeIds = () => {
  const map = {}
  form.nodes.forEach((n, i) => { map[n.nodeId] = nodeIdOf(i) })
  const newPicked = {}
  form.nodes.forEach((n, i) => {
    const oldId = n.nodeId
    n.nodeId = nodeIdOf(i)
    n.deps = (n.deps || []).map(d => map[d]).filter(d => d !== undefined)
    // 已选提示词是按 nodeId 记的，ID 变了要跟着搬，否则展示会丢
    ;['format', 'generate'].forEach(use => {
      const k = `${oldId}_${use}`
      if (pickedNames.value[k] !== undefined) {
        newPicked[`${n.nodeId}_${use}`] = pickedNames.value[k]
        delete pickedNames.value[k]
      }
    })
  })
  Object.assign(pickedNames.value, newPicked)
}

/** 上移节点（仅改变界面展示顺序，执行顺序由 deps 拓扑决定，不受影响） */
const moveNodeUp = (idx) => {
  if (idx <= 0) return
  const arr = form.nodes
  ;[arr[idx - 1], arr[idx]] = [arr[idx], arr[idx - 1]]
  remapNodeIds()
}

/** 下移节点 */
const moveNodeDown = (idx) => {
  const arr = form.nodes
  if (idx >= arr.length - 1) return
  ;[arr[idx + 1], arr[idx]] = [arr[idx], arr[idx + 1]]
  remapNodeIds()
}

const save = async () => {
  if (!form.name.trim()) { uni.showToast({ title: '请填写工作流名称', icon: 'none' }); return }
  const bad = form.nodes.find(n => !n.nodeRef)
  if (bad) { uni.showToast({ title: '有节点未选择工具', icon: 'none' }); return }
  saving.value = true
  try {
    await workflowSaveApi({
      workflowId: editingId.value || undefined,
      name: form.name,
      description: form.description,
      nodes: form.nodes
    })
    uni.showToast({ title: '保存成功', icon: 'success' })
    if (goBackTimer) clearTimeout(goBackTimer)
    goBackTimer = setTimeout(() => goBack(), 600)
  } catch (e) {
    // request.js 已统一提示
  } finally {
    saving.value = false
  }
}

/**
 * 返回上一页。
 * 用 safeBack 兜底：直接访问/刷新本页时页面栈只有自己，
 * navigateBack 会静默失败（点了没反应），此时 reLaunch 回工作流列表。
 */
const goBack = () => safeBack('/pages/workflow')

/**
 * 页面初始化（onLoad 与 keep-alive 复用共用）。
 * @param {Object} opt 路由参数 { workflowId }
 */
const initPageState = async (opt = {}) => {
  // 清空上一条工作流的残留：editingId 决定 isNew（新建态 vs 编辑态），
  // 不重置会出现「新建 → 返回 → 点另一条编辑，却仍显示新建页且带着上一条 name」。
  editingId.value = ''
  form.name = ''
  form.description = ''
  form.nodes = []
  pickedNames.value = {}

  try {
    const res = await realizedToolListApi()
    tools.value = (res && res.data) || []
  } catch (e) { /* ignore */ }

  if (opt.workflowId) {
    editingId.value = opt.workflowId
    try {
      const res = await workflowDetailApi(opt.workflowId)
      const d = res.data
      form.name = d.name || ''
      form.description = d.description || ''
      form.nodes = (d.nodes || []).map(n => ({
        nodeId: n.nodeId, nodeRef: n.nodeRef, name: n.name || '', deps: n.deps || [], params: n.params || {}
      }))
      // 记录载入快照（用于「未保存改动」判定）
      savedSnapshot.value = snapshot()
      // 预加载各节点工具的默认提示词，使「格式/生成提示词」输入框正常显示
      await Promise.all(form.nodes.map(n => ensureDefaultPrompts(n.nodeRef)))
      // 回填已选提示词的展示名（按 promptId 反查）
      await Promise.all(form.nodes.map(async (n) => {
        const p = n.params || {}
        const ids = [['format', p.promptIdFormat], ['generate', p.promptIdGenerate]]
        for (const [use, id] of ids) {
          if (!id) continue
          try {
            const res = await systemPromptListApi(n.nodeRef)
            const found = ((res && res.data) || []).find(x => String(x.id) === String(id))
            if (found) pickedNames.value[`${n.nodeId}_${use}`] = found.promptName || ''
          } catch (e) { /* ignore */ }
        }
      }))
    } catch (e) { /* ignore */ }
  } else {
    addNode()
  }
}

// 上次初始化用的 workflowId，onShow 时比对是否需要重新初始化（keep-alive 复用兜底）
let lastInitId = ''
/**
 * Android 物理返回键拦截：表单有未保存改动时二次确认。
 * <p>uni-app 的 onBackPress 仅 App 端可用；iOS 侧滑由系统接管（拦不住），
 * 所以这是「能改善多少改善多少」，不是跨端一致方案。
 */
onBackPress(() => {
  if (!isDirty.value) {
    return false   // 没有改动 → 不拦
  }
  showModal({
    title: '确认离开？',
    content: '有未保存的修改，离开后将会丢失',
    confirmText: '离开',
    cancelText: '继续编辑',
    success: (r) => {
      if (r.confirm) {
        savedSnapshot.value = snapshot()   // 标记为「已放弃改动」，避免二次确认
        // 用项目统一的 safeBack（栈空时自动 reLaunch 兜底），不手写 navigateBack
        safeBack('/pages/workflow')
      }
    }
  })
  return true
})

onLoad(async (opt) => {
  lastInitId = (opt && opt.workflowId) || ''
  await initPageState(opt || {})
})

/**
 * keep-alive 复用兜底：从「新建 → 返回 → 点另一条编辑」这类路径进来时，
 * onLoad 不再触发，editingId / form 会留着上一条工作流的数据。
 *
 * ⚠️ 同一个坑（与 tool-common / workflow-run 相同）：uni-h5 KeepAlive key 不含 query，
 *    同路径不同 query 复用同一实例，且页面实例持有的 options 是旧值，
 *    在 onShow 里读会拿到过期参数。必须用 hashchange 事件拿新 query。
 */
const routeHash = ref(typeof location !== 'undefined' ? location.hash : '')

const applyRouteAndInit = async (h) => {
  const q = (h || '').split('?')[1] || ''
  let workflowId = ''
  q.split('&').forEach(kv => {
    if (!kv) return
    const i = kv.indexOf('=')
    const k = i > 0 ? kv.slice(0, i) : kv
    const v = i > 0 ? decodeURIComponent(kv.slice(i + 1)) : ''
    if (k === 'workflowId') workflowId = v
  })
  if (workflowId === lastInitId) return
  lastInitId = workflowId
  await initPageState({ workflowId })
}

// #ifdef H5
const onHashChange = () => { routeHash.value = location.hash || '' }
if (typeof window !== 'undefined') {
  window.addEventListener('hashchange', onHashChange)
  onUnmounted(() => {
    window.removeEventListener('hashchange', onHashChange)
    // 清掉待触发的延迟跳转，避免页面已退却再跳一次
    if (goBackTimer) { clearTimeout(goBackTimer); goBackTimer = null }
  })
}
// #endif

watch(routeHash, (h) => { applyRouteAndInit(h) })
</script>

<style lang="scss" scoped>
@import '@/styles/redesign.scss';

.wfedit-page {
  min-height: 100vh;
  background: var(--bg-page);
  padding-bottom: 48rpx;
}

.wfe-topbar {
  /* App 端自绘导航栏需避开状态栏/刘海（uni 注入 --status-bar-height，H5 端为 0）
     ⚠️ 必须用四值简写：`padding: 0 24rpx` 简写会重置 padding-top。 */
  padding: var(--status-bar-height, 0px) 24rpx 0;
  display: flex;
  align-items: center;
  height: 88rpx;
  background: var(--bg-card);
}
.wfe-back { width: 64rpx; }
.wfe-back__icon { font-size: 56rpx; color: var(--text-primary); line-height: 1; }
.wfe-topbar__title {
  flex: 1;
  text-align: center;
  font-size: 34rpx;
  font-weight: 600;
  color: var(--text-primary);
}
.wfe-topbar__spacer { width: 64rpx; }

.wfe-field { padding: 24rpx 32rpx 0; }
.wfe-label {
  display: block;
  font-size: 26rpx;
  font-weight: 600;
  color: var(--text-primary);
  margin-bottom: 16rpx;
}
.wfe-label--req::after { content: ' *'; color: var(--color-danger); }
.wfe-input {
  width: 100%;
  height: 96rpx;
  border: 2rpx solid var(--border-color);
  border-radius: 24rpx;
  padding: 0 32rpx;
  font-size: 28rpx;
  background: var(--bg-card);
  box-sizing: border-box;
}
.wfe-textarea {
  width: 100%;
  min-height: 176rpx;
  border: 2rpx solid var(--border-color);
  border-radius: 24rpx;
  padding: 24rpx 32rpx;
  font-size: 28rpx;
  background: var(--bg-card);
  box-sizing: border-box;
}
.wfe-counter {
  display: block;
  text-align: right;
  font-size: 22rpx;
  color: var(--text-tertiary);
  margin-top: 8rpx;
}
.wfe-ph { color: var(--text-tertiary); }

.wfe-section {
  display: flex;
  align-items: baseline;
  gap: 8rpx;
  padding: 32rpx 32rpx 16rpx;
}
.wfe-section__title { font-size: 32rpx; font-weight: 700; color: var(--text-primary); }
.wfe-section__hint { font-size: 22rpx; color: var(--text-tertiary); }

.wfe-nodes { padding: 0 32rpx; }
.wfe-node {
  display: flex;
  gap: 24rpx;
  background: var(--bg-card);
  border: 2rpx solid var(--border-color);
  border-radius: 24rpx;
  padding: 24rpx;
  margin-bottom: 24rpx;
}
.wfe-node__idx {
  width: 56rpx;
  height: 56rpx;
  border-radius: 50%;
  background: var(--brand-primary-light);
  color: var(--brand-primary);
  font-size: 26rpx;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.wfe-node__body { flex: 1; min-width: 0; }
.wfe-node__titlerow { display: flex; align-items: center; gap: 16rpx; }
.wfe-node__picker { flex: 1; }
.wfe-node__name {
  font-size: 28rpx;
  font-weight: 600;
  color: var(--text-primary);
  padding: 8rpx 0;
}
.wfe-node__del {
  color: var(--color-danger);
  font-size: 32rpx;
  /* 触控热区 ≥ 44px（88rpx）：✕ 原本只有字号高（≈16px），太难点。
     用 padding 撑开热区，负 margin 抵消布局占位，视觉不变。 */
  padding: 28rpx 28rpx;
  margin: -28rpx -20rpx;
  flex-shrink: 0;
}

/* 上移/下移（仅调整界面展示顺序，不影响执行顺序） */
.wfe-node__order {
  display: flex;
  align-items: center;
  gap: 4rpx;
  flex-shrink: 0;
}
.wfe-node__mv {
  width: 52rpx;
  height: 52rpx;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 12rpx;
  background: var(--bg-gray);

  svg {
    width: 32rpx;
    height: 32rpx;
    color: var(--text-secondary);
  }

  &.is-disabled {
    opacity: 0.35;
    svg { color: var(--text-tertiary); }
  }
}
.wfe-node__types { display: flex; gap: 24rpx; margin-top: 12rpx; }
.wfe-type { font-size: 22rpx; color: var(--text-tertiary); }
.wfe-type__val {
  background: var(--bg-page);
  border-radius: 8rpx;
  padding: 2rpx 12rpx;
  color: var(--text-secondary);
}

.wfe-node__dep { display: flex; align-items: center; gap: 16rpx; margin-top: 20rpx; }

/* AI 节点：提示词区（点击打开抽屉） */
.wfe-node__prompts {
  margin-top: 20rpx;
  padding-top: 20rpx;
  border-top: 2rpx dashed var(--border-color);
}
.wfe-prompt { margin-bottom: 16rpx; }
.wfe-prompt__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8rpx;
}
.wfe-prompt__label {
  font-size: 24rpx;
  color: var(--text-secondary);
}
.wfe-prompt__pick {
  font-size: 22rpx;
  color: var(--brand-primary);
  padding: 4rpx 16rpx;
  background: var(--brand-primary-light);
  border-radius: 9999rpx;
}
.wfe-prompt__box {
  max-height: 160rpx;
  overflow: hidden;
  border: 2rpx solid var(--border-color);
  border-radius: 16rpx;
  padding: 16rpx 20rpx;
  background: var(--bg-card);
}
.wfe-prompt__text {
  font-size: 24rpx;
  color: var(--text-primary);
  line-height: 1.5;
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.wfe-prompt__text--ph { color: var(--text-tertiary); }
.wfe-dep__label { font-size: 26rpx; color: var(--text-secondary); }
.wfe-dep__select {
  height: 64rpx;
  line-height: 64rpx;
  padding: 0 24rpx;
  border: 2rpx solid var(--border-color);
  border-radius: 16rpx;
  font-size: 26rpx;
  color: var(--text-primary);
  background: var(--bg-card);
}
.wfe-dep__start {
  display: inline-flex;
  align-items: center;
  height: 52rpx;
  padding: 0 24rpx;
  border-radius: 8rpx;
  background: var(--brand-primary-light);
  color: var(--brand-primary);
  font-size: 22rpx;
}

.wfe-add {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 88rpx;
  border: 2rpx dashed var(--brand-primary);
  border-radius: 24rpx;
  color: var(--brand-primary);
  font-size: 28rpx;
  font-weight: 500;
  margin-bottom: 24rpx;
}

.wfe-foot {
  display: flex;
  justify-content: space-between;
  padding: 8rpx 32rpx 16rpx;
  font-size: 26rpx;
  color: var(--text-tertiary);
}
.wfe-foot__val { color: var(--text-primary); font-weight: 600; }
.wfe-save { padding: 0 32rpx; }

/* ===== v6 统一：24px 左对齐标题 ===== */
.wfe-topbar {
  background: var(--bg-page) !important;
  border-bottom: none !important;
  justify-content: flex-start !important;
  padding-left: 32rpx !important;
  padding-right: 32rpx !important;
}
.wfe-topbar__title {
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
