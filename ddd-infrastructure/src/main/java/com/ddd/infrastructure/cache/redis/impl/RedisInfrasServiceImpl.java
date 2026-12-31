package com.ddd.infrastructure.cache.redis.impl;

import com.ddd.infrastructure.cache.redis.RedisInfrasService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Map;
import java.util.Optional;

/**
 * Technical infrastructure adapter for Redis operations.
 *
 * <p><b>Why {@code @Component} instead of {@code @Service}?</b><br>
 * In Spring Framework, {@code @Service} is a semantic marker introduced from Eric Evans'
 * <i>Domain-Driven Design (DDD)</i> to indicate classes that hold <b>business logic</b>. Because
 * business rules have no special technical protocol (unlike {@code @Controller} for HTTP routing or
 * {@code @Repository} for SQL exception translation), {@code @Service} adds no extra runtime behavior
 * over {@code @Component}.
 *
 * <p>Because this class is a pure technical wrapper around Redis middleware with zero business logic,
 * we annotate it with {@code @Component} rather than {@code @Service}. This keeps {@code @Service}
 * strictly reserved for business and use-case classes in the {@code domain} and {@code application}
 * modules (and ensures any future AOP pointcuts targeting {@code @Service} only wrap business flows).
 */
@Component
@Slf4j
public class RedisInfrasServiceImpl implements RedisInfrasService {
    // Because Jackson2JsonRedisSerializer uses Object.class without embedded type metadata,
    // RedisTemplate deserializes JSON values back as a generic LinkedHashMap.
    // Converting that LinkedHashMap into domain entities containing Java 8 date/time fields
    // (e.g., LocalDateTime saleStartTime) requires registering JavaTimeModule on this ObjectMapper;
    // otherwise Jackson throws InvalidDefinitionException ("Java 8 date/time type not supported by default").
    private final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    @Resource
    private RedisTemplate<String, Object> redisTemplate;
    @Override
    public void setString(String key, String value) {
        if (StringUtils.hasLength(key)) { // null or ''
            return;
        }
        redisTemplate.opsForValue().set(key, value);
    }

    @Override
    public String getString(String key) {
//        Object result = redisTemplate.opsForValue().get(key);
//        if (result == null) {
//            return null;
//        }
//        return String.valueOf(result);
        return Optional.ofNullable(redisTemplate.opsForValue().get(key))
                .map(String::valueOf)
                .orElse(null);
    }

    @Override
    public void setObject(String key, Object value) {
//        log.info("Set redis::1, {}", key);
        if (!StringUtils.hasLength(key)) { // null or ''
//            log.info("Set redis::null, {}", StringUtils.hasLength(key));
            return;
        }

        try {
            redisTemplate.opsForValue().set(key, value);
        }catch (Exception e){
            log.error("setObject error: key={}, error={}", key, e.getMessage(), e);
        }
//        redisTemplate.opsForValue().set(key, value);
//        // Kiểm tra xem giá trị có được lưu thành công hay không
//        Object result = redisTemplate.opsForValue().get(key);
//        log.info("Set redis::{}", result != null && result.equals(value));
    }

    @Override
    public <T> T getObject(String key, Class<T> targetClass) {
        Object result = redisTemplate.opsForValue().get(key);
//        log.info("get Cache::{}", result);
        if (result == null) {
            return null;
        }
//        try {
//            log.info("get Cache::1{}", JSON.parseObject((String) result, targetClass));
//            return JSON.parseObject((String) result, targetClass);
//        } catch (Exception e) {
//            log.error("error Cache::{}", e);
//            return null;
//        }
        // Nếu kết quả là một LinkedHashMap
        if (result instanceof Map) {
            try {
                // Chuyển đổi LinkedHashMap thành đối tượng mục tiêu
                return OBJECT_MAPPER.convertValue(result, targetClass);
            } catch (IllegalArgumentException e) {
                log.error("Error converting LinkedHashMap to object: {}", e.getMessage());
                return null;
            }
        }

        // Nếu result là String, thực hiện chuyển đổi bình thường
        if (result instanceof String) {
            try {
                // Cấu hình ObjectMapper hỗ trợ Java 8 date/time (LocalDateTime, etc.)
                return OBJECT_MAPPER.readValue((String) result, targetClass);
            } catch (JsonProcessingException e) {
                log.error("Error deserializing JSON to object: {}", e.getMessage());
                return null;
            }
        }
        return null; // hoặc ném ra một ngoại lệ tùy ý
    }

    @Override
    public void delete(String key) {
        redisTemplate.delete(key);
    }

    @Override
    public void setInt(String key, int value) {
        redisTemplate.opsForValue().set(key, value);
    }

    @Override
    public int getInt(String key) {
        return (int) redisTemplate.opsForValue().get(key);
    }

    @Override
    public RedisTemplate<String, Object> getRedisTemplate() {
        return redisTemplate;
    }
}
