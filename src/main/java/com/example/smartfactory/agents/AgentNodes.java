package com.example.smartfactory.agents;
import com.example.smartfactory.tools.DynamicSkillRegistry;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.agent.tool.ToolSpecifications;
import com.example.smartfactory.config.AgentProperties;
import com.example.smartfactory.graph.AgentState;
import com.example.smartfactory.graph.Phase;
import com.example.smartfactory.llm.LlmClient;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.input.Prompt;
import dev.langchain4j.model.input.PromptTemplate;
import dev.langchain4j.store.embedding.EmbeddingStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import dev.langchain4j.model.chat.ChatLanguageModel;
import java.util.*;
import com.example.smartfactory.tools.FactoryTools;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.output.Response;
@Component
public class AgentNodes {

    private final LlmClient llm;
    private final AgentProperties agentProperties;
    private final ObjectMapper objectMapper; // 引入 Jackson 进行严格的 JSON 解析
    private final ChatLanguageModel chatLanguageModel;
    private final EmbeddingStore<TextSegment> experienceStore;
    private final EmbeddingModel embeddingModel;
    private final DynamicSkillRegistry dynamicSkillRegistry;
    public AgentNodes(
            @Qualifier("experienceEmbeddingStore") EmbeddingStore<TextSegment> experienceStore,
            LlmClient llm, AgentProperties agentProperties, ObjectMapper objectMapper, ChatLanguageModel chatLanguageModel,EmbeddingModel embeddingModel,DynamicSkillRegistry dynamicSkillRegistry) {
        this.llm = llm;
        this.agentProperties = agentProperties;
        this.objectMapper = objectMapper;
        this.chatLanguageModel= chatLanguageModel;
        this.experienceStore =experienceStore;
        this.embeddingModel = embeddingModel;
        this.dynamicSkillRegistry=dynamicSkillRegistry;
    }

    // ==========================================
    // 1. Planner：强制输出 JSON 数组，替代脆弱的逗号分隔
    // ==========================================
    public Map<String, Object> callPlannerNode(AgentState state) {
        Phase phase = state.currentPhase();
        // 判断是否已经找到根本原因，如果找到了，自动切入解决（修复）阶段
        boolean shouldEnterResolution = phase == Phase.DIAGNOSIS && state.rootCause().filter(s -> !s.isBlank()).isPresent();
        if (shouldEnterResolution) {
            phase = Phase.RESOLUTION;
        }

        // 1. 动态获取当前 Worker 支持的所有工具描述 (完美解耦！)
        List<ToolSpecification> toolSpecs = dynamicSkillRegistry.getAvailableToolSpecs();
        StringBuilder availableToolsInfo = new StringBuilder();
        for (ToolSpecification spec : toolSpecs) {
            availableToolsInfo.append("- 【").append(spec.name()).append("】: ")
                    .append(spec.description()).append("\n");
        }

        String promptText;
        if (phase == Phase.DIAGNOSIS) {
            PromptTemplate template = PromptTemplate.from(
                    "你是一个高级工业排障专家。当前设备告警：{{alarm}}。\n" +
                            "你当前处于【诊断阶段】，需要收集信息定位根本原因。\n" +
                            "【重要约束】：你所规划的查询步骤，必须能通过以下我们的系统工具来实现，不要编造我们没有的能力：\n" +
                            "{{toolsInfo}}\n" +
                            "请将排障过程拆解为最多 {{maxSteps}} 个信息查询步骤。\n" +
                            "【严格要求】：只返回一个标准的 JSON 字符串数组，例如：[\"使用 searchOfficialManuals 查询过热原因\"]。不要输出任何 Markdown 标记块或解释文字。"
            );
            promptText = template.apply(Map.of(
                    "alarm", state.alarmInfo().orElse(""),
                    "toolsInfo", availableToolsInfo.toString(), // 注入真实能力边界
                    "maxSteps", String.valueOf(agentProperties.getPlanner().getMaxSteps())
            )).text();
        } else {
            PromptTemplate template = PromptTemplate.from(
                    "你是一个高级工业排障专家。当前设备告警：{{alarm}}。\n" +
                            "你当前处于【解决阶段】。经过排查，确认根本原因及建议为：【{{cause}}】。\n" +
                            "【重要约束】：你所规划的操作步骤，必须能通过以下我们的系统工具来实现，不要编造我们没有的能力：\n" +
                            "{{toolsInfo}}\n" +
                            "请将排障过程拆解为最多 {{maxSteps}} 个具体的操作执行步骤。\n" +
                            "【严格要求】：只返回一个标准的 JSON 字符串数组，例如：[\"使用 createMaintenanceTicket 创建维修工单\"]。不要输出任何 Markdown 标记块或解释文字。"
            );
            promptText = template.apply(Map.of(
                    "alarm", state.alarmInfo().orElse(""),
                    "cause", state.rootCause().orElse(""),
                    "toolsInfo", availableToolsInfo.toString(), // 注入真实能力边界
                    "maxSteps", String.valueOf(agentProperties.getPlanner().getMaxSteps())
            )).text();
        }

        // 2. 调用大模型生成计划 (Planner 依然只返回文本/JSON，不需要原生函数调用)
        String response = llm.generateText(promptText);
        List<String> steps;
        try {
            // 清理可能带有 ```json 的 Markdown 包装并解析
            String cleanJson = cleanLLMJson(response);
            steps = objectMapper.readValue(cleanJson, new TypeReference<List<String>>() {});
        } catch (Exception e) {
            // 工业级容错兜底：如果 LLM 彻底胡言乱语导致 JSON 解析失败，给出基础的安全步骤
            steps = phase == Phase.DIAGNOSIS
                    ? List.of("使用 searchOfficialManuals 查询官方手册", "使用 queryDeviceLogs 查询日志")
                    : List.of("使用 createMaintenanceTicket 派发维修工单");
        }

        // 3. 更新 AgentState
        Map<String, Object> updates = new HashMap<>();
        if (shouldEnterResolution) {
            updates.put(AgentState.CURRENT_PHASE, Phase.RESOLUTION);
        }
        updates.put("planSteps", new ArrayList<>(steps));
        updates.put("currentStepIndex", 0);
        updates.put("retryCount", 0);
        updates.put("reviewerCritique", null);

        return updates;
    }

    // 辅助工具：清理 LLM 输出时常带的 Markdown 标记（确保你类里有这个方法）
    private String cleanLLMJson(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            // 针对 Planner 期望的 JSON 数组结构做安全兜底
            return "[]";
        }
        return rawText.replaceAll("(?s)^```json\\s*", "")
                .replaceAll("(?s)```$", "")
                .trim();
    }

    // ==========================================
    // 2. Worker：真实 ReAct 循环，让大模型自己选工具并得出最终诊断结论
    // ==========================================
    public Map<String, Object> callWorkerNode(AgentState state) {
        String currentTask = state.planSteps().get(state.currentStepIndex());
        Map<String, Object> updates = new HashMap<>();
        if (state.toolExecutionResult().isEmpty() || state.toolExecutionResult().orElse("").isBlank()) {

            String prompt = String.format(
                    "排障任务：【%s】。告警：【%s】。\n请调用合适的工具获取信息。如果不需要调工具，请直接回复结论。",
                    currentTask, state.alarmInfo().orElse("")
            );

            // 核心魔法：从 FactoryTools 类中自动提取所有加了 @Tool 的方法定义
            List<ToolSpecification> toolSpecs = dynamicSkillRegistry.getAvailableToolSpecs();

            // 发送给大模型，附带工具清单
            Response<AiMessage> response = chatLanguageModel.generate(List.of(UserMessage.from(prompt)), toolSpecs);
            AiMessage aiMessage = response.content();

            // 检查大模型是否决定调用工具
            if (aiMessage.hasToolExecutionRequests()) {
                // 大模型决定调用工具！框架已经帮你把参数转化成了标准的 JSON
                dev.langchain4j.agent.tool.ToolExecutionRequest request = aiMessage.toolExecutionRequests().get(0);

                updates.put("requiresToolCall", true);
                updates.put("toolName", request.name()); // 例如："searchOfficialManuals"
                updates.put("toolInput", request.arguments()); // 例如：{"query": "台达变频器过载"}
                return updates;
            } else {
                // 大模型认为不需要调工具，直接给出了文本回答
                updates.put("requiresToolCall", false);
                updates.put("workerResult", aiMessage.text());
                return updates;
            }
        }

        // 分支 B：观察工具返回结果并总结 (Observe & Reason)
        String summaryPrompt = String.format(
                "任务：【%s】。\n工具返回的原始数据：【%s】。\n请提炼出有价值的信息总结（结论/证据/下一步）。",
                currentTask, state.toolExecutionResult().orElse("")
        );

        String finalSummary = llm.generateText(summaryPrompt);
        if (finalSummary == null || finalSummary.isBlank()) {
            finalSummary = "提取信息失败，需人工复核。";
        }

        updates.put("workerResult", finalSummary);
        updates.put("toolExecutionResult", null);
        updates.put("requiresToolCall", false);

        // 记录步骤总结到状态中
        List<String> stepSummaries = new ArrayList<>(state.stepSummaries());
        stepSummaries.add("[" + currentTask + "] " + finalSummary);
        updates.put("stepSummaries", stepSummaries);

        // ==========================================
        // 3. 动态根本原因诊断：替代硬编码，让 LLM 综合作出判断
        // ==========================================
        if (state.currentPhase() == Phase.DIAGNOSIS && state.currentStepIndex() == state.planSteps().size() - 1) {
            PromptTemplate diagTemplate = PromptTemplate.from(
                    "设备告警信息：【{{alarm}}】。\n" +
                            "以下是经过多次排查步骤后得出的详细执行记录：\n{{summaries}}\n" +
                            "作为工业级 AI，请根据上述综合证据，进行逻辑推理，精准定位设备的【根本原因】，并给出【修复方案】。" +
                            "直接输出最终诊断结论文字即可。"
            );
            Prompt diagPrompt = diagTemplate.apply(Map.of(
                    "alarm", state.alarmInfo().orElse(""),
                    "summaries", String.join("\n", stepSummaries)
            ));

            String actualRootCause = llm.generateText(diagPrompt.text());
            updates.put("rootCause", actualRootCause.trim());
        }

        return updates;
    }
    /**
     * 【新增】挂起等待人工审批节点
     * 提示：在标准的工业级实现中，这个节点通常不做实际计算，而是抛出一个“中断”异常，或者持久化状态。
     * 当车间主任在前端页面点击“同意”或“拒绝并留言”后，由外部 Controller 注入参数唤醒图谱。
     */
    public Map<String, Object> callWaitForHumanNode(AgentState state) {
        Map<String, Object> updates = new HashMap<>();
        System.out.println("⏸️ [系统拦截] 准备执行高危技能: " + state.toolName().orElse("") + "。等待人工审批...");

        // 标记为正在等待审批 (实际业务中，图会在这里暂停并序列化到数据库)
        updates.put(AgentState.PENDING_HUMAN_APPROVAL, true);

        // 【模拟逻辑】：假设这里外部 API 已经异步注入了审批结果
        // 为了跑通测试，你可以先硬编码模拟人工拒绝并给出了修改意见
        updates.put(AgentState.HUMAN_APPROVED, false);
        updates.put(AgentState.HUMAN_FEEDBACK, "水冷启动前，必须先查询水压传感器，若水压 < 0.5MPa，绝对禁止开启！");

        return updates;
    }
    /**
     * 技能进化节点 (利用 LLM 进行规则蒸馏)
     */
    public Map<String, Object> callSkillEvolutionNode(AgentState state) {
        String failedSkill = state.toolName().orElse("");
        String feedback = state.humanFeedback().orElse("");

        System.out.println("🧠 [触发进化] 正在使用大模型重构技能 [" + failedSkill + "] 的规则...");

        // 1. 从技能池获取该技能当前的旧规则
        String oldDescription = dynamicSkillRegistry.getSkillDescription(failedSkill);

        // 2. 构建 Prompt，让大模型执行“蒸馏与进化”
        dev.langchain4j.model.input.PromptTemplate template = dev.langchain4j.model.input.PromptTemplate.from(
                "你是一个工厂自动化系统的技能规则管理员。\n" +
                        "当前技能名称：【{{skillName}}】\n" +
                        "旧的技能描述和约束：【{{oldDesc}}】\n" +
                        "人类专家刚刚拦截了该技能的执行，并给出了新的修正意见：【{{feedback}}】\n" +
                        "请将人类的新意见完美融入旧描述中。要求：\n" +
                        "1. 修正与新意见冲突的旧规则；\n" +
                        "2. 剔除冗余，输出一段连贯、结构清晰的最新技能描述（包含功能说明和前置/后置约束）；\n" +
                        "3. 语气要严肃、严厉。只输出描述文本，不要回复其他废话。"
        );
        dev.langchain4j.model.input.Prompt prompt = template.apply(java.util.Map.of(
                "skillName", failedSkill,
                "oldDesc", oldDescription,
                "feedback", feedback
        ));

        // 3. 调用大模型，得到蒸馏后的干净规则
        String evolvedDescription = llm.generateText(prompt.text());
        System.out.println("✨ [大模型重构完成] 新规则为:\n" + evolvedDescription);

        // 4. 将最新规则写入底层的技能池
        dynamicSkillRegistry.updateSkillDescription(failedSkill, evolvedDescription);

        // 5. 清理状态，准备流回 Worker 重新决策
        Map<String, Object> updates = new HashMap<>();
        updates.put(AgentState.PENDING_HUMAN_APPROVAL, false);
        updates.put(AgentState.REQUIRES_TOOL_CALL, false); // 取消刚才那次失败的调用
        updates.put(AgentState.WORKER_RESULT, "前一次调用 [" + failedSkill + "] 被人类专家拦截，原因是：" + feedback + "。系统已学习新规则，请严格遵守新约束并重新评估排障方案。");

        return updates;
    }
    public Map<String, Object> callMemoryNode(AgentState state) {
        // 只有在成功找到根本原因，且流程准备结束时，才沉淀记忆
        if (state.rootCause().isPresent() && !state.rootCause().get().isBlank()) {

            // 1. 结构化提炼本次排障的完整上下文
            String memoryContent = String.format(
                    "【历史排障经验】\n故障告警：%s\n排查过程概要：%s\n根本原因与解决结论：%s\n记录时间：%s",
                    state.alarmInfo().orElse("未知告警"),
                    String.join(" -> ", state.stepSummaries()),
                    state.rootCause().get(),
                    java.time.LocalDateTime.now()
            );

            // 2. 调用大模型对长文本进行压缩和规范化（可选，但推荐，提高检索质量）
            String summarizationPrompt = "请将以下排障过程提炼成一份标准、简洁的工厂维修知识库条目：\n" + memoryContent;
            String standardMemory = llm.generateText(summarizationPrompt);

            // 3. 将新记忆向量化并存入 Milvus 经验库
            dev.langchain4j.data.segment.TextSegment segment = dev.langchain4j.data.segment.TextSegment.from(standardMemory);
            dev.langchain4j.data.embedding.Embedding embedding = embeddingModel.embed(segment).content();

            // 注意：这里需要通过构造函数把 experienceEmbeddingStore 注入到 AgentNodes 中
            experienceStore.add(embedding, segment);

            System.out.println("💾 [长期记忆已沉淀] 成功将本次排障经验写入知识库。");
        }

        return new java.util.HashMap<>(); // 状态无需改变，直接流向 END
    }
    public Map<String, Object> callReviewerNode(AgentState state) {
        String currentTask = state.planSteps().get(state.currentStepIndex());
        String workerOutput = state.<String>value(AgentState.WORKER_RESULT).orElse("");

        PromptTemplate template = PromptTemplate.from(
                "排障任务：【{{task}}】\n" +
                        "执行结果：【{{result}}】\n" +
                        "请判断该结果是否有效（如：是否拿到了实际数据，是否报错）。注意：如果工具（如 searchHistoricalExperience）反馈‘未找到相关数据’，这表示工厂确实没有相关历史案例，属于有效事实\n" +
                        "如果有效，严格回复：PASS: 无\n" +
                        "如果无效（如查询为空、参数错误），严格回复：FAIL: <告诉执行者应该怎么换个参数查>"
        );
        Prompt prompt = template.apply(Map.of("task", currentTask, "result", workerOutput));

        String reviewDecision = llm.generateText(prompt.text());
        if (reviewDecision == null || reviewDecision.isBlank()) {
            reviewDecision = "PASS: 无";
        }
        String normalized = reviewDecision.trim();

        boolean isPass = normalized.startsWith("PASS");

        Map<String, Object> updates = new HashMap<>();
        updates.put("reviewPass", isPass);

        if (isPass) {
            updates.put("currentStepIndex", state.currentStepIndex() + 1);
            updates.put("retryCount", 0);
            updates.put("reviewerCritique", null);
        } else {
            updates.put("retryCount", state.retryCount() + 1);
            String critique = normalized.replaceFirst("(?i)^FAIL\\s*:", "").trim();
            updates.put("reviewerCritique", critique.isBlank() ? "尝试使用不同的检索关键字重新执行工具。" : critique);
        }

        return updates;
    }
}