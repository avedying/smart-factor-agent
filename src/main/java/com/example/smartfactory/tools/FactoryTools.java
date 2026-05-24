package com.example.smartfactory.tools;

import com.example.smartfactory.service.FactoryKnowledgeService;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingStore;
import org.springframework.stereotype.Component;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingSearchResult;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Qualifier;
@Component
public class FactoryTools {

    // 只需要注入 Service 即可，完全不需要知道 Milvus 的存在
    private final FactoryKnowledgeService knowledgeService;

    public FactoryTools(FactoryKnowledgeService knowledgeService) {
        this.knowledgeService = knowledgeService;
    }

    @Tool("检索官方设备维修手册、使用说明书和故障码官方释义（知识库查询）。")
    public String searchOfficialManuals(@P("搜索关键词") String query) {
        // 工具层只负责暴露给大模型，具体执行交给业务层
        return knowledgeService.searchManual(query);
    }

    @Tool("查询工厂过去的历史维修记录和专家经验（长期记忆查询）。")
    public String searchHistoricalExperience(@P("历史故障现象或设备型号") String issueDescription) {
        return knowledgeService.searchExperience(issueDescription);
    }
    /**
     * 工具 2：设备日志查询（模拟）
     * 注意参数的强类型约束，大模型会自动把它的理解转化为具体的设备ID和时间
     */
    /**
     * 工具：查询设备遥测日志 (针对 208 故障码优化)
     */
    @Tool("查询指定设备在特定时间段内的运行日志和遥测数据（电压、传感器状态、警报等）。")
    public String queryDeviceLogs(
            @P("设备编号，例如 'M-301'") String deviceId,
            @P("查询的日志行数") int limit
    ) {
        System.out.println("🔧 [原生工具被调用] 查询设备日志: " + deviceId);

        // 模拟 208 故障：电压持续满偏导致逻辑锁死
        return String.format(
                "【遥测系统返回】设备 %s 近期关键数据流：\n" +
                        "09:55:20 - [INFO] 姿态控制正常。Y轴水平传感器电压：2.45V\n" +
                        "10:02:10 - [WARN] 信号扰动。Y轴水平传感器电压跳变至 3.8V，持续 200ms 后恢复\n" +
                        "10:08:14 - [CRITICAL] 突发电气异常！Y轴水平传感器输入信号持续保持 5.0V (High Rail Limit)\n" +
                        "10:08:15 - [ERROR] 控制器判定：水平传感器信号超出安全公差上限\n" +
                        "10:08:15 - [ERROR] 系统生成故障代码 '208' (Tilt Sensor Y-Axis Limit)\n" +
                        "10:08:16 - [INFO] 保护锁定：第一臂杆上升/伸展指令已被系统拒绝，声光报警器启动",
                deviceId
        );
    }

    /**
     * 解决阶段工具 1：远程系统复位
     */
    @Tool("对设备控制系统执行远程软件复位（Soft Reset）。适用于清除由于瞬时干扰产生的逻辑锁死。")
    public String executeRemoteReset(@P("设备编号") String deviceId) {
        System.out.println("⚡ [执行动作] 远程复位设备: " + deviceId);
        return String.format("【操作结果】设备 %s 远程复位指令发送成功。系统正在重启... 重启完成。当前状态：故障代码 208 依然存在，硬件故障未消除。", deviceId);
    }

    /**
     * 解决阶段工具 2：传感器在线校准
     */
    @Tool("尝试对指定的传感器进行在线自动校准。")
    public String calibrateSensor(@P("设备编号") String deviceId, @P("传感器名称，例如 'Y轴水平传感器'") String sensorName) {
        System.out.println("⚖️ [执行动作] 校准传感器: " + sensorName + " 于设备 " + deviceId);
        return String.format("【操作结果】设备 %s 的 %s 校准失败。原因：输入电压持续为 5.0V，超出校准补偿范围，请检查物理接线或更换硬件。", deviceId, sensorName);
    }
    /**
     * 工具 4：执行动作工具（改变现实世界）
     */
    @Tool("创建维修工单并派发给现场工程师。必须在排查出明确结论后才能调用！")
    public String createMaintenanceTicket(
            @P("设备编号") String deviceId,
            @P("详细的维修建议和排查结论") String maintenanceAdvice
    ) {
        System.out.println("🔧 [原生工具被调用] 正在创建工单...");
        return "工单创建成功！单号: WO-" + System.currentTimeMillis() + "，已下发给机电维修组。派单建议：" + maintenanceAdvice;
    }
    @Tool("当故障已被修复，或已尝试所有远程手段仍无效需人工干预时，结束任务并反馈最终状态。")
    public String finalizeIncident(
            @P("处理结论：已修复/需人工现场处理") String status,
            @P("给现场工程师的详细交代") String advice
    ) {
        return String.format("【任务终结】状态：%s。建议：%s", status, advice);
    }
}