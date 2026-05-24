package com.example.smartfactory.api;

import io.milvus.client.MilvusServiceClient;
import io.milvus.param.ConnectParam;
import io.milvus.param.collection.ShowCollectionsParam;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class MilvusTestController {

    @GetMapping("/api/test-milvus-discover")
    public String discoverMilvus() {
        StringBuilder sb = new StringBuilder();
        try {
            // 💡 核心改变：采用 Zilliz 官方推荐的 Token 合并格式
            String token = "db_4b34bed6adf1491:Ts4(,.yj7fZN55B9";
            ConnectParam connectParam = ConnectParam.newBuilder()
                    .withUri("https://in03-4b34bed6adf1491.serverless.ali-cn-hangzhou.cloud.zilliz.com.cn")
                    .withToken(token) // 强制使用 Token 认证过网关
                    .build();

            MilvusServiceClient client = new MilvusServiceClient(connectParam);
            sb.append("✅ 连接成功！Zilliz 网关已放行。\n\n");

            // 1. 列出当前环境下的所有数据库
            List<String> databases = client.listDatabases().getData().getDbNamesList();
            sb.append("🔍 发现当前账号能看到的数据库列表: ").append(databases).append("\n\n");

            // 2. 遍历每个数据库，扒出里面的所有表
            for (String db : databases) {
                sb.append("📂 正在打开数据库 [").append(db).append("]:\n");
                ShowCollectionsParam showParam = ShowCollectionsParam.newBuilder()
                        .withDatabaseName(db)
                        .build();
                List<String> collections = client.showCollections(showParam).getData().getCollectionNamesList();

                if (collections == null || collections.isEmpty()) {
                    sb.append("   (空)\n");
                } else {
                    for (String coll : collections) {
                        sb.append("   - 找到表: ").append(coll).append("\n");
                    }
                }
            }
            client.close();
            return sb.toString();
        } catch (Exception e) {
            return "❌ 探索失败: " + e.getMessage();
        }
    }
}