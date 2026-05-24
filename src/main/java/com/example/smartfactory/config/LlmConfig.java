package com.example.smartfactory.config;
import com.example.smartfactory.llm.ArkProperties;
import dev.langchain4j.model.chat.ChatLanguageModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class LlmConfig {

    @Bean
    public ChatLanguageModel chatLanguageModel(ArkProperties props) {
        return OpenAiChatModel.builder()
                .baseUrl("https://ark.cn-beijing.volces.com/api/v3") // 火山引擎标准 API 地址
                .apiKey(props.getBearerToken()) // 使用你之前配置的 API Key
                .modelName(props.getModel())    // 这里填入推理接入点 ID，例如 ep-2024...
                .logRequests(true)              // 开启日志，方便观察原生工具调用的 JSON 交互
                .logResponses(true)
                .build();
    }
}