package com.example.smartfactory.tools;

import com.example.smartfactory.graph.AgentState;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

@Component
public class ToolNode {

    private final FactoryTools factoryTools;
    private final ObjectMapper objectMapper;

    public ToolNode(FactoryTools factoryTools, ObjectMapper objectMapper) {
        this.factoryTools = factoryTools;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> callToolNode(AgentState state) {
        String toolName = state.toolName().orElse("");
        String argumentsJson = state.toolInput().orElse("{}");
        String result;

        try {
            // 解析大模型原生返回的 JSON 参数
            JsonNode args = objectMapper.readTree(argumentsJson);

            // 根据方法名路由到真实的 Java 方法
            result = switch (toolName) {
                case "searchOfficialManuals" ->
                        factoryTools.searchOfficialManuals(args.has("query") ? args.get("query").asText() : "");

                case "queryDeviceLogs" ->
                        factoryTools.queryDeviceLogs(
                                args.has("deviceId") ? args.get("deviceId").asText() : "",
                                args.has("limit") ? args.get("limit").asInt() : 10
                        );

                case "searchHistoricalExperience" ->
                        factoryTools.searchHistoricalExperience(args.has("issueDescription") ? args.get("issueDescription").asText() : "");

                default -> "错误：未找到名为 [" + toolName + "] 的注册工具。";
            };
        } catch (Exception e) {
            result = "工具执行引发异常: " + e.getMessage();
        }

        Map<String, Object> updates = new HashMap<>();
        updates.put("toolExecutionResult", result);
        updates.put("requiresToolCall", false);
        return updates;
    }
}