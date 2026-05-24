package com.example.smartfactory.graph;

import com.example.smartfactory.agents.AgentNodes;
import com.example.smartfactory.config.AgentProperties;
import com.example.smartfactory.tools.DynamicSkillRegistry;
import com.example.smartfactory.tools.ToolNode;
import org.bsc.langgraph4j.CompileConfig;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.StateGraph;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

import static org.bsc.langgraph4j.StateGraph.START;
import static org.bsc.langgraph4j.StateGraph.END;
import static org.bsc.langgraph4j.action.AsyncEdgeAction.edge_async;
import static org.bsc.langgraph4j.action.AsyncNodeAction.node_async;

@Configuration
public class WorkflowConfig {

    @Bean
    public CompiledGraph<AgentState> troubleshootingGraph(
            AgentNodes agentNodes,
            ToolNode toolNode,
            DynamicSkillRegistry skillRegistry, // 注入动态技能注册表
            AgentProperties agentProperties
    ) throws Exception {
        StateGraph<AgentState> workflow = new StateGraph<>(AgentState.SCHEMA, AgentState::new)
                // 1. 注册节点
                .addNode("planner", node_async(agentNodes::callPlannerNode))
                .addNode("worker", node_async(agentNodes::callWorkerNode))
                .addNode("tool_node", node_async(toolNode::callToolNode))
                .addNode("reviewer", node_async(agentNodes::callReviewerNode))
                // 【新增节点】
                // 模拟挂起等待人工（在真实的 LangGraph4j 中，这里可能直接阻断返回，等待外部 API 传入带审批结果的新 State 唤醒）
                .addNode("wait_for_human", node_async(agentNodes::callWaitForHumanNode))
                // 技能进化节点：处理拒绝意见并更新 Prompt
                .addNode("skill_evolution", node_async(agentNodes::callSkillEvolutionNode))

                // 2. 确定性静态边
                .addEdge(START, "planner")
                .addEdge("planner", "worker")
                .addEdge("tool_node", "worker")
                .addEdge("skill_evolution", "worker") // 进化完毕后，流回 Worker 重新思考

                // 3. 动态分支边
                // 【核心修改】Worker 结束后，判断是调工具，还是去审核
                .addConditionalEdges("worker",
                        edge_async(s -> {
                            if (!s.requiresToolCall()) return "REVIEW";

                            // 检查准备调用的技能是否为高危技能
                            String toolName = s.toolName().orElse("");
                            if (skillRegistry.isHighDangerSkill(toolName)) {
                                return "WAIT_FOR_HUMAN"; // 危险，拦截！
                            }
                            return "EXECUTE_TOOL"; // 安全，直接执行
                        }),
                        Map.of(
                                "EXECUTE_TOOL", "tool_node",
                                "WAIT_FOR_HUMAN", "wait_for_human",
                                "REVIEW", "reviewer"
                        )
                )

                // 【新增】等待人工节点结束后的分支
                .addConditionalEdges("wait_for_human",
                        edge_async(s -> {
                            if (s.humanApproved()) {
                                return "EXECUTE_TOOL"; // 同意，放行去执行
                            } else {
                                return "EVOLVE_SKILL"; // 拒绝，去进化
                            }
                        }),
                        Map.of(
                                "EXECUTE_TOOL", "tool_node",
                                "EVOLVE_SKILL", "skill_evolution"
                        )
                )
                // Reviewer 结束时判断流程大走向
                .addConditionalEdges("reviewer",
                        edge_async(s -> {
                            if (s.retryCount() >= agentProperties.getMaxRetries()) {
                                return "END"; // 死循环阻断
                            }
                            if (s.reviewPass()) {
                                if (s.currentStepIndex() < s.planSteps().size() - 1) {
                                    return "WORKER"; // 当前步骤通过，继续执行列表里的下一个任务
                                }
                                if (s.currentPhase() == Phase.DIAGNOSIS) {
                                    return "PLANNER"; // 诊断找出根本原因了，让 Planner 重新规划如何【修复】
                                }
                                // 所有计划都执行完了，并且当前处于解决阶段 -> 提交给人类复核
                                return "HUMAN_APPROVAL";
                            }
                            // 审核不通过被打回
                            return "WORKER";
                        }),
                        Map.of(
                                "WORKER", "worker",
                                "PLANNER", "planner",
                                "HUMAN_APPROVAL", "human_approval",
                                "END", END
                        )
                );

        return workflow.compile(CompileConfig.builder().recursionLimit(100).build());
    }
}