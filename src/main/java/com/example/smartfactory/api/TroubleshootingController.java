package com.example.smartfactory.api;

import com.example.smartfactory.graph.AgentState;
import com.example.smartfactory.service.TroubleshootingService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class TroubleshootingController {

    private final TroubleshootingService troubleshootingService;

    public TroubleshootingController(TroubleshootingService troubleshootingService) {
        this.troubleshootingService = troubleshootingService;
    }

    @PostMapping("/troubleshoot")
    public TroubleshootResponse troubleshoot(@Valid @RequestBody TroubleshootRequest request) {
        System.out.println(request.getAlarmInfo());
        AgentState finalState = troubleshootingService.run(request.getAlarmInfo());
        return TroubleshootResponse.fromState(finalState);
    }
}

