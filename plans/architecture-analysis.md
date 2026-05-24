# 智慧工厂自动化排障 Agent 架构分析

## 一、项目概览

这是一个基于 **Spring Boot 3.3 + LangGraph4j + LangChain4j** 构建的智能工厂自动化排障系统。系统接收设备告警信息，通过多角色 AI Agent 协作（Planner → Worker → Reviewer 循环），自动完成故障诊断和修复方案生成。

### 技术栈

| 层次 | 技术选型 |
|------|----------|
| 框架 | Spring Boot 3.3.9, Java 17 |
| Agent 编排 | LangGraph4j 1.8.10（状态图工作流引擎） |
| LLM 集成 | LangChain4j 0.35 + 火山方舟 Ark Responses API |
| 向量数据库 | Milvus/Zilliz Cloud（双路混合检索） |
| Embedding | Ollama bge-m3（1024维） + Python 微服务（稀疏向量） |
| Reranker | 本地 ONNX bge-reranker-v2-m3（交叉注意力精排） |
| 可观测性 | Spring AOP 切面日志 |

---

## 二、系统架构图

```mermaid
graph TB
    subgraph API Layer
        A[TroubleshootingController<br>/api/v1/troubleshoot]
        B[KnowledgeIngestionController<br>/api/knowledge/ingest-pdf]
    end

    subgraph Service Layer
        C[TroubleshootingService]
        D[FactoryKnowledgeService]
    end

    subgraph LangGraph4j Workflow Engine
        E[WorkflowConfig<br>StateGraph 编排]
        F[AgentState<br>共享状态上下文]
    end

    subgraph Agent Nodes
        G[Planner Node<br>任务规划]
        H[Worker Node<br>ReAct 执行]
        I[Reviewer Node<br>质量审核]
        J[ToolNode<br>工具路由执行]
        K[WaitForHuman Node<br>人工审批拦截]
        L[SkillEvolution Node<br>技能进化]
        M[Memory Node<br>经验沉淀]
    end

    subgraph External Services
        N[火山方舟 Ark<br>doubao-seed LLM]
        O[Milvus/Zilliz Cloud<br>向量数据库]
        P[Python Embed 微服务<br>bge-m3 双路向量化]
        Q[Ollama<br>本地 Embedding]
        R[ONNX Reranker<br>本地精排模型]
    end

    A --> C --> E
    E --> F
    F --> G & H & I & J & K & L & M
    H --> N
    G --> N
    I --> N
    J --> D
    D --> P
    D --> O
    D --> R
    B --> P
    B --> O
    M --> Q
    M --> O
```

---

## 三、核心工作流（状态图）

```mermaid
stateDiagram-v2
    [*] --> planner: START

    planner --> worker: 生成计划步骤

    worker --> tool_node: requiresToolCall=true AND 非高危
    worker --> wait_for_human: requiresToolCall=true AND 高危技能
    worker --> reviewer: requiresToolCall=false

    tool_node --> worker: 工具结果回传

    wait_for_human --> tool_node: 人工批准
    wait_for_human --> skill_evolution: 人工拒绝

    skill_evolution --> worker: 规则进化后重新决策

    reviewer --> worker: FAIL 且未超重试上限
    reviewer --> planner: PASS 且诊断阶段完成,切入解决阶段
    reviewer --> [*]: PASS 且解决阶段完成 OR 超重试上限
    reviewer --> worker: PASS 且还有下一步
```

---

## 四、分层架构详解

### 4.1 API 层

| 类 | 职责 |
|----|------|
| `TroubleshootingController` | 接收告警信息，触发排障工作流 |
| `KnowledgeIngestionController` | PDF 文档解析、切块、双路向量化后写入 Milvus |
| `MilvusTestController` | Milvus 连接测试 |

### 4.2 工作流编排层（Graph）

| 类 | 职责 |
|----|------|
| `WorkflowConfig` | 使用 LangGraph4j 的 StateGraph API 定义节点和边，编译为可执行图 |
| `AgentState` | 定义 18 个状态字段及其 Reducer 策略，作为节点间通信的共享上下文 |
| `Phase` | 枚举：DIAGNOSIS（诊断）/ RESOLUTION（解决） |

### 4.3 Agent 节点层

| 节点 | 角色 | 核心逻辑 |
|------|------|----------|
| `callPlannerNode` | 规划者 | 根据当前阶段和可用工具，让 LLM 生成 JSON 格式的步骤列表 |
| `callWorkerNode` | 执行者 | ReAct 模式：LLM 决定是否调用工具，或直接给出结论；最后一步触发根因诊断 |
| `callReviewerNode` | 审核者 | 判断 Worker 输出是否有效，PASS 则推进，FAIL 则打回重做 |
| `callWaitForHumanNode` | 人工拦截 | 高危操作前暂停，等待人工审批 |
| `callSkillEvolutionNode` | 技能进化 | 人工拒绝后，利用 LLM 蒸馏新规则更新技能描述 |
| `callMemoryNode` | 记忆沉淀 | 排障完成后，将经验向量化存入长期记忆库 |

### 4.4 工具层（Tools）

| 类 | 职责 |
|----|------|
| `FactoryTools` | 定义 6 个 @Tool 注解方法：手册检索、经验检索、日志查询、远程复位、传感器校准、工单创建、任务终结 |
| `ToolNode` | 工具路由器：根据 LLM 返回的 toolName 分发到对应 Java 方法 |
| `DynamicSkillRegistry` | 动态技能注册表：管理技能定义、危险等级判定、描述热更新 |

### 4.5 知识检索层（RAG）

`FactoryKnowledgeService` 实现了工业级的三阶段检索管线：

```
Query → Python微服务(bge-m3) → Dense + Sparse 双路向量
  ↓
Milvus HybridSearch（RRF 倒数排名融合）→ Top 15 召回
  ↓
ONNX CrossEncoder 精排 → 过滤 score > 0 → Top 3 返回给 Agent
```

### 4.6 LLM 集成层

| 类 | 职责 |
|----|------|
| `LlmClient` | 接口抽象，定义 `generateText` |
| `ArkResponsesLlmClient` | 火山方舟 Responses API 实现（RestClient 手动调用） |
| `MockLlmClient` | 离线测试用的确定性 Mock |
| `LlmConfig` | 配置 LangChain4j 的 `ChatLanguageModel`（OpenAI 兼容格式，用于原生 Function Calling） |

系统存在两套 LLM 调用路径：
1. **`LlmClient.generateText()`** — 用于 Planner/Reviewer/总结等纯文本生成场景
2. **`ChatLanguageModel.generate()`** — 用于 Worker 的原生 Function Calling（带 ToolSpecification）

### 4.7 可观测性层

`ExecutionTraceAspect` 通过 AOP 切面拦截：
- 所有 AgentNodes 和 ToolNode 方法：记录节点名称、耗时、输出数据
- LlmClient.generateText：记录 Prompt 内容、LLM 回复、调用耗时

---

## 五、关键设计模式

### 5.1 Plan-Execute-Review 循环
经典的多 Agent 协作模式，Planner 拆解任务 → Worker 逐步执行 → Reviewer 质量把关，形成闭环反馈。

### 5.2 ReAct（Reasoning + Acting）
Worker 节点让 LLM 自主决定是否需要调用工具，实现了「思考-行动-观察」的推理循环。

### 5.3 Human-in-the-Loop（HITL）
高危操作通过 `DynamicSkillRegistry.isHighDangerSkill()` 拦截，进入人工审批流程。

### 5.4 Skill Evolution（技能进化）
人工拒绝后，系统利用 LLM 将专家反馈蒸馏为新的技能规则，实现运行时自我进化。

### 5.5 双路混合检索 + 精排
Dense（语义泛化）+ Sparse（关键词精确）双路召回，RRF 融合后再用 CrossEncoder 精排，确保工业场景下的检索精度。

---

## 六、数据流向

```mermaid
sequenceDiagram
    participant User as 用户/设备
    participant API as Controller
    participant Svc as TroubleshootingService
    participant Graph as LangGraph4j
    participant Planner as Planner Node
    participant Worker as Worker Node
    participant Tool as ToolNode
    participant RAG as FactoryKnowledgeService
    participant LLM as 火山方舟 LLM
    participant Milvus as Milvus

    User->>API: POST /api/v1/troubleshoot
    API->>Svc: run alarmInfo
    Svc->>Graph: invoke with initial state
    Graph->>Planner: 生成排障计划
    Planner->>LLM: 请求拆解步骤
    LLM-->>Planner: JSON 步骤列表
    Graph->>Worker: 执行第一步
    Worker->>LLM: Function Calling 决策
    LLM-->>Worker: 调用 searchOfficialManuals
    Graph->>Tool: 路由到工具方法
    Tool->>RAG: searchManual
    RAG->>Milvus: 混合检索
    Milvus-->>RAG: 召回结果
    RAG-->>Tool: 精排后 Top3
    Tool-->>Graph: toolExecutionResult
    Graph->>Worker: 观察结果并总结
    Worker->>LLM: 提炼信息
    Graph->>Reviewer: 审核结果
    Reviewer->>LLM: 判断有效性
    Graph-->>API: 最终 AgentState
    API-->>User: TroubleshootResponse
```

---

## 七、项目优势与不足

### 优势
1. **架构清晰**：LangGraph4j 状态图让工作流可视化、可调试
2. **多角色协作**：Planner/Worker/Reviewer 分工明确，质量有保障
3. **工业级 RAG**：双路混合检索 + ONNX 精排，检索精度高
4. **自进化能力**：HITL + Skill Evolution 让系统能从人类反馈中学习
5. **可观测性**：AOP 切面提供全链路追踪
6. **离线可运行**：MockLlmClient 支持无外部依赖的本地测试

### 待改进点
1. **ToolNode 路由硬编码**：switch-case 路由需要手动维护，可改为反射或注册表模式
2. **人工审批为模拟**：`callWaitForHumanNode` 目前硬编码返回拒绝，需接入真实的异步审批机制
3. **WorkflowConfig 编译错误**：引用了 `human_approval` 节点但未注册
4. **缺少单元测试**：test 目录为空
5. **凭证硬编码**：application.yml 中包含真实 token 和数据库密码
6. **DynamicSkillRegistry 与 ToolNode 不一致**：技能注册表和实际工具路由是两套独立系统
7. **缺少错误恢复机制**：外部服务（Python 微服务、Milvus）不可用时缺乏优雅降级
