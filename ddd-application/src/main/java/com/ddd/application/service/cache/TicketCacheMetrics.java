package com.ddd.application.service.cache;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;
import java.util.concurrent.TimeUnit;

/**
 * Measures whether the two ticket cache flows behave as intended.
 *
 * <p>WHAT: counts cache hits and misses, lock attempts and database loads, and adds up the
 * time spent in Redis GET compared with database reads.
 *
 * <p>WHY: a load test reports only status codes and latency. These numbers show what happened
 * inside: was the cache used, did the lock stop repeated database loads, who had to wait.
 *
 * <p>HOW: values are kept in Micrometer (memory) and printed as "[Cache]" lines at most once
 * per second. Logging every request would slow the application at high RPS.
 *
 * <p>Totals start at zero when the application starts, so restart between tests you compare.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TicketCacheMetrics {

    public static final String L2 = "l2";     // plain cache-aside
    public static final String LOCK = "lock"; // cache-aside with distributed lock

    // Registry that stores the counters and timers (also visible at /actuator/prometheus)
    private final MeterRegistry meters;

    // Last line printed for each flow, so that unchanged totals are not printed again
    private String lastL2 = "";
    private String lastLock = "";

    /** Times one Redis GET (includes reading the value back into an object). */
    public <T> T redisGet(String flow, Supplier<T> read) {
        return meters.timer("app.redis.get", "flow", flow).record(read);
    }

    /** Times one database load. Its count is the number of loads. */
    public <T> T dbGet(String flow, Supplier<T> read) {
        return meters.timer("app.db.get", "flow", flow).record(read);
    }

    /** Result of the first cache read of a request: one hit or one miss per request. */
    public void hit(String flow) {
        meters.counter("app.cache.requests", "flow", flow, "result", "hit").increment();
    }

    /** A miss means this request found nothing in Redis on its first read. */
    public void miss(String flow) {
        meters.counter("app.cache.requests", "flow", flow, "result", "miss").increment();
    }

    /** One lock attempt and how long it waited. */
    public void lockWait(long nanos) {
        meters.timer("app.lock.wait").record(nanos, TimeUnit.NANOSECONDS);
    }

    /** This request got the lock and may load from the database. */
    public void lockAcquired() {
        meters.counter("app.lock.acquired").increment();
    }

    /** This request waited the full wait time and did not get the lock. */
    public void lockTimeout() {
        meters.counter("app.lock.timeouts").increment();
    }

    /** Got the lock, then found that another request had already filled the cache. */
    public void hitAfterLock() {
        meters.counter("app.lock.hit.after.wait").increment();
    }

    /**
     * Prints one line per flow. Needs @EnableScheduling (already on StartApplication).
     * How to read it: with a warm cache, "miss" and "dbGet count" should stop increasing.
     */
    @Scheduled(fixedRate = 1000)
    public void logTotals() {
        lastL2 = logIfChanged(flowLine(L2), lastL2);
        String lock = flowLine(LOCK);
        if (lock != null) {
            Timer wait = meters.timer("app.lock.wait");
            lock += String.format(" | lock attempts=%d acquired=%.0f timeouts=%.0f hitAfterLock=%.0f waitTotalMs=%.1f",
                    wait.count(), count("app.lock.acquired"), count("app.lock.timeouts"),
                    count("app.lock.hit.after.wait"), wait.totalTime(TimeUnit.MILLISECONDS));
        }
        lastLock = logIfChanged(lock, lastLock);
    }

    /** Returns null when the flow has had no requests yet. */
    private String flowLine(String flow) {
        double hits = count("app.cache.requests", "flow", flow, "result", "hit");
        double misses = count("app.cache.requests", "flow", flow, "result", "miss");
        if (hits + misses == 0) {
            return null;
        }
        return String.format("flow=%s requests=%.0f hit=%.0f miss=%.0f | redisGet %s | dbGet %s",
                flow, hits + misses, hits, misses,
                timing("app.redis.get", flow), timing("app.db.get", flow));
    }

    /** Formats how many calls were timed, their total time and their average. */
    private String timing(String name, String flow) {
        Timer timer = meters.timer(name, "flow", flow);
        return String.format("count=%d totalMs=%.1f avgMs=%.3f",
                timer.count(), timer.totalTime(TimeUnit.MILLISECONDS), timer.mean(TimeUnit.MILLISECONDS));
    }

    /** Current value of a counter; 0 if it has never been incremented. */
    private double count(String name, String... tags) {
        return meters.find(name).tags(tags).counters().stream().mapToDouble(Counter::count).sum();
    }

    /** Logs the line only if it differs from the previous one; returns the line to remember. */
    private String logIfChanged(String line, String last) {
        if (line == null || line.equals(last)) {
            return last;
        }
        log.info("[Cache] {}", line);
        return line;
    }
}