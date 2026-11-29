package com.minibi.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import com.minibi.auth.AuthContext;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * 基于 Caffeine 的进程内查询结果缓存（按当前登录用户隔离缓存键，Single-Flight 自动合并同用户并发查询）。
 */
@Component
public class OlapQueryCache {

    private final Cache<String, Object> cache;
    private final ObjectMapper canonicalMapper;

    public OlapQueryCache(Cache<String, Object> olapResultCache, ObjectMapper objectMapper) {
        this.cache = olapResultCache;
        this.canonicalMapper = objectMapper.copy()
                .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    }

    @SuppressWarnings("unchecked")
    public <T> T getOrCompute(String namespace, Object keyPayload, Callable<T> loader) {
        String key = buildKey(namespace, keyPayload);
        return (T) cache.get(key, k -> {
            try {
                return loader.call();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    public void invalidateAll() {
        cache.invalidateAll();
    }

    public Map<String, Object> stats() {
        CacheStats s = cache.stats();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("estimatedSize", cache.estimatedSize());
        m.put("hitCount", s.hitCount());
        m.put("missCount", s.missCount());
        m.put("hitRate", s.hitRate());
        return m;
    }

    private String buildKey(String namespace, Object payload) {
        String userScope = AuthContext.currentUserId();
        try {
            byte[] json = canonicalMapper.writeValueAsBytes(payload);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(userScope.getBytes(StandardCharsets.UTF_8));
            md.update((byte) ':');
            md.update(namespace.getBytes(StandardCharsets.UTF_8));
            md.update((byte) ':');
            byte[] digest = md.digest(json);
            return userScope + ":" + namespace + ":" + HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            return userScope + ":" + namespace + ":" + payload.hashCode();
        }
    }
}
