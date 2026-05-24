package com.example.smartfactory.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.loader.FileSystemDocumentLoader;
import dev.langchain4j.data.document.parser.apache.pdfbox.ApachePdfBoxDocumentParser;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.segment.TextSegment;
import io.milvus.v2.client.MilvusClientV2;
import io.milvus.v2.service.vector.request.InsertReq;
import io.milvus.v2.service.vector.request.data.SparseFloatVec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestTemplate;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

@RestController
public class KnowledgeIngestionController {

    private final MilvusClientV2 milvusClient;
    private final RestTemplate restTemplate = new RestTemplate(); // 用于调用 Python 微服务
    private final Gson gson = new Gson(); // Milvus V2 官方推荐使用 Gson 组装数据

    @Value("${milvus.manuals.collection:device_manuals}")
    private String manualsCollection;

    private final String PYTHON_EMBED_URL = "http://localhost:8000/embed";

    // 注入我们自己配置的原生 Milvus 客户端
    public KnowledgeIngestionController(MilvusClientV2 milvusClient) {
        this.milvusClient = milvusClient;
    }

    @PostMapping("/api/knowledge/ingest-pdf")
    public String ingestPdf() {
        try {
            Path pdfPath = Paths.get("218700CS.pdf");
            Document document = FileSystemDocumentLoader.loadDocument(pdfPath, new ApachePdfBoxDocumentParser());
            // 文档切块
            List<TextSegment> segments = DocumentSplitters.recursive(500, 50).split(document);

            int batchSize = 50;
            int totalSegments = segments.size();
            System.out.println("🚀 开始双路向量化任务，总块数：" + totalSegments);

            for (int i = 0; i < totalSegments; i += batchSize) {
                int end = Math.min(i + batchSize, totalSegments);
                List<TextSegment> batch = segments.subList(i, end);

                System.out.println("⏳ 正在处理第 " + (i + 1) + " 到 " + end + " 个数据块...");

                // 存放准备写入 Milvus 的原生数据对象
                List<JsonObject> dataToInsert = new ArrayList<>();

                for (TextSegment segment : batch) {
                    String text = segment.text();

                    // 1. 调用 Python 微服务，同时拿到 Dense 和 Sparse 向量
                    Map<String, String> reqBody = Map.of("text", text);
                    JsonNode response = restTemplate.postForObject(PYTHON_EMBED_URL, reqBody, JsonNode.class);

                    if (response == null) continue;

                    // 2. 解析稠密向量 (Dense)
                    List<Float> denseVec = new ArrayList<>();
                    response.get("dense").forEach(n -> denseVec.add((float) n.asDouble()));

                    // 3. 解析稀疏向量字典 (Sparse) -> Milvus 要求转化为 SortedMap
                    SortedMap<Long, Float> sparseMap = new TreeMap<>();
                    Iterator<Map.Entry<String, JsonNode>> fields = response.get("sparse").fields();
                    while (fields.hasNext()) {
                        Map.Entry<String, JsonNode> field = fields.next();
                        sparseMap.put(Long.parseLong(field.getKey()), (float) field.getValue().asDouble());
                    }

                    // 4. 手动组装 Milvus 行记录实体
                    JsonObject row = new JsonObject();
                    row.addProperty("id", UUID.randomUUID().toString()); // 主键
                    row.addProperty("text", text); // 原文内容
                    row.add("dense_vector", gson.toJsonTree(denseVec)); // 存入稠密字段
                    row.add("sparse_vector", gson.toJsonTree(new SparseFloatVec(sparseMap))); // 存入稀疏字段

                    dataToInsert.add(row);
                }

                // 5. 调用 Milvus 原生 SDK 批量写入数据
                milvusClient.insert(InsertReq.builder()
                        .collectionName(manualsCollection)
                        .data(dataToInsert)
                        .build());
            }

            return "✅ PDF 成功双路向量化并存入 Milvus！共分成了 " + totalSegments + " 个数据块。";
        } catch (Exception e) {
            e.printStackTrace();
            return "❌ 注入失败: " + e.getMessage();
        }
    }
}