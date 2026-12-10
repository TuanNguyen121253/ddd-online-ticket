package com.ddd.domain.model.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "ticket_item")
public class TicketDetail {
    /* TicketDetail does not implement Serializable, need to have logic in RedisConfig to configure
    StringRedisSerializer for keys and Jackson2JsonRedisSerializer. Or else application error:
        org.springframework.data.redis.serializer.SerializationException: Cannot serialize
        at org.springframework.data.redis.serializer.JdkSerializationRedisSerializer.serialize(JdkSerializationRedisSerializer.java:97) ~[spring-data-redis-3.3.5.jar:3.3.5]
        at org.springframework.data.redis.core.AbstractOperations.rawValue(AbstractOperations.java:128) ~[spring-data-redis-3.3.5.jar:3.3.5]
        at org.springframework.data.redis.core.DefaultValueOperations.set(DefaultValueOperations.java:236) ~[spring-data-redis-3.3.5.jar:3.3.5]
        at com.ddd.infrastructure.cache.redis.impl.RedisInfrasServiceImpl.setObject(RedisInfrasServiceImpl.java:65) ~[classes/:na]

        Reason of SerializationException: Cannot serialize happens because Spring Boot's default RedisTemplate uses
        JdkSerializationRedisSerializer, which fails if TicketDetail does not implement Serializable—and even when it does,
        JDK serialization stores unreadable binary bytes (\xac\xed\x00\x05...) in Redis.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;


    private String name;
    private String description;
    private int stockInitial;        // Số lượng vé ban đầu
    private int stockAvailable;      // Số lượng vé còn lại
    private boolean isStockPrepared; // Đã chuẩn bị kho?
    private BigDecimal priceOriginal;      // Giá gốc
    private BigDecimal priceFlash;         // Giá flash sale
    private LocalDateTime saleStartTime;      // Thời gian bắt đầu bán
    private LocalDateTime saleEndTime;        // Thời gian kết thúc bán
    private int status;              // 0=INACTIVE, 1=ACTIVE, 2=DELETED
    private Long activityId;         // Có thể là FK tới Ticket
    private LocalDateTime updatedAt;
    private LocalDateTime createdAt;

}
