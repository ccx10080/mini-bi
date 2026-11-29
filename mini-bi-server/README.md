# mini-bi-server

基于 **Spring Boot 3 + JDK 21（虚拟线程）+ Caffeine + H2 文件库 + 嵌入式 DuckDB + `mini-olap-engine`** 的单 JAR 自助多维分析服务，零外部中间件依赖。

## 本地打包与一键启动

```bash
# 1. 先安装内核模块到本地仓库
cd /Users/a1/Documents/Gemini/bi/mini-olap-engine
mvn install -DskipTests

# 2. 打包可执行 Fat JAR（含单元测试与嵌入式 DuckDB 集成测试）
cd /Users/a1/Documents/Gemini/bi/mini-bi-server
mvn clean package

# 3. 单命令启动（自动生成 ./data/meta.mv.db 与 ./data/olap.duckdb）
java -Xms512m -Xmx2g -jar target/mini-bi-server-1.0.0-SNAPSHOT.jar
```

启动后访问 [http://localhost:8080](http://localhost:8080) 即可打开内置多维交叉表与 ECharts 图表工作台。
