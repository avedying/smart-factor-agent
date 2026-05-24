package com.example.smartfactory.graph;

import org.bsc.langgraph4j.state.Channel;
import org.bsc.langgraph4j.state.Channels;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 具体流程：
 * Worker 会向 LangGraph 引擎发送一个更新请求：{"retryCount": 1}。
 * 引擎收到请求后，去**不可变的图纸（SCHEMA）**里查一下规则：“哦，retryCount 的规则是直接覆盖”。
 * 然后，引擎去修改那个真实的、可变的运行时 Map，把里面的值从 0 变成 1。
 *
 * 智能体状态类 (AgentState)
 * 在 LangGraph 工作流中，作为上下文对象在各个节点 (Planner, Worker, Reviewer, Tool) 之间流转。
 * 各个 AI 角色通过读写这个状态来实现数据共享和通信。
 */
public class AgentState extends org.bsc.langgraph4j.state.AgentState {

    // ==========================================
    // 状态键名定义 (Constants)
    // 使用静态常量避免硬编码，代表了故障排查流程中需要记录的各种信息
    // ==========================================
    public static final String REQUEST_ID = "requestId";                   // 唯一请求ID
    public static final String CURRENT_PHASE = "currentPhase";             // 当前所处的大阶段（如：DIAGNOSIS 诊断，REPAIR 修复）
    public static final String ROOT_CAUSE = "rootCause";                   // 诊断出的故障根本原因
    public static final String ALARM_INFO = "alarmInfo";                   // 原始的机器报警信息
    public static final String PLAN_STEPS = "planSteps";                   // Planner 生成的具体执行步骤列表
    public static final String CURRENT_STEP_INDEX = "currentStepIndex";    // 当前正在执行到了第几步 (列表索引)
    public static final String WORKER_RESULT = "workerResult";             // Worker (执行者) 当前步骤的输出结果
    public static final String RETRY_COUNT = "retryCount";                 // 错误重试次数，用于防止陷入死循环
    public static final String REVIEW_PASS = "reviewPass";                 // Reviewer (审核者) 判定当前步骤是否通过
    public static final String REVIEWER_CRITIQUE = "reviewerCritique";     // Reviewer 给出的批评、建议或打回重做的原因
    public static final String REQUIRES_TOOL_CALL = "requiresToolCall";    // 标识 Worker 当前是否需要调用外部工具
    public static final String TOOL_EXECUTION_RESULT = "toolExecutionResult"; // 外部工具执行后返回的真实数据结果
    public static final String TOOL_NAME = "toolName";                     // 需要调用的目标工具名称
    public static final String TOOL_INPUT = "toolInput";                   // 传递给目标工具的入参
    public static final String STEP_SUMMARIES = "stepSummaries";           // 已完成步骤的总结列表
    // ==========================================
    // 新增：Skill 动态调用与人工审批 (HITL) 相关状态
    // ==========================================
    public static final String TARGET_SKILL_NAME = "targetSkillName";       // 准备调用的危险技能名称
    public static final String TARGET_SKILL_INPUT = "targetSkillInput";     // 准备传递给该技能的参数
    public static final String PENDING_HUMAN_APPROVAL = "pendingHumanApproval"; // 是否正在等待人工审批
    public static final String HUMAN_APPROVED = "humanApproved";            // 人工是否同意执行
    public static final String HUMAN_FEEDBACK = "humanFeedback";            // 人工拒绝时的修改意见（用于进化）
    // ==========================================
    // 状态架构定义 (Schema & Channels)
    // 定义了每个字段如何被更新 (Reducer 机制) 以及它们的初始默认值
    // ==========================================
    // 注意：这里的 Reducer 统一使用的是 (a, b) -> b，即“新值覆盖旧值”策略。
    public static final Map<String, Channel<?>> SCHEMA = Map.ofEntries(
            // 请求ID：如果未提供，默认生成一个随机 UUID
            Map.entry(REQUEST_ID, Channels.base((a, b) -> b, () -> UUID.randomUUID().toString())),
            // 当前阶段：默认从“诊断” (Phase.DIAGNOSIS) 开始
            Map.entry(CURRENT_PHASE, Channels.base((a, b) -> b, () -> Phase.DIAGNOSIS)),
            // 根本原因：无初始值提供者，初始为 null
            Map.entry(ROOT_CAUSE, Channels.base((a, b) -> b)),
            // 报警信息：通常在流程启动(START)时由外部直接传入
            Map.entry(ALARM_INFO, Channels.base((a, b) -> b)),
            // 计划步骤列表：默认初始化为空列表 ArrayList，防止 NullPointerException
            Map.entry(PLAN_STEPS, Channels.base((a, b) -> b, ArrayList::new)),
            // 当前步骤索引：默认从 0 (第一步) 开始
            Map.entry(CURRENT_STEP_INDEX, Channels.base((a, b) -> b, () -> 0)),
            // Worker 结果：无初始值
            Map.entry(WORKER_RESULT, Channels.base((a, b) -> b)),
            // 重试次数：默认从 0 开始计算
            Map.entry(RETRY_COUNT, Channels.base((a, b) -> b, () -> 0)),
            // 审核是否通过：默认 false
            Map.entry(REVIEW_PASS, Channels.base((a, b) -> b, () -> false)),
            // 审核意见：无初始值
            Map.entry(REVIEWER_CRITIQUE, Channels.base((a, b) -> b)),
            // 是否需要调工具：默认 false
            Map.entry(REQUIRES_TOOL_CALL, Channels.base((a, b) -> b, () -> false)),
            // 工具执行结果、名称、入参：无初始值
            Map.entry(TOOL_EXECUTION_RESULT, Channels.base((a, b) -> b)),
            Map.entry(TOOL_NAME, Channels.base((a, b) -> b)),
            Map.entry(TOOL_INPUT, Channels.base((a, b) -> b)),
            // 步骤总结列表：默认初始化为空列表
            Map.entry(STEP_SUMMARIES, Channels.<List<String>>base((a, b) -> {
                // 第一步：先转为原始 List，再转为 List<String> (跳过编译器的严格检查)
                List<String> oldList = (List<String>) (List) a;
                List<String> newList = (List<String>) (List) b;
                // 第二步：防御性编程，防止初始值为 null
                List<String> result = new ArrayList<>(oldList != null ? oldList : List.of());
                if (newList != null) {
                    result.addAll(newList);
                }
                return result;
            }, ArrayList::new)),
            // 在 SCHEMA 中追加这些字段的 Reducer (覆盖策略)
            /* 追加到 SCHEMA 的 Map.ofEntries 中 */
            Map.entry(TARGET_SKILL_NAME, Channels.base((a, b) -> b)),
            Map.entry(TARGET_SKILL_INPUT, Channels.base((a, b) -> b)),
            Map.entry(PENDING_HUMAN_APPROVAL, Channels.base((a, b) -> b, () -> false)),
            Map.entry(HUMAN_APPROVED, Channels.base((a, b) -> b, () -> false)),
            Map.entry(HUMAN_FEEDBACK, Channels.base((a, b) -> b))
    );

    /**
     * 构造函数
     * @param initData 图启动时传入的初始数据集合 (例如传入包含 ALARM_INFO 的 Map)
     */
    public AgentState(Map<String, Object> initData) {
        super(initData);
    }

    // ==========================================
    // 快捷获取方法 (Getters)
    // 封装了对底层 Map 的安全读取，处理了空值情况 (Optional) 和默认值兜底
    // ==========================================

    public String requestId() {
        return this.<String>value(REQUEST_ID).orElse(null);
    }

    public Phase currentPhase() {
        return this.<Phase>value(CURRENT_PHASE).orElse(Phase.DIAGNOSIS);
    }

    // 对于在流程早期可能为空的值，使用 Optional 返回，强制调用方进行判空处理，防止报错
    public Optional<String> rootCause() {
        return this.<String>value(ROOT_CAUSE);
    }

    public Optional<String> alarmInfo() {
        return this.<String>value(ALARM_INFO);
    }

    @SuppressWarnings("unchecked")
    public List<String> planSteps() {
        return (List<String>) value(PLAN_STEPS).orElse(List.of());
    }

    public int currentStepIndex() {
        return this.<Integer>value(CURRENT_STEP_INDEX).orElse(0); // 兜底返回 0
    }

    public int retryCount() {
        return this.<Integer>value(RETRY_COUNT).orElse(0); // 兜底返回 0
    }

    public boolean reviewPass() {
        return this.<Boolean>value(REVIEW_PASS).orElse(false);
    }

    public Optional<String> reviewerCritique() {
        return this.<String>value(REVIEWER_CRITIQUE);
    }

    public boolean requiresToolCall() {
        return this.<Boolean>value(REQUIRES_TOOL_CALL).orElse(false);
    }

    public Optional<String> toolExecutionResult() {
        return this.<String>value(TOOL_EXECUTION_RESULT);
    }

    public Optional<String> toolName() {
        return this.<String>value(TOOL_NAME);
    }

    public Optional<String> toolInput() {
        return this.<String>value(TOOL_INPUT);
    }

    @SuppressWarnings("unchecked")
    public List<String> stepSummaries() {
        return (List<String>) value(STEP_SUMMARIES).orElse(List.of());
    }
    //skill与人工审批
    public Optional<String> targetSkillName() { return this.<String>value(TARGET_SKILL_NAME); }
    public Optional<String> targetSkillInput() { return this.<String>value(TARGET_SKILL_INPUT); }
    public boolean pendingHumanApproval() { return this.<Boolean>value(PENDING_HUMAN_APPROVAL).orElse(false); }
    public boolean humanApproved() { return this.<Boolean>value(HUMAN_APPROVED).orElse(false); }
    public Optional<String> humanFeedback() { return this.<String>value(HUMAN_FEEDBACK); }
}