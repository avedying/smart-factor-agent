package com.example.smartfactory.service;

import com.fasterxml.jackson.databind.JsonNode;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.scoring.ScoringModel;
import io.milvus.v2.client.MilvusClientV2;
import io.milvus.v2.service.vector.request.AnnSearchReq;
import io.milvus.v2.service.vector.request.SearchReq;
import io.milvus.v2.service.vector.request.data.FloatVec;
import io.milvus.v2.service.vector.request.data.SparseFloatVec;
import io.milvus.v2.service.vector.request.ranker.RRFRanker;
import io.milvus.v2.service.vector.response.SearchResp;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import io.milvus.v2.service.vector.request.HybridSearchReq;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class FactoryKnowledgeService {

    private final ScoringModel scoringModel; // 指向在配置类中定义的本地 ONNX Reranker
    private final MilvusClientV2 milvusClient;
    private final RestTemplate restTemplate = new RestTemplate();

    private final String PYTHON_EMBED_URL = "http://localhost:8000/embed";

    // 构造注入
    public FactoryKnowledgeService(
            ScoringModel scoringModel,
            MilvusClientV2 milvusClient) {
        this.scoringModel = scoringModel;
        this.milvusClient = milvusClient;
    }

    public String searchManual(String query) {
        return executeHybridSearch(query, "device_manuals");
    }

    public String searchExperience(String query) {
        return executeHybridSearch(query, "historical_experience");
    }

    /**
     * 核心检索引擎：双路召回 -> RRF融合 -> ONNX精排
     */
    private String executeHybridSearch(String query, String collectionName) {
        try {
            // ==========================================
            // 1. 调用微服务，获取 Query 的双路向量表示
            // ==========================================
            Map<String, String> reqBody = Map.of("text", query);
            JsonNode response = restTemplate.postForObject(PYTHON_EMBED_URL, reqBody, JsonNode.class);

            if (response == null) {
                return "向量化服务未响应。";
            }

            List<Float> denseList = new ArrayList<>();
            response.get("dense").forEach(n -> denseList.add((float) n.asDouble()));

            SortedMap<Long, Float> sparseMap = new TreeMap<>();
            response.get("sparse").fields().forEachRemaining(f ->
                    sparseMap.put(Long.parseLong(f.getKey()), (float) f.getValue().asDouble())
            );

            // ==========================================
            // 2. 构造双路检索请求并发起搜索
            // ==========================================
            // A. 稠密请求 (语义泛化召回)
            AnnSearchReq denseReq = AnnSearchReq.builder()
                    .vectorFieldName("dense_vector")
                    .vectors(List.of(new FloatVec(denseList)))
                    .params("{\"nprobe\": 10}")
                    .topK(15) // 大基数召回
                    .build();

            // B. 稀疏请求 (针对故障码的精确关键词召回)
            AnnSearchReq sparseReq = AnnSearchReq.builder()
                    .vectorFieldName("sparse_vector")
                    .vectors(List.of(new SparseFloatVec(sparseMap)))
                    .topK(15) // 稀疏请求无需配置 nprobe 参数
                    .build();

            // 发起搜索：交由 Milvus 底层使用 RRF（倒数排名融合）将两路结果合并
            HybridSearchReq hybridSearchReq = HybridSearchReq.builder()
                    .collectionName(collectionName)
                    // 修正：混合检索中接收 List<AnnSearchReq> 的方法名叫 searchRequests
                    .searchRequests(List.of(denseReq, sparseReq))
                    .ranker(new RRFRanker(60)) // RRF 融合打分
                    .topK(15)
                    .outFields(List.of("text"))
                    .build();

            SearchResp hybridResp = milvusClient.hybridSearch(hybridSearchReq);

            if (hybridResp.getSearchResults().isEmpty() || hybridResp.getSearchResults().get(0).isEmpty()) {
                return "未找到相关数据。";
            }

            // ==========================================
            // 3. 将最终召回结果喂给 ONNX 模型进行精排
            // ==========================================
            List<SearchResp.SearchResult> searchResults = hybridResp.getSearchResults().get(0);

            // 封装为 TextSegment
            List<TextSegment> recalledSegments = searchResults.stream()
                    .map(result -> TextSegment.from(result.getEntity().get("text").toString()))
                    .collect(Collectors.toList());

            // 触发 CrossEncoder 的交叉注意力算分机制
            List<Double> scores = scoringModel.scoreAll(recalledSegments, query).content();

            record ScoredResult(TextSegment segment, Double score) {}
            List<ScoredResult> scoredResults = new ArrayList<>();
            for (int i = 0; i < recalledSegments.size(); i++) {
                // 仅保留相关性得分大于 0 的积极内容（过滤掉被 Reranker 判定为完全无关的凑数文档）
                if (scores.get(i) > 0.0) {
                    scoredResults.add(new ScoredResult(recalledSegments.get(i), scores.get(i)));
                }
            }

            if (scoredResults.isEmpty()) {
                return "相关性不足，未找到高匹配度数据。";
            }

            // ==========================================
            // 4. 返回精挑细选的 Top 3 给 AI 智能体
            // ==========================================
            return scoredResults.stream()
                    .sorted(Comparator.comparing(ScoredResult::score).reversed())
                    .limit(3)
                    .map(r -> r.segment().text())
                    .collect(Collectors.joining("\n---\n"));

        } catch (Exception e) {
            e.printStackTrace();
            return "双路检索异常: " + e.getMessage();
        }
    }
}