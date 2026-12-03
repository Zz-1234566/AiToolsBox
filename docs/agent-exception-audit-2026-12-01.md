# 智能体（Agent）异常处理专项校验报告

- 项目：智汇工具箱（AIToolsBox）
- 校验日期：2026-12-01
- 校验对象：`code/aiTools_backend` 智能体链路
- 校验方式：静态路径审计 + 现有测试执行
- 代码改动：**本轮未修改任何代码**
- 代码快照：2026-12-01 11:32 工作区（提交 `868b41a` 之后；校验期间仓库另有 `dc166e8` 技能同步修复与签名 URL 未提交改动，行号已按当前工作区校正）
- 结论：**异常场景未穷尽；存在"吞异常"和更严重的"终态被覆盖"问题**

---

## 一、结论摘要

### 1.1 总体判断

| 维度 | 结论 |
|---|---|
| 异常场景覆盖 | 未穷尽。已覆盖输入校验、解析失败、工具失败、步数上限，但取消、超时、断连、DB 记账失败、Error 级别故障存在缺口 |
| 是否吞异常 | 是。确认 9 处静默 catch；另有 4 条状态覆盖路径会把"取消/失败"改写为其他终态 |
| 终态可信度 | 不足。CANCELLED 会被覆盖为 FAILED；AGENT_STEPS_EXCEEDED 会被覆盖为 COMPLETED |
| 运行记录完整性 | 不足。首帧失败、OOM、收尾落库失败都可能让记录永久停在 RUNNING |
| 自动化测试覆盖 | 不足。现有 40 个相关用例全部通过，但**没有一个覆盖 `AgentServiceImpl` 的运行期异常分支** |
| 用户侧错误表达 | 不足。非业务异常统一被替换为「系统繁忙」，前端的错误分类逻辑拿不到有效信息 |

### 1.2 问题分级统计

| 级别 | 数量 | 说明 |
|---|---:|---|
| P0 阻断 | 4 | 终态被覆盖、运行无法停止、记录卡死 |
| P1 高 | 7 | 工具记账耦合、异常信息丢失、资源池混用 |
| P2 中 | 6 | 静默降级、输入静默跳过、恢复机制不完整 |

---

## 二、校验执行记录

### 2.1 测试执行

```bash
# 环境：JDK 21 + Maven 3.9.10
# 注意：机器默认 JAVA_HOME 指向 JDK 1.8，直接跑 mvn 会失败，需显式指定 JDK 21

mvn -o \
  -Dtest=AgentActionParserTest,AgentPromptSkillTest,AgentStepsCodecTest,AgentPageGuardTest,OfficeToolArgsTest,SkillToolsAvailableTest,OfficeToolsServiceTest \
  -DfailIfNoTests=false test
```

结果：

```text
Tests run: 40, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

### 2.2 测试覆盖缺口

现有测试集中在：

- `AgentActionParserTest`：动作解析容错
- `AgentStepsCodecTest`：步骤 JSON 编解码
- `OfficeToolArgsTest`：办公工具参数校验
- `SkillToolsAvailableTest`：技能依赖工具是否齐全
- `OfficeToolsServiceTest`：Office 文档能力

**未覆盖**：

- 取消 → 终态是否正确
- 步数用尽 → 终态与 errorMsg 是否正确
- LLM 调用抛异常 → 运行记录与用户帧
- SSE 发送失败 → 记录是否收尾
- 工具历史写失败 → 工具结果是否仍成功
- 并发取消与完成竞态
- 进程级 Error（OOM）

> 因此"测试全绿"不能作为异常处理完备的证据。

### 2.3 静态扫描范围

- `agent/**`
- `controller/AgentController.java`
- `service/impl/AgentSessionServiceImpl.java`
- `service/impl/AgentProfileServiceImpl.java`
- `common/StreamHelper.java`
- `config/ExecutorConfig.java`
- `config/AgentRunRecovery.java`
- `common/Constants.java`
- `entity/AgentRun.java`、`sql/v1_2026_10_27_agent_run.sql`

统计：

- 智能体相关 `try`：36 处
- 静默 catch：9 处
- 终态写入点：`completeRunRecord` / `failRunRecord` / `cancelRunRecord`
- 运行状态检查点：仅循环顶部 1 处

---

## 三、异常场景穷尽性矩阵

标记说明：

- PASS：已处理且语义正确
- PARTIAL：有处理，但信息丢失或语义不完整
- FAIL：未处理 / 被覆盖 / 会卡死

| # | 异常场景 | 当前行为 | 结论 |
|---:|---|---|---|
| 1 | goal 为空 | Controller 抛参数错误 | PASS |
| 2 | goal 超长 | Controller 拒绝 | PASS |
| 3 | 附件超过 10 个 | Controller 拒绝 | PASS |
| 4 | 附件 URL 为空 | `continue` 静默跳过 | PARTIAL |
| 5 | 会话不存在 | 自动创建 | PASS |
| 6 | 会话越权 | 拒绝 | PASS |
| 7 | 工具清单 DB 异常 | 外层 catch，记 FAILED | PASS |
| 8 | 用户画像读取异常 | 外层 catch，记 FAILED | PASS |
| 9 | 指定技能不存在 | 忽略并打日志 | PASS |
| 10 | 技能库读取异常 | 静默回退文件正文 | FAIL |
| 11 | 模型凭据无效 | 映射为 70013 | PASS |
| 12 | 上下文压缩失败 | 日志 + 降级全量历史 | PARTIAL |
| 13 | LLM 调用失败 | RuntimeException → 外层 catch | PARTIAL |
| 14 | LLM 超时 | 同上 | PARTIAL |
| 15 | LLM 返回空 | 同上 | PARTIAL |
| 16 | 模型输出无法解析 | 回灌纠正 1 次 | PASS |
| 17 | 动作字段不完整 | 70008 终止 | PASS |
| 18 | 工具不存在 | 连续 2 次后 70009 | PASS |
| 19 | 工具参数缺失 | 业务异常 → 工具失败回灌 | PASS |
| 20 | 工具执行异常 | catch 后转字符串 | PARTIAL |
| 21 | 工具历史创建失败 | 工具未执行即被判失败 | FAIL |
| 22 | 工具历史完成失败 | 成功工具被判失败 | FAIL |
| 23 | 图片/文件产物帧发送失败 | 被当作工具失败 | FAIL |
| 24 | 模型最终答案为空 | 兜底文案 | PASS |
| 25 | 步数用尽且无产物 | 先 FAILED，后覆盖 COMPLETED | FAIL |
| 26 | 用户取消 | 先 CANCELLED，后覆盖 FAILED | FAIL |
| 27 | 取消发生在 LLM 调用中 | 调用结束后才处理 | PARTIAL |
| 28 | 取消发生在工具执行中 | 工具结束后才处理 | PARTIAL |
| 29 | 客户端断开 | 下一次发送才感知 | PARTIAL |
| 30 | SSE 超时 | 发超时帧，但运行继续 | FAIL |
| 31 | OOM / StackOverflow | `catch (Exception)` 捕获不到 | FAIL |
| 32 | 进程被 kill | 启动时统一置 FAILED | PASS |
| 33 | 运行记录落库失败 | 只打日志，可能停留 RUNNING | PARTIAL |
| 34 | 成功路径写 assistant 消息失败 | 整轮被标 FAILED | PARTIAL |
| 35 | 画像异步提交失败 | 静默日志 | PARTIAL |
| 36 | 取消接口 DB 异常 | 直接 500 | PARTIAL |
| 37 | 附件解析异常 | 静默跳过 | PARTIAL |
| 38 | 页数校验解析失败 | 静默视为通过 | PARTIAL |

---

## 四、P0 阻断问题

### P0-1 取消成功后被覆盖为「失败」

#### 现象

用户点击取消：

1. 前端收到「已取消」错误帧，界面显示已取消；
2. 数据库 `sys_agent_run.status` 最终是 `3`（FAILED），不是 `4`（CANCELLED）；
3. 历史列表与用户认知不一致。

#### 代码位置

`AgentServiceImpl.java`

```java
// :260-263 循环顶部
if (cancelFlag.get()) {
    cancelRunRecord(runId, steps, start);                 // 写 CANCELLED
    throw ErrorFactory.of(ResultCode.AGENT_CANCELLED, "已取消");
}

// :222-229 run() 外层兜底
} catch (Exception e) {
    runningAgents.remove(runId);
    String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    failRunRecord(runId, "运行中断：" + reason, new ArrayList<>(), start); // 覆盖为 FAILED
    ...
    throw e;
}
```

#### 根因

外层兜底没有区分"业务上已完成的终态"和"意外异常"。`cancelRunRecord` 已经正确落库，但异常继续向上冒泡，触发第二次状态写入。

#### 影响

- 取消记录被误标为失败，影响统计和用户信任；
- `cancelRunRecord` 成为无效写入；
- 前端按错误文案识别「已取消」，后端按状态展示「失败」，双端语义分裂。

#### 可拓展方向

1. **状态机唯一入口（推荐）**
   - 引入 `AgentRunStateMachine`，只允许 `RUNNING → COMPLETED/FAILED/CANCELLED`；
   - 终态写入加前置条件 `WHERE status = RUNNING`，避免二次覆盖；
   - 所有收尾方法统一走状态机，禁止散落调用 `update`。

2. **异常携带终态语义**
   - 定义 `AgentTerminalException(status, code, message)`；
   - 外层 catch 遇到该异常时只做资源清理，不再改状态；
   - 为未来新增「部分完成」「需要用户补充」等终态留出扩展点。

3. **前端协议对齐**
   - SSE 增加 `--- [状态:取消] ---` 帧，而不是仅靠 ERROR 文案推断；
   - 历史详情直接使用后端 `status` 字段，不再按文案猜。

#### 验证建议

- 单测：mock 取消标志为 true，调用 `run`，断言最终状态为 CANCELLED、`errorMsg` 为空；
- 集成：前端点击取消后查询 `/api/agent/runs/{runId}`，断言 status=4。

---

### P0-2 步数用尽：先写「失败」，随后覆盖为「已完成」

#### 现象

步数达到上限且没有产出时：

1. 先调用 `failRunRecord(..., AGENT_STEPS_EXCEEDED, ...)`；
2. 紧接着无条件调用 `completeRunRecord(...)`；
3. 最终状态是 COMPLETED，`errorMsg` 为 null。

#### 代码位置

`AgentServiceImpl.java:538-576`

```java
if (answer == null) {
    if (runFiles == null || runFiles.isEmpty()) {
        answer = "这次没能产出文件，原因：" + reason ...;
        failRunRecord(runId, AGENT_STEPS_EXCEEDED.getMessage(), steps, start); // 写 FAILED
    }
}
...
completeRunRecord(runId, answer, steps, start); // 又写 COMPLETED
```

#### 根因

收尾逻辑把「生成兜底文案」和「终态判定」混在一起，缺少互斥的终态分支。

#### 影响

- `AGENT_STEPS_EXCEEDED` 永远不会出现在数据库；
- 用户看到「没能产出文件」，历史却显示「已完成」；
- 后续若做成功率、失败原因统计，数据会失真。

#### 可拓展方向

1. **收尾结果对象化**
   - 定义 `RunOutcome { status, answer, errorCode, errorMsg, artifacts }`；
   - `doRun` 只返回 outcome，由统一收尾器落库；
   - 消除"先写后覆盖"的可能。

2. **交付与失败分离**
   - 明确规则：
     - 有产物 + 模型无答案 → `COMPLETED_WITH_ARTIFACTS`（可扩展终态）；
     - 无产物 → `FAILED`；
     - 模型正常 final → `COMPLETED`。
   - 为产品层"部分成功"预留状态位。

3. **错误码落库**
   - 当前 `sys_agent_run` 只有 `error_msg`，建议增加 `error_code`、`error_stage`；
   - 为统计、告警、自动重试提供结构化依据。

#### 验证建议

- 单测：mock `chatMessages` 连续返回 tool_call，最终仍无 final，断言 FAILED + errorCode=70010；
- 断言不存在"先 FAILED 后 COMPLETED"的双写。

---

### P0-3 SSE 超时与智能体取消脱节

#### 现象

- 智能体运行可能持续几分钟；
- `StreamHelper` 的 SSE emitter 固定 120 秒超时；
- 超时后前端收到「处理超时」，但后端运行没有停止。

#### 代码位置

`Constants.java:273`

```java
public static final long SSE_TIMEOUT_MS = 120_000L;
```

`StreamHelper.java` onTimeout：

```java
emitter.onTimeout(() -> {
    log.warn("SSE stream timeout after {}ms", Constants.SSE_TIMEOUT_MS);
    try {
        sendErrorFrame(emitter, "处理超时，请稍后重试");
        emitter.complete();
    } catch (Exception e) {
        log.warn("SSE timeout complete failed", e);
    }
});
```

#### 根因

- 超时是传输层概念，但智能体是长任务，两者没有建立"超时即取消"的契约；
- `onTimeout` 没有拿到 `cancelFlag` 或 `runId`，无法通知业务层。

#### 影响

- 超时后模型仍在被调用，持续消耗 token/额度；
- 后续 `onFrame` 抛 IOException，外层 catch 把本次运行标为 FAILED；
- 若此时在长工具调用中，记录可能长期停在 RUNNING；
- 用户重试会与仍在后台运行的旧任务并行，重复计费。

#### 可拓展方向

1. **按接口配置超时**
   - 智能体 SSE 单独设置 `agent.sse-timeout`（如 10–15 分钟）；
   - 普通工具保持 2 分钟；
   - 超时值由配置驱动，不写死在常量。

2. **Deadline 传播**
   - `run` 接收 `deadline`，循环每步检查 `now > deadline`；
   - LLM 与工具调用都传入剩余时间；
   - 超时统一抛 `AGENT_TIMEOUT`，由状态机落 FAILED。

3. **超时回调接入取消**
   - `onTimeout` 置 `cancelFlag`，并记录 `cancelReason=TIMEOUT`；
   - 循环退出后按原因写终态，而不是依赖下一次发送失败。

4. **心跳帧**
   - 长任务定期发送 `--- [心跳:...] ---`，避免网关/代理断开；
   - 前端可据此区分"服务端仍在跑"和"已断"。

#### 验证建议

- 用可控延迟的 mock LLM 模拟 150s 运行，断言超时后运行被取消、终态为 FAILED/TIMEOUT；
- 断言超时后不再发生工具调用。

---

### P0-4 首帧在 try 之外，且只捕获 Exception

#### 现象

- 运行记录创建后、首帧发送失败时，记录永久停在 RUNNING；
- `runningAgents` 中的取消标志永久泄漏；
- OOM 等 Error 不经过任何收尾。

#### 代码位置

`AgentServiceImpl.java:144-162`

```java
String runId = createRunRecord(userId, goal);
runningAgents.put(runId, cancelFlag);
onFrame.accept(frame(FRAME_RUN, runId));       // try 外
onFrame.accept(frame(FRAME_SESSION, ...));     // try 外
...
try {
    ...
} catch (Exception e) {
    ...
}
```

`updateRunRecord` 自身失败也只打日志（`:668`）。

#### 根因

- 资源创建和收尾边界不一致；
- 异常捕获类型过窄；
- 内存态资源没有 `finally` 兜底。

#### 影响

- 用户看到永远转圈的记录；
- 取消标志泄漏，长进程下内存缓慢增长；
- OOM 后无法区分"系统崩了"和"任务还在跑"。

#### 可拓展方向

1. **统一运行上下文（RunContext）**
   - 创建时注册，`try/finally` 中统一注销；
   - 内部管理 `runId`、`cancelFlag`、`deadline`、`steps`、`artifacts`；
   - 未来可挂 traceId、租约、心跳。

2. **捕获 Throwable 做最小收尾**
   - `catch (Throwable t)`：先尽力写 FAILED，再按类型重新抛出；
   - Error 场景至少保证记录不悬挂。

3. **运行租约 / 心跳**
   - `sys_agent_run` 增加 `heartbeat_at`、`owner_instance`；
   - 周期性任务回收超时未心跳的 RUNNING 记录；
   - 多实例部署时避免启动恢复误伤其他实例。

#### 验证建议

- 单测：mock `onFrame` 第一次调用抛异常，断言记录 FAILED 且 `runningAgents` 为空；
- 单测：模拟 `updateRunRecord` 抛异常，断言主流程不被二次异常掩盖。

---

## 五、P1 高危问题

### P1-1 工具历史记账与工具执行耦合

#### 现象

- `createAgentToolHistory` 在 try 之外；
- `completeHistory` 在 try 之内；
- 历史表写失败会导致工具被误判为失败。

#### 代码位置

`AgentToolCatalog.java`

```java
historyId = historyService.createAgentToolHistory(...); // :343，try 外
long start = ...;
try {
    ...
    historyService.completeHistory(historyId, ...);      // :363，try 内
    return result;
} catch (Exception e) {
    historyService.failHistory(historyId, e.getMessage());
    throw e;
}
```

#### 影响

- 历史 DB 抖动 → 明明成功的文件生成被判失败；
- 模型收到"工具执行失败"，可能重复调用，重复消耗；
- 产物已推送前端但状态失败，用户困惑。

#### 可拓展方向

1. **记账旁路化**
   - 历史写入改为 `try/catch` 包裹的旁路操作；
   - 主流程只关心工具结果，记账失败只告警。

2. **异步记账**
   - 历史写入投递到独立线程池/事件总线；
   - 为将来接入审计、埋点、计费留统一入口。

3. **统一 ToolExecutionResult**
   - 字段：`success`、`output`、`artifacts`、`errorCode`、`errorMsg`、`historyId`；
   - 历史失败不改变 `success`。

#### 验证建议

- 单测：mock `completeHistory` 抛异常，断言 `invoke` 仍返回成功结果；
- 单测：mock `createAgentToolHistory` 抛异常，断言工具仍被执行或明确返回"记账不可用"而非"工具失败"。

---

### P1-2 工具失败依赖字符串哨兵，可能生成 `null`

#### 现象

```java
catch (Exception e) {
    toolOutput = "工具执行失败：" + e.getMessage(); // getMessage 可能为 null
}
```

后续通过 `startsWith("工具执行失败")` 判断成功/失败。

#### 代码位置

`AgentServiceImpl.java:488-491`、`:505`、`resolveInput` 内同类判断。

#### 影响

- 模型看到「工具执行失败：null」；
- 工具正常输出若以该前缀开头会被误判失败；
- 失败类型不可结构化，无法按错误码重试或告警。

#### 可拓展方向

1. **结构化 ToolResult**
   - 增加 `success`、`errorCode`、`errorStage`、`retryable`；
   - 下游判断不再解析字符串。

2. **错误分类枚举**
   - `TOOL_NOT_FOUND`、`TOOL_ARG_INVALID`、`TOOL_TIMEOUT`、`TOOL_UPSTREAM_ERROR`、`TOOL_INTERNAL_ERROR`；
   - 不同类别对应不同回灌文案与重试策略。

3. **统一异常转换器**
   - 把 `BusinessException`、`IllegalArgumentException`、`RestClientException` 映射为工具错误分类；
   - 为未来接入更多工具提供统一兜底。

#### 验证建议

- 单测：工具抛 `RuntimeException(null)`，断言输出不是 "null"；
- 单测：工具正常输出以 "工具执行失败" 开头，断言仍被判成功。

---

### P1-3 失败收尾丢失步骤明细

#### 现象

异常路径调用：

```java
failRunRecord(runId, "运行中断：" + reason, new ArrayList<>(), start);
```

#### 代码位置

`AgentServiceImpl.java:227`

#### 影响

- 历史详情看不到已完成步骤；
- 无法判断失败前模型做了什么、工具返回了什么；
- 排障只能翻服务端日志。

#### 可拓展方向

1. **RunContext 持有 steps**
   - 异常时直接读取上下文中的步骤；
   - 与成功路径共用同一份数据。

2. **步骤增量落库**
   - 每步结束即写 `sys_agent_run.steps` 或独立 `sys_agent_run_step` 表；
   - 进程崩溃也能保留到最后一步。

3. **步骤事件化**
   - 每步产生 `StepEvent`，同时供 SSE、历史、审计、回放使用；
   - 为可视化时间线扩展打基础。

#### 验证建议

- 单测：构造两步后抛异常，断言失败记录 steps 长度为 2。

---

### P1-4 技能注册表静默降级

#### 现象

| 位置 | 行为 | 后果 |
|---|---|---|
| `SkillRegistry.java:227` `markUsed` | 空 catch | 使用次数丢失 |
| `SkillRegistry.java:239` `enabled` | 空 catch | DB 异常时所有技能被视为启用，管理员禁用失效 |
| `SkillRegistry.java:307` `get` | 空 catch | 静默回退文件正文，可能返回旧版本 |

#### 影响

- 运营侧的禁用/发布状态不可信；
- 用户可能拿到旧技能正文；
- 没有任何日志，线上无法发现。

#### 可拓展方向

1. **降级策略显式化**
   - 定义 `SkillSource { DB, FILE, CACHE }`；
   - 返回结果带来源，提示词中可注明"当前为文件版本"。

2. **缓存 + 失效**
   - 技能正文加本地缓存，DB 异常时用最近一次成功快照；
   - 比直接回退文件更可控。

3. **健康检查**
   - 技能库读取失败计入健康指标；
   - 管理端展示当前技能来源与版本。

#### 验证建议

- 单测：mock `skillMapper` 抛异常，断言 `get` 返回来源标记且记录 WARN；
- 单测：DB 禁用某技能后 `enabled` 不包含它。

---

### P1-5 画像异步任务与智能体运行共用线程池

#### 现象

`AgentProfileServiceImpl` 把画像更新提交到 `agentExecutor`，该池同时服务正式智能体运行：

- core 2 / max 4 / queue 20；
- 拒绝策略 AbortPolicy；
- 提交失败只打日志。

#### 影响

- 画像任务占用队列，可能挤掉真实运行；
- 用户看到「服务繁忙」，但队列里是低优先级画像任务；
- 画像更新失败静默，用户画像长期不更新。

#### 可拓展方向

1. **独立低优先级池**
   - `profileExecutor`（core 1 / max 1 / queue 100）；
   - 与主运行池隔离。

2. **任务分级**
   - 运行任务高优先级，画像/统计低优先级；
   - 未来可扩展到摘要、埋点、审计。

3. **可观测性**
   - 记录提交失败、执行失败、耗时；
   - 队列深度暴露为指标。

#### 验证建议

- 压测：并发 4 个运行 + 大量画像任务，断言运行不被拒绝；
- 单测：模拟池拒绝，断言有明确日志与降级。

---

### P1-6 非业务异常统一成「系统繁忙」

#### 现象

`StreamHelper.userMessageOf`：

```java
if (e instanceof BusinessException) return e.getMessage();
return ResultCode.SYSTEM_ERROR.getMessage();
```

`AiClient` 把 HTTP 失败、超时、空响应都包装成 RuntimeException。

#### 影响

- 前端 `agent.vue` 的「请求超时 / 模型服务不可用 / 网络异常」分类失效；
- 用户只看到「系统繁忙」；
- 无法区分"重试有用"和"重试无用"。

#### 可拓展方向

1. **异常到错误码的统一映射**
   - `AiClient` 抛 `AiServiceException(errorCode, retryable, cause)`；
   - StreamHelper 识别并输出对应文案。

2. **错误分类协议**
   - SSE ERROR 帧携带结构化字段：`code|stage|retryable|message`；
   - 前端按字段渲染，不再正则猜文案。

3. **文案映射表**
   - `ResultCode → 用户文案 → 前端分类 → 建议动作` 集中维护；
   - 新增错误码时只改一处。

#### 验证建议

- 单测：mock `AiClient` 抛超时异常，断言 SSE 帧包含"超时"与 retryable=true；
- 前端契约测试：解析 ERROR 帧字段。

---

### P1-7 取消检查点粒度过粗

#### 现象

取消只在每轮循环顶部检查：

```java
while (step < AGENT_MAX_STEPS) {
    if (cancelFlag.get()) { ... }
    ...
    aiClient.chatMessages(...);   // 期间不可取消
    ...
    catalog.invoke(...);          // 期间不可取消
}
```

#### 影响

- 用户在 LLM 调用或长工具执行中取消，要等调用结束才生效；
- 如果本轮模型直接返回 final，取消标志被忽略，运行仍标记完成；
- 长工具（转换/ASR 轮询）可能让取消失效数十秒到数分钟。

#### 可拓展方向

1. **取消令牌下沉**
   - `CancellationToken` 传入 LLM 客户端与工具执行器；
   - HTTP 客户端支持 abort，轮询工具每轮检查。

2. **阶段级检查**
   - LLM 返回后、工具调用前、工具返回后、final 前都检查取消。

3. **取消原因**
   - `USER` / `TIMEOUT` / `DISCONNECT`；
   - 终态与前端提示按原因区分。

#### 验证建议

- 单测：模型返回 final 前设置取消，断言不落 COMPLETED；
- 集成：长工具执行中取消，断言在可接受时间内停止。

---

## 六、P2 中危问题

### P2-1 静默 catch 清单

| 位置 | 行为 | 风险 | 可拓展方向 |
|---|---|---|---|
| `AgentToolCatalog:430` `failHistory` | 空 catch | 失败历史丢失 | 统一审计旁路，失败计数 |
| `AgentServiceImpl:1173` `appendHistoryFiles` | 解析失败返回原内容 | 历史附件信息缺失 | meta 解析器独立 + 版本化 |
| `AgentServiceImpl:1205` `buildUserMeta` | 序列化失败返回 null | 附件无法回放 | 统一 MetaCodec + 告警 |
| `AgentServiceImpl:1230` `buildAssistantMeta` | 序列化失败返回 null | 步骤/产物无法回放 | 同上 |
| `AgentServiceImpl:1040` 上下文压缩 | 只记录 message | 无堆栈，难排障 | 结构化日志 + 压缩指标 |
| `SkillRegistry:230` | 空 catch | 使用统计丢失 | 异步统计 |
| `SkillRegistry:242` | 空 catch | 禁用失效 | 见 P1-4 |
| `SkillRegistry:310` | 空 catch | 旧正文回退 | 见 P1-4 |
| `AgentProfileServiceImpl:224` | `catch ignored` | 手工键解析失败 | 配置校验 + 告警 |
| `AgentProfileServiceImpl:240` | 返回空 Map | 画像静默丢失 | 解析失败标记脏数据 |

### P2-2 附件静默跳过

#### 位置

`AgentController.toAttachments`

```java
if (f == null || f.getUrl() == null || f.getUrl().isBlank()) {
    continue;
}
```

#### 影响

- 用户以为附件已带上，模型实际没收到；
- `file_N` 编号可能出现空洞；
- 无任何提示。

#### 可拓展方向

- 返回结构化校验结果：`accepted` / `rejected[{index, reason}]`；
- 前端在上传阶段就拦截；
- 为未来附件类型、大小、数量策略统一扩展。

### P2-3 页数校验解析失败静默通过

#### 位置

`AgentServiceImpl.pageShortfall` / `pagesIn`

- 回执里没有「共 N 页」时返回 null，视为通过。

#### 影响

- 渲染器回执格式变化后，页数验收静默失效；
- 残稿可能流出。

#### 可拓展方向

- 回执改为结构化 JSON（页数、主题、文件 URL）；
- 校验器按字段读取；
- 解析失败按"验收不可用"告警，而不是默认通过。

### P2-4 运行记录落库失败无补偿

#### 位置

`AgentServiceImpl.updateRunRecord` / `cancelRunRecord`

```java
catch (Exception e) {
    log.warn("[agent] 运行记录落库失败 runId={}", runId, e);
}
```

#### 影响

- 记录可能永久 RUNNING；
- 启动恢复只能处理"进程重启"场景。

#### 可拓展方向

- 失败写入本地补偿队列，定时重试；
- 增加 `heartbeat_at`，定期扫描超时 RUNNING；
- 多实例下用 `owner_instance` 防误伤。

### P2-5 成功路径写 assistant 消息失败导致整轮失败

#### 位置

`AgentServiceImpl.run` 成功分支

```java
agentSessionService.appendMessage(session, "assistant", answer, meta);
```

#### 影响

- 答案已生成，但写消息失败 → 外层 catch 标 FAILED；
- 用户可能收不到答案；
- 会话上下文不完整。

#### 可拓展方向

- 消息写入与运行收尾解耦；
- 写入失败进入补偿队列；
- 为会话消息增加幂等键（runId + role）。

### P2-6 启动恢复只覆盖重启场景

#### 位置

`AgentRunRecovery`

- 只在启动时把 RUNNING 置 FAILED；
- 运行中进程内的悬挂记录没有周期回收。

#### 影响

- 超时/断连/工具卡死造成的 RUNNING 会一直存在；
- 多实例部署时启动恢复可能误伤其他实例正在跑的任务。

#### 可拓展方向

- 周期任务 + 心跳租约；
- `owner_instance` + `heartbeat_at`；
- 运行超时阈值可配置；
- 与批量任务的恢复框架统一。

---

## 七、横向可扩展设计建议

> 这一节不针对单个 bug，而是把上述问题收敛成可长期演进的机制。

### 7.1 统一错误模型

建议定义：

```java
class AgentError {
    String code;          // 70007 / 70010 / TOOL_TIMEOUT ...
    String stage;         // INPUT / SESSION / LLM / PARSE / TOOL / PERSIST / SSE
    String userMessage;   // 面向用户
    String internalMessage; // 仅日志
    boolean retryable;
    Throwable cause;
}
```

收益：

- 前后端共用一套分类；
- 统计、告警、重试策略都基于结构化字段；
- 新工具/新模型接入时只需映射到既有分类。

### 7.2 运行状态机

建议：

```text
PENDING → RUNNING → COMPLETED
                  → FAILED
                  → CANCELLED
                  → TIMEOUT（可扩展）
                  → PARTIAL（可扩展）
```

约束：

- 终态不可再写；
- 所有写入带 `WHERE status = RUNNING`；
- 收尾统一由 `RunFinisher` 完成；
- 记录 `error_code`、`error_stage`、`finished_at`。

### 7.3 运行上下文与租约

```java
RunContext {
    runId, userId, sessionId,
    cancelToken, deadline,
    steps, artifacts,
    traceId, ownerInstance, heartbeatAt
}
```

收益：

- try/finally 统一清理；
- 支持超时、取消、断连；
- 支持多实例与周期回收；
- 为分布式执行预留。

### 7.4 异常边界分层

建议明确四类边界：

| 边界 | 失败影响 | 处理原则 |
|---|---|---|
| 业务主流程 | 必须终止 | 记录终态 + 用户可读错误 |
| 工具执行 | 可回灌重试 | 结构化失败，不污染主状态 |
| 记账/审计/画像 | 不影响主流程 | 旁路、异步、可补偿 |
| 传输（SSE） | 影响交付 | 感知断连并取消运行 |

### 7.5 超时与重试策略

- LLM：连接超时、读超时、总 deadline 分开配置；
- 工具：按工具类型配置超时（转换、ASR、OCR、本地）；
- 重试：只对幂等且可重试错误自动重试；
- 熔断：连续上游失败触发短时熔断，避免雪崩；
- 所有阈值配置化，禁止散落常量。

### 7.6 可观测性

建议补充：

- `traceId`：一次运行贯穿 LLM、工具、DB、SSE；
- 结构化日志字段：`runId`、`step`、`stage`、`errorCode`、`duration`；
- 指标：运行成功率、各阶段耗时、工具失败率、超时率、取消率；
- 告警：RUNNING 超阈值、工具连续失败、SSE 断连率异常；
- 管理端：运行详情展示步骤时间线与错误分类。

### 7.7 测试矩阵

建议新增：

| 类型 | 用例 |
|---|---|
| 单元 | 取消终态、步数用尽终态、首帧失败、工具历史失败、空答案 |
| 契约 | SSE 帧格式、ERROR 帧字段、前端分类 |
| 集成 | 断连、超时、并发取消、DB 抖动 |
| 故障注入 | LLM 超时/500/空响应、工具异常、历史表不可写 |
| 回归 | 成功路径不因异常改造而改变行为 |

---

## 八、修复路线图

### 第一阶段：保证终态可信（P0）

1. 引入状态机/统一收尾器，终态只写一次；
2. 取消异常不再触发 `failRunRecord`；
3. 步数用尽只落一种终态；
4. 首帧移入 try，`finally` 清理运行上下文；
5. 智能体 SSE 超时独立配置，并在超时时置取消标志。

**验收**：取消= CANCELLED、步数用尽= FAILED 或有产物的明确成功、任何异常后无 RUNNING 悬挂。

### 第二阶段：隔离异常边界（P1）

1. 工具历史记账旁路化；
2. `ToolResult` 结构化成功/失败；
3. 失败收尾保留 steps；
4. 技能注册表降级显式化；
5. 画像任务独立线程池；
6. 异常到错误码的统一映射。

**验收**：历史/画像故障不影响工具与运行结果；用户能收到可分类错误。

### 第三阶段：可观测与自愈（P2）

1. 周期回收悬挂 RUNNING；
2. 心跳与租约；
3. traceId、指标、告警；
4. 补偿队列；
5. 故障注入测试与契约测试。

**验收**：线上可定位、可统计、可自愈；新增工具/模型无需重复造异常处理。

---

## 九、附录：关键代码位置索引

| 文件 | 关键位置 | 内容 |
|---|---|---|
| `agent/impl/AgentServiceImpl.java` | 145-151 | 运行记录与首帧（try 外） |
| 同上 | 163 | 主 try 起点 |
| 同上 | 222-229 | 外层兜底 catch |
| 同上 | 260-263 | 取消检查点 |
| 同上 | 488-491 | 工具异常转字符串 |
| 同上 | 538-576 | 步数用尽与终态覆盖 |
| 同上 | 608-622 | 取消收尾 |
| 同上 | 643-671 | 成功/失败收尾 |
| 同上 | 1173/1205/1230 | 静默 catch |
| `agent/AgentToolCatalog.java` | 343/363 | 工具历史创建/完成 |
| 同上 | 426-434 | 失败历史兜底 |
| `agent/skill/SkillRegistry.java` | 230/242/310 | 静默 catch |
| `service/impl/AgentProfileServiceImpl.java` | 139-149 | 异步提交 |
| 同上 | 224/240 | 静默解析 |
| `common/StreamHelper.java` | onTimeout / userMessageOf | 超时与错误文案 |
| `common/Constants.java` | 273 | SSE 120s 超时 |
| `config/ExecutorConfig.java` | agentExecutor | 核心 2 / 最大 4 / 队列 20 |
| `config/AgentRunRecovery.java` | run() | 启动恢复 |
| `controller/AgentController.java` | toAttachments | 附件静默跳过 |
| `sql/v1_2026_10_27_agent_run.sql` | 19-36 | 运行记录表结构 |

---

## 十、备注

- 本报告只做校验与分析，未修改任何代码。
- 报告中的行号基于 2026-12-01 工作区版本，后续改动后需重新定位。
- 若进入修复阶段，建议按规范一次只改一个模块，并在每个模块完成后补充对应异常路径测试。
- 校验期间工作区新增的「签名 URL 重签」逻辑（`AgentController.toAttachments` / `AgentServiceImpl.attachmentsFromMeta`）不在本轮异常矩阵内；若保留该改动，建议单独检查 `signUrl` 的空值、异常和过期处理。
