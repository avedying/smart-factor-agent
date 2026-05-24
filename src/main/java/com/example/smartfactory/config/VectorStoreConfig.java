package com.example.smartfactory.config;

import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.ollama.OllamaEmbeddingModel;
import dev.langchain4j.model.scoring.ScoringModel;
import dev.langchain4j.model.scoring.onnx.OnnxScoringModel;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.milvus.MilvusEmbeddingStore;
import io.milvus.v2.client.ConnectConfig;
import io.milvus.v2.client.MilvusClientV2;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class VectorStoreConfig {

    // 1. 配置 Ollama 的 bge-m3 向量化模型 (维持不变)
    @Bean
    public OllamaEmbeddingModel embeddingModel() {
        return OllamaEmbeddingModel.builder()
                .baseUrl("http://localhost:11434")
                .modelName("bge-m3")
                .build();
    }

    // 2. 新增：配置本地 ONNX 重排模型 (用于二次精排)
    @Bean
    public ScoringModel scoringModel() {
        // TODO: 请将下面的路径替换为你存放下载的 bge-reranker-v2-m3 文件的实际绝对路径
        String pathToModel = "E:\\agent\\smart-factory-agent\\model_fp16.onnx";
        String pathToTokenizer = "E:\\agent\\smart-factory-agent\\tokenizer.json";

        return new OnnxScoringModel(pathToModel, pathToTokenizer);
    }

    // 3. 新增：配置 Milvus V2 原生客户端 (用于底层混合检索)
    @Bean
    public MilvusClientV2 milvusClientV2() {
        ConnectConfig connectConfig = ConnectConfig.builder()
                .uri("https://in03-4b34bed6adf1491.serverless.ali-cn-hangzhou.cloud.zilliz.com.cn")
                // Zilliz Cloud 的 V2 SDK 鉴权通常使用 username:password 的 Token 格式
                .token("db_4b34bed6adf1491:Ts4(,.yj7fZN55B9")
                .build();
        return new MilvusClientV2(connectConfig);
    }

    // 4. 配置 Milvus 向量数据库连接 (用于 LangChain4j 常规数据写入)
    // --- 知识库 1：设备手册库 ---
    @Bean
    public EmbeddingStore<TextSegment> manualsEmbeddingStore() {
        return MilvusEmbeddingStore.builder()
                .uri("https://in03-4b34bed6adf1491.serverless.ali-cn-hangzhou.cloud.zilliz.com.cn")
                .username("db_4b34bed6adf1491")
                .password("Ts4(,.yj7fZN55B9")
                .collectionName("device_manuals")
                .databaseName("db_4b34bed6adf1491")
                .dimension(1024) // bge-m3 默认输出 1024 维
                .build();
    }

    // --- 知识库 2：历史经验/工单库 ---
    @Bean
    public EmbeddingStore<TextSegment> experienceEmbeddingStore() {
        return MilvusEmbeddingStore.builder()
                .uri("https://in03-4b34bed6adf1491.serverless.ali-cn-hangzhou.cloud.zilliz.com.cn")
                .username("db_4b34bed6adf1491")
                .password("Ts4(,.yj7fZN55B9")
                .collectionName("historical_experience")
                .databaseName("db_4b34bed6adf1491")
                .dimension(1024)
                .build();
    }
}