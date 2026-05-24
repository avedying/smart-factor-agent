package com.example.smartfactory.llm;

import org.springframework.stereotype.Component;

/**
 * Default offline-friendly model.
 * Produces deterministic outputs so the graph can be executed without external services.
 */
public class MockLlmClient implements LlmClient {

    @Override
    public String generateText(String prompt) {
        if (prompt.contains("诊断阶段") && prompt.contains("用逗号分隔")) {
            return "查询历史工单,查询故障码手册";
        }
        if (prompt.contains("解决阶段") && prompt.contains("用逗号分隔")) {
            return "开启备用水冷系统,派单维修风扇";
        }
        if (prompt.contains("请判断该结果是否有效推进")) {
            // Default: pass to allow the demo to complete.
            return "PASS: 无";
        }
        return "OK";
    }
}

