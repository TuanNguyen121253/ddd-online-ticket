package com.ddd.infrastructure.distributed.redisson;

public interface RedissionDistributedService {
    RedisDistributedLocker getDistributedLock(String lockKey);
}
