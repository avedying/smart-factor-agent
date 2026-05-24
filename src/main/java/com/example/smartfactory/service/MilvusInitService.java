package com.example.smartfactory.service;
import io.milvus.v2.client.MilvusClientV2;
import io.milvus.v2.common.DataType;
import io.milvus.v2.common.IndexParam;
import io.milvus.v2.service.collection.request.CreateCollectionReq;
import org.springframework.stereotype.Service;
import java.util.List;

@Service
public class MilvusInitService {

    private final MilvusClientV2 milvusClient;

    public MilvusInitService(MilvusClientV2 milvusClient) {
        this.milvusClient = milvusClient;
    }

    public void initDualRetrievalCollection(String collectionName) {
        // 1. 定义极其严格的 Schema
        CreateCollectionReq.CollectionSchema schema = CreateCollectionReq.CollectionSchema.builder()
                .build();
        schema.addField(CreateCollectionReq.FieldSchema.builder().name("id").dataType(DataType.VarChar).maxLength(36).isPrimaryKey(true).autoID(false).build());
        schema.addField(CreateCollectionReq.FieldSchema.builder().name("text").dataType(DataType.VarChar).maxLength(65535).build());
        schema.addField(CreateCollectionReq.FieldSchema.builder().name("dense_vector").dataType(DataType.FloatVector).dimension(1024).build());
        schema.addField(CreateCollectionReq.FieldSchema.builder().name("sparse_vector").dataType(DataType.SparseFloatVector).build());

        // 2. 分别为稠密和稀疏配置专属索引
        List<IndexParam> indexParams = List.of(
                IndexParam.builder().fieldName("dense_vector").indexType(IndexParam.IndexType.HNSW).metricType(IndexParam.MetricType.COSINE).extraParams(java.util.Map.of("M", 16, "efConstruction", 200)).build(),
                IndexParam.builder().fieldName("sparse_vector").indexType(IndexParam.IndexType.SPARSE_INVERTED_INDEX).metricType(IndexParam.MetricType.IP).build()
        );

        // 3. 执行建表
        milvusClient.createCollection(CreateCollectionReq.builder()
                .collectionName(collectionName)
                .collectionSchema(schema)
                .indexParams(indexParams)
                .build());
        System.out.println("✅ 双路向量表 " + collectionName + " 创建成功！");
    }
}