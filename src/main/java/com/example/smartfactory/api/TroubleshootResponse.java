package com.example.smartfactory.api;

import com.example.smartfactory.graph.Phase;

import java.util.List;

public class TroubleshootResponse {
    private String requestId;
    private Phase phase;
    private String rootCause;
    private List<String> stepSummaries;
    private boolean reviewPass;
    private int retryCount;

    public static TroubleshootResponse fromState(com.example.smartfactory.graph.AgentState state) {
        TroubleshootResponse r = new TroubleshootResponse();
        r.requestId = state.requestId();
        r.phase = state.currentPhase();
        r.rootCause = state.rootCause().orElse(null);
        r.stepSummaries = state.stepSummaries();
        r.reviewPass = state.reviewPass();
        r.retryCount = state.retryCount();
        return r;
    }

    public String getRequestId() {
        return requestId;
    }

    public Phase getPhase() {
        return phase;
    }

    public String getRootCause() {
        return rootCause;
    }

    public List<String> getStepSummaries() {
        return stepSummaries;
    }

    public boolean isReviewPass() {
        return reviewPass;
    }

    public int getRetryCount() {
        return retryCount;
    }
}

