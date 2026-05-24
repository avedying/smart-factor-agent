package com.example.smartfactory.api;

import jakarta.validation.constraints.NotBlank;

public class TroubleshootRequest {
    @NotBlank
    private String alarmInfo;

    public String getAlarmInfo() {
        return alarmInfo;
    }

    public void setAlarmInfo(String alarmInfo) {
        this.alarmInfo = alarmInfo;
    }
}

