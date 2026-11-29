package com.minibi.config;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.miniolap.OlapEngine;
import com.miniolap.chart.ChartResultBuilder;
import com.miniolap.exec.JdbcQueryExecutor;
import com.miniolap.pivot.PivotTreeBuilder;
import com.miniolap.sql.SqlBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * 单 JAR 运行时核心装配：
 * - OlapEngine：无状态多维分析引擎
 * - olapResultCache：Caffeine 进程内查询结果缓存（Single-Flight 并发合并）
 * 注意：DuckDB 连接池由 DuckDbEngineManager 独立托管，避免覆盖 Spring Boot 自动装配的 H2 元数据 DataSource。
 */
@Configuration
public class OlapRuntimeConfig {

    @Bean
    public OlapEngine olapEngine(
            @Value("${mini-bi.olap.query-timeout-seconds:30}") int timeoutSeconds,
            @Value("${mini-bi.olap.max-rows:50000}") int maxRows) {
        return new OlapEngine(
                new SqlBuilder(),
                new JdbcQueryExecutor(timeoutSeconds, maxRows),
                new PivotTreeBuilder(),
                new ChartResultBuilder()
        );
    }

    @Bean
    public SqlBuilder sqlBuilder() {
        return new SqlBuilder();
    }

    @Bean
    public Cache<String, Object> olapResultCache(
            @Value("${mini-bi.olap.result-cache.max-entries:1000}") long maxEntries,
            @Value("${mini-bi.olap.result-cache.ttl-seconds:300}") long ttlSeconds) {
        return Caffeine.newBuilder()
                .maximumSize(maxEntries)
                .expireAfterWrite(Duration.ofSeconds(ttlSeconds))
                .recordStats()
                .build();
    }
}
