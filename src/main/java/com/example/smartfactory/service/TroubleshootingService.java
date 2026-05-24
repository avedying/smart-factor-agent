package com.example.smartfactory.service;

import com.example.smartfactory.graph.AgentState;
import com.example.smartfactory.graph.Phase;
import org.bsc.langgraph4j.CompiledGraph;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class TroubleshootingService {

    private final CompiledGraph<AgentState> graph;

    public TroubleshootingService(CompiledGraph<AgentState> graph) {
        this.graph = graph;
    }

    public AgentState run(String alarmInfo) {
        Map<String, Object> init = Map.of(
                AgentState.ALARM_INFO, alarmInfo,
                AgentState.CURRENT_PHASE, Phase.DIAGNOSIS,
                AgentState.CURRENT_STEP_INDEX, 0,
                AgentState.RETRY_COUNT, 0
        );
        return graph.invoke(init)
                .orElseThrow(() -> new IllegalStateException("Graph finished without returning state"));
    }
}

