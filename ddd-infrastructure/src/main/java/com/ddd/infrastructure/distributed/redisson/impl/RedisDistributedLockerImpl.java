package com.ddd.infrastructure.distributed.redisson.impl;

import com.ddd.infrastructure.distributed.redisson.RedisDistributedLocker;
import com.ddd.infrastructure.distributed.redisson.RedisDistributedService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * Technical infrastructure adapter providing Redisson-based distributed locking.
 *
 * <p><b>Role in Architecture:</b><br>
 * Wraps Redisson ({@code RLock}) to coordinate distributed locks across multiple application instances,
 * ensuring thread safety and data consistency under high-concurrency scenarios (e.g., preventing race
 * conditions or cache stampedes when updating L2 Redis cache and MySQL).
 *
 * <p><b>Why {@code @Component} instead of {@code @Service}?</b><br>
 * In Spring Framework, {@code @Service} is a semantic marker from Eric Evans' <i>Domain-Driven Design (DDD)</i>
 * reserved for classes that hold <b>business logic</b> (adding no extra runtime behavior over {@code @Component},
 * unlike {@code @Controller} for HTTP routing or {@code @Repository} for SQL exception translation).
 * Because distributed locking is a purely technical concurrency mechanism with zero business rules,
 * {@code @Component} is used here to keep {@code @Service} strictly reserved for business and use-case
 * classes in the {@code domain} and {@code application} modules.
 */
@Service
@Slf4j
public class RedisDistributedLockerImpl implements RedisDistributedService {

    @Resource
    private RedissonClient redissonClient;

    @Override
    public RedisDistributedLocker getDistributedLock(String lockKey) {
        RLock rLock = redissonClient.getLock(lockKey);

        return new RedisDistributedLocker() {

            @Override
            public boolean tryLock(long waitTime, long leaseTime, TimeUnit unit) throws InterruptedException {
                boolean isLockSuccess = rLock.tryLock(waitTime, leaseTime, unit);
//                log.info("{} get lock result:{}", lockKey, isLockSuccess);
                return isLockSuccess;
            }

            /**
             * Attempts to acquire the distributed lock within {@code waitTime}, automatically activating
             * Redisson's <b>Watchdog</b> renewal mechanism.
             *
             * <p><b>How Watchdog Activation Works:</b><br>
             * Unlike {@link #tryLock(long, long, TimeUnit)} (which sets a fixed expiration and disables renewal),
             * omitting {@code leaseTime} causes Redisson to pass {@code leaseTime = -1} internally. This automatically
             * activates Redisson's background Watchdog timer without requiring any extra configuration:
             * <ul>
             *   <li><b>Initial Lease:</b> Sets the Redis key TTL to {@code 30 seconds} (default {@code lockWatchdogTimeout}).</li>
             *   <li><b>Auto-Renewal:</b> Schedules a background task every {@code 10 seconds} ({@code lockWatchdogTimeout / 3})
             *       to reset the TTL back to {@code 30 seconds} as long as the current thread still holds the lock.</li>
             *   <li><b>Crash Safety:</b> If the JVM crashes or restarts, the Watchdog dies with the process and Redis
             *       automatically deletes the key after the remaining TTL expires—preventing permanent deadlocks.</li>
             * </ul>
             *
             * <p><b>Usage Requirement:</b> Always release the lock via {@link #unlock()} inside a {@code finally} block,
             * otherwise the Watchdog will continue renewing the lock indefinitely while the application remains running.
             *
             * @param waitTime the maximum time to wait to acquire the lock
             * @param unit     the time unit of the {@code waitTime} argument
             * @return {@code true} if the lock was acquired, {@code false} if the waiting time elapsed before acquisition
             * @throws InterruptedException if the current thread is interrupted while waiting for the lock
             */
            @Override
            public boolean tryLockWatchdog(long waitTime, TimeUnit unit) throws InterruptedException {
                return rLock.tryLock(waitTime, unit);
            }
            @Override
            public void lock(long leaseTime, TimeUnit unit) {
                rLock.lock(leaseTime, unit);
            }

            @Override
            public void unlock() {
                if (isLocked() && isHeldByCurrentThread()) {
                    rLock.unlock();
                }
            }

            @Override
            public boolean isLocked() {
                return rLock.isLocked();
            }

            @Override
            public boolean isHeldByThread(long threadId) {
                return rLock.isHeldByThread(threadId);
            }

            @Override
            public boolean isHeldByCurrentThread() {
                return rLock.isHeldByCurrentThread();
            }
        };
    }
}
