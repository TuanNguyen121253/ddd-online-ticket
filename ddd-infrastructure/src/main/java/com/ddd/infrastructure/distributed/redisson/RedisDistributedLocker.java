package com.ddd.infrastructure.distributed.redisson;

import java.util.concurrent.TimeUnit;

public interface RedisDistributedLocker {
    // Here, only write the interface for distributed Lock
    // And please explain each function, in public.. read
    boolean tryLock(long waitTime, long leaseTime, TimeUnit unit) throws InterruptedException;

    // Uses Redisson Watchdog (auto-renews lock every 10s until unlock)
    boolean tryLockWatchdog(long waitTime, TimeUnit unit) throws InterruptedException;

    void lock(long leaseTime, TimeUnit unit);

    void unlock();

    boolean isLocked();

    boolean isHeldByThread(long threadId);

    boolean isHeldByCurrentThread();
}
