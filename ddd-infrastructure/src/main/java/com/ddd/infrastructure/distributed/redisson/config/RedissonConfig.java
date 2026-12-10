package com.ddd.infrastructure.distributed.redisson.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring configuration class that explicitly registers the {@link RedissonClient} bean.
 *
 * <p><b>Why is this {@code @Bean} configuration needed?</b><br>
 * Unlike Spring Boot's built-in {@code RedisTemplate} (which auto-configures automatically from
 * {@code spring.data.redis.*} properties), Redisson is a third-party library:
 * <ul>
 *   <li><b>Explicit Client Creation:</b> If the project uses the core {@code org.redisson:redisson}
 *       dependency rather than {@code redisson-spring-boot-starter}, Spring Boot does not auto-create
 *       a {@link RedissonClient} bean out of the box—causing startup failures when services like
 *       {@code RedisDistributedLockerImpl} attempt to inject it.</li>
 *   <li><b>Centralized Connection & Codec Control:</b> Defining {@link RedissonClient} via {@code @Bean}
 *       gives the {@code infrastructure} module explicit control over the Redis server address
 *       ({@code redis://host:port}), connection pool sizes, Watchdog timeouts, and serialization codecs
 *       (e.g., {@code JsonJacksonCodec}) while properly binding {@code destroyMethod = "shutdown"}
 *       so Netty threads close cleanly when the application stops.</li>
 * </ul>
 */
@Configuration
public class RedissonConfig {

    @Value("${spring.data.redis.host:127.0.0.1}")
    private String host;
    @Value("${spring.data.redis.port:6319}")
    private int port;

    /**
     * Creates and manages the singleton {@link RedissonClient} lifecycle.
     *
     * @return configured {@link RedissonClient} connected to the Redis instance
     */
    @Bean(destroyMethod = "shutdown")
    public RedissonClient redissonClient() {
        Config config = new Config();
        config.useSingleServer()
                .setAddress("redis://" + host + ":" + port);
        return Redisson.create(config);
    }
}
