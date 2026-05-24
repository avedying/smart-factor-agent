package com.example.smartfactory.tools;

import dev.langchain4j.agent.tool.ToolSpecification;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class DynamicSkillRegistry {

    // 模拟数据库：存储真实的 Skill 认知层和配置
    // 在真实生产中，这些数据应该存在 MySQL 或 Redis 中，由管理员配置
    private final Map<String, SkillDefinition> skillStore = new ConcurrentHashMap<>();

    public DynamicSkillRegistry() {
        // 初始化一些默认 Skill
        skillStore.put("executeRemoteReset", new SkillDefinition(
                "executeRemoteReset",
                "对设备控制系统执行远程软件复位。可用于清除瞬时干扰。",
                "LOW"
        ));
        skillStore.put("turnOnWaterCooling", new SkillDefinition(
                "turnOnWaterCooling",
                "【危险操作】开启物理水冷降温。前置约束：必须确认水压传感器正常。", // 初始认知
                "HIGH" // 危险等级
        ));
    }

    /**
     * 动态生成给大模型看的工具说明书 (ToolSpecifications)
     */
    public List<ToolSpecification> getAvailableToolSpecs() {
        List<ToolSpecification> specs = new ArrayList<>();
        for (SkillDefinition skill : skillStore.values()) {
            specs.add(ToolSpecification.builder()
                    .name(skill.getName())
                    .description(skill.getDescription())
                    // 此处省略了动态构造 JSON Schema 的代码（可利用 Jackson 动态构建参数规范）
                    .build());
        }
        return specs;
    }
    // 新增：供进化节点获取旧规则
    public String getSkillDescription(String skillName) {
        SkillDefinition skill = skillStore.get(skillName);
        return skill != null ? skill.getDescription() : "";
    }
    /**
     * 核心进化逻辑：利用大模型整理好的规则更新 Skill 的描述
     */
    public void updateSkillDescription(String skillName, String newDescription) {
        SkillDefinition skill = skillStore.get(skillName);
        if (skill != null) {
            skill.setDescription(newDescription); // 直接覆盖为大模型整理好的新文本
            skillStore.put(skillName, skill);
            System.out.println("💾 [技能库已更新] " + skillName + " 已持久化最新规则。");
        }
    }

    public boolean isHighDangerSkill(String skillName) {
        SkillDefinition skill = skillStore.get(skillName);
        return skill != null && "HIGH".equals(skill.getDangerLevel());
    }

    // 内部类：Skill 定义实体
    public static class SkillDefinition {
        private String name;
        private String description;
        private String dangerLevel;

        public SkillDefinition(String name, String description, String dangerLevel) {
            this.name = name;
            this.description = description;
            this.dangerLevel = dangerLevel;
        }
        public String getName() { return name; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public String getDangerLevel() { return dangerLevel; }
    }
}