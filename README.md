# 智慧工厂自动化排障 Agent（Spring Boot）

技术栈：LangGraph4j +（可扩展 RAG/Milvus）+ AOP 可观测。

## 1) 运行（默认离线可跑）

```bash
cd E:\agent\smart-factory-agent
mvn spring-boot:run
```

接口：

```bash
curl -X POST http://localhost:8080/api/v1/troubleshoot ^
  -H "Content-Type: application/json" ^
  -d "{\"alarmInfo\":\"【报警】设备 M-301, 故障码 ERR-VFD-7X99\"}"
```

## 2) 切换到火山方舟 Ark（responses API）

本项目已内置 `responses` 形态的文本调用（对应你提供的 curl 格式，走 `input_text`）。

**请不要把 Bearer Token 写进代码/仓库**，建议使用环境变量：

```bash
setx ARK_BEARER_TOKEN "你的真实token"
```

然后在 `src/main/resources/application.yml` 中改：

```yml
agent:
  llm:
    provider: ark
```

## 3) 可观测

已通过 AOP 对节点与 LLM 调用做了耗时/提示词长度的日志打点（后续可扩展 token、TTFT、链路 traceId 等）。

