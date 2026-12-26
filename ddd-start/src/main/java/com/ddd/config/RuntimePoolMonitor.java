package com.ddd.config;

import com.sun.management.OperatingSystemMXBean;
import com.sun.management.UnixOperatingSystemMXBean;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.coyote.AbstractProtocol;
import org.apache.tomcat.util.threads.ThreadPoolExecutor;
import org.redisson.api.RedissonClient;
import org.redisson.config.SingleServerConfig;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.data.redis.RedisProperties;
import org.springframework.boot.web.embedded.tomcat.TomcatWebServer;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;

/**
 * Writes app-side load-test telemetry to the log.
 *
 * <pre>
 * [Config-*] once at startup   : the limits in force, so each test result can be tied to its settings
 * [Live]     every second      : what changed during that second, only while there is traffic
 * [Alert]    every second      : something is queueing or rejecting
 * </pre>
 *
 * How short spikes are caught: busy threads and waiting callers are sampled every 100 ms and the
 * PEAK of each second is logged. Counters are logged as the difference from the previous second.
 * This costs a few log lines per second, whatever the request rate.
 *
 * Server-side numbers (MySQL, Redis, host) come from the exporters in docker-compose-dev.yml.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RuntimePoolMonitor implements ApplicationRunner {

    private final ServletWebServerApplicationContext webServerContext;
    private final Environment environment;
    private final DataSource dataSource;
    private final RedisProperties redisProperties;
    private final RedisConnectionFactory redisConnectionFactory;
    private final RedissonClient redissonClient;
    private final ObjectProvider<RateLimiterRegistry> rateLimiters;
    private final ObjectProvider<CircuitBreakerRegistry> circuitBreakers;
    private final MeterRegistry meters;

    // Resilience4j events, counted as they happen
    private final LongAdder rateRejected = new LongAdder();
    private final LongAdder breakerRejected = new LongAdder();
    private final LongAdder breakerErrors = new LongAdder();

    // Highest values seen since the last [Live] line
    private int peakBusy;
    private int peakQueued;
    private long peakConnections;
    private int peakDbActive;
    private int peakDbWaiting;

    private Totals previous;

    private record Totals(long nanos, Map<String, Long> byStatus, long requests, double requestMs,
                          long redisCommands, double redisMs, long gcCount, long gcMs,
                          double cacheHits, double cacheMisses,
                          long lockWaits, double lockWaitMs, double lockTimeouts, double dbTimeouts,
                          long rateRejected, long breakerRejected, long breakerErrors) {
    }

    /* ======================= STARTUP: limits in force ======================= */

    @Override
    public void run(ApplicationArguments args) {
        logTomcatConfig();
        logDatabaseConfig();
        logRedisConfig();
        logResilienceConfig();
        logJvmConfig();
    }

    // TOOL: embedded Tomcat. WHY: maxThreads caps how many requests run at the same time.
    private void logTomcatConfig() {
        AbstractProtocol<?> http = protocol();
        ThreadPoolExecutor threads = threadPool();
        if (http != null && threads != null) {
            log.info("[Config-Tomcat] port={}, minThreads={}, maxThreads={}, maxConnections={}, acceptCount={}",
                    http.getPort(), threads.getCorePoolSize(), threads.getMaximumPoolSize(),
                    http.getMaxConnections(), http.getAcceptCount());
        }
        // WARNING: indentOutput=true (pretty-print JSON) increases CPU serialization overhead and
        // network payload size on every response. Disable (false) before 20k+ RPS benchmarks.
        log.info("[Config-Jackson] indentOutput={}",
                environment.getProperty("spring.jackson.serialization.indent-output", "false"));
    }

    // TOOL: HikariCP (MySQL). WHY: on a cache miss, threads wait here for a connection.
    private void logDatabaseConfig() {
        if (dataSource instanceof HikariDataSource h) {
            log.info("[Config-Hikari] maxPoolSize={}, minIdle={}, connectionTimeoutMs={}, leakDetectionMs={}",
                    h.getMaximumPoolSize(), h.getMinimumIdle(), h.getConnectionTimeout(),
                    h.getLeakDetectionThreshold());
        }
        // WARNING: show-sql=true writes every SQL query to stdout/app.log, causing severe disk I/O
        // contention during cache misses or cold-cache spikes at high RPS. Set to false during load tests.
        log.info("[Config-JPA] showSql={}", environment.getProperty("spring.jpa.show-sql", "false"));
    }

    // TOOLS: Lettuce (cache reads and writes) and Redisson (distributed lock).
    private void logRedisConfig() {
        // WARNING: getPool() can return null if spring.data.redis.lettuce.pool is not configured,
        // and pool settings are silently ignored unless org.apache.commons:commons-pool2 is on the classpath.
        var pool = redisProperties.getLettuce().getPool();
        log.info("[Config-Redis] {}:{}, factory={}, lettucePool(maxActive={}, maxIdle={}, minIdle={}), commandTimeout={}",
                redisProperties.getHost(), redisProperties.getPort(),
                redisConnectionFactory.getClass().getSimpleName(),
                pool.getMaxActive(), pool.getMaxIdle(), pool.getMinIdle(), redisProperties.getTimeout());
        if (redisConnectionFactory instanceof LettuceConnectionFactory lettuce) {
            // true: ordinary commands share one connection and hardly use the pool
            log.info("[Config-Redis] shareNativeConnection={}", lettuce.getShareNativeConnection());
        }
        // WARNING: In Redisson 3.17.1, calling useSingleServer() on an already-initialized Config
        // may throw IllegalStateException ("Redis server already used!"). Wrap in try/catch if startup fails.
        SingleServerConfig redisson = redissonClient.getConfig().useSingleServer();
        log.info("[Config-Redisson] connectionPool={}, minIdle={}, subscriptionPool={}, nettyThreads={}",
                redisson.getConnectionPoolSize(), redisson.getConnectionMinimumIdleSize(),
                redisson.getSubscriptionConnectionPoolSize(), redissonClient.getConfig().getNettyThreads());
    }

    // TOOL: Resilience4j. WHY: a rate limiter or open breaker rejects requests even when all pools are idle.
    private void logResilienceConfig() {
        // WARNING: If a RateLimiter/CircuitBreaker is created lazily after startup, its event
        // listener will not be attached here unless registered at boot time.
        rateLimiters.ifAvailable(registry -> registry.getAllRateLimiters().forEach(limiter -> {
            var config = limiter.getRateLimiterConfig();
            log.info("[Config-RateLimiter] name={}, limit={} per {}, waitForPermit={}",
                    limiter.getName(), config.getLimitForPeriod(), config.getLimitRefreshPeriod(),
                    config.getTimeoutDuration());
            limiter.getEventPublisher().onFailure(event -> rateRejected.increment());
        }));
        circuitBreakers.ifAvailable(registry -> registry.getAllCircuitBreakers().forEach(breaker -> {
            log.info("[Config-CircuitBreaker] name={}, state={}, failureRateThreshold={}",
                    breaker.getName(), breaker.getState(),
                    breaker.getCircuitBreakerConfig().getFailureRateThreshold());
            breaker.getEventPublisher()
                    .onCallNotPermitted(event -> breakerRejected.increment())
                    .onError(event -> breakerErrors.increment());
        }));
    }

    // TOOL: JVM and Linux. WHY: CPU, heap and file descriptors limit everything above.
    private void logJvmConfig() {
        // WARNING: Uses internal JDK com.sun.management.* API; fails on non-Unix OS (e.g., Windows)
        // if cast unconditionally without instanceof check. If maxOpenFiles=1024, raise ulimit -n to 65535.
        long maxFiles = ManagementFactory.getOperatingSystemMXBean() instanceof UnixOperatingSystemMXBean unix
                ? unix.getMaxFileDescriptorCount() : -1;
        log.info("[Config-JVM] java={}, cpus={}, maxHeapMb={}, maxOpenFiles={}",
                Runtime.version(), Runtime.getRuntime().availableProcessors(),
                Runtime.getRuntime().maxMemory() / 1_048_576, maxFiles);
    }

    /* ======================= SAMPLING: catch short spikes ======================= */

    // Tomcat threads, queue, connections and Hikari usage can jump and recover within a second.
    // WARNING: Uses synchronized lock with report(). Keep this method fast (no I/O or JMX calls)
    // so the 100ms sampler never blocks the 1s reporter.
    @Scheduled(fixedRate = 100)
    public synchronized void samplePeaks() {
        ThreadPoolExecutor threads = threadPool();
        if (threads != null) {
            peakBusy = Math.max(peakBusy, threads.getActiveCount());
            peakQueued = Math.max(peakQueued, threads.getQueue().size());
        }
        AbstractProtocol<?> http = protocol();
        if (http != null) {
            peakConnections = Math.max(peakConnections, http.getConnectionCount());
        }
        HikariPoolMXBean db = hikariPool();
        if (db != null) {
            peakDbActive = Math.max(peakDbActive, db.getActiveConnections());
            peakDbWaiting = Math.max(peakDbWaiting, db.getThreadsAwaitingConnection());
        }
    }

    /* ======================= REPORT: once per second ======================= */

    @Scheduled(fixedRate = 1000)
    public synchronized void report() {
        Totals now = readTotals();
        Totals before = previous;
        previous = now;

        int busy = peakBusy;
        int queued = peakQueued;
        long connections = peakConnections;
        int dbActive = peakDbActive;
        int dbWaiting = peakDbWaiting;
        peakBusy = peakQueued = peakDbActive = peakDbWaiting = 0;
        peakConnections = 0;

        if (before == null) {
            return;
        }
        long requests = now.requests() - before.requests();
        long limited = now.rateRejected() - before.rateRejected();
        long blocked = now.breakerRejected() - before.breakerRejected();
        if (requests == 0 && busy == 0 && queued == 0 && limited == 0 && blocked == 0) {
            return; // idle
        }

        double seconds = (now.nanos() - before.nanos()) / 1e9;
        long redisCommands = now.redisCommands() - before.redisCommands();
        long lockWaits = now.lockWaits() - before.lockWaits();
        ThreadPoolExecutor threads = threadPool();
        int maxThreads = threads == null ? 0 : threads.getMaximumPoolSize();

        // HTTP (Spring MVC): throughput, status codes, latency inside the app
        // WARNING: recentMaxMs reflects Micrometer's decaying window max, not strictly the last 1s max.
        String http = String.format("rps=%.0f status=%s avgMs=%.2f recentMaxMs=%.0f",
                requests / seconds, statusDelta(before, now),
                average(now.requestMs() - before.requestMs(), requests),
                requestTimers().stream().mapToDouble(t -> t.max(TimeUnit.MILLISECONDS)).max().orElse(0));

        // Tomcat: peakBusy at max with a growing queue means requests wait for a thread
        // WARNING: If spring.threads.virtual.enabled=true is used later, threadPool() returns null
        // and peakBusy/maxThreads will report 0/0.
        String tomcat = String.format("peakBusy=%d/%d peakQueue=%d peakConns=%d",
                busy, maxThreads, queued, connections);

        // HikariCP: waiting > 0 or new timeouts mean MySQL connections are the limit
        String db = String.format("peakActive=%d peakWaiting=%d timeouts=%.0f",
                dbActive, dbWaiting, now.dbTimeouts() - before.dbTimeouts());

        // Lettuce: command rate and latency as seen by the app (Redisson is not included)
        // WARNING: Always logs 0 unless MicrometerCommandLatencyRecorder is configured on Lettuce ClientResources.
        String redis = String.format("cmds/s=%.0f avgMs=%.2f",
                redisCommands / seconds, average(now.redisMs() - before.redisMs(), redisCommands));

        // Cache and Redisson lock: needs the app.cache.* and app.lock.* meters in the service code
        // WARNING: Stays at 0 until TicketDetailCacheService / RedisDistributedLockerImpl increments
        // app.cache.requests and records app.lock.wait / app.lock.timeouts in MeterRegistry.
        String cacheAndLock = String.format("hit=%.0f miss=%.0f lockWaits=%d avgWaitMs=%.2f lockTimeouts=%.0f",
                now.cacheHits() - before.cacheHits(), now.cacheMisses() - before.cacheMisses(),
                lockWaits, average(now.lockWaitMs() - before.lockWaitMs(), lockWaits),
                now.lockTimeouts() - before.lockTimeouts());

        // Resilience4j: requests refused on purpose
        String resilience = String.format("rateRejected=%d breakerRejected=%d breakerErrors=%d breakers=%s",
                limited, blocked, now.breakerErrors() - before.breakerErrors(), breakerStates());

        // JVM and host: GC pauses stall every request; systemCpu includes Vegeta and Docker
        // WARNING: Frequent JMX OperatingSystemMXBean calls add slight CPU overhead at 50k+ RPS;
        // if systemCpu hits ~100% on a single host, Vegeta is starving Spring Boot of CPU.
        OperatingSystemMXBean os = (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        long openFiles = os instanceof UnixOperatingSystemMXBean unix ? unix.getOpenFileDescriptorCount() : -1;
        Runtime runtime = Runtime.getRuntime();
        String jvm = String.format("cpu=%.0f%% systemCpu=%.0f%% heapMb=%d gc=%d gcMs=%d openFiles=%d",
                os.getProcessCpuLoad() * 100, os.getCpuLoad() * 100,
                (runtime.totalMemory() - runtime.freeMemory()) / 1_048_576,
                now.gcCount() - before.gcCount(), now.gcMs() - before.gcMs(), openFiles);

        log.info("[Live] http({}) | tomcat({}) | hikari({}) | redis({}) | cache({}) | r4j({}) | jvm({})",
                http, tomcat, db, redis, cacheAndLock, resilience, jvm);

        if (queued > 0) {
            log.warn("[Alert] Tomcat queue reached {} (peak busy {}/{})", queued, busy, maxThreads);
        }
        if (dbWaiting > 0) {
            log.warn("[Alert] {} threads waited for a MySQL connection", dbWaiting);
        }
        if (limited > 0 || blocked > 0) {
            log.warn("[Alert] Resilience4j rejected requests: rateLimiter={}, circuitBreaker={}", limited, blocked);
        }
    }

    /* ======================= helpers ======================= */

    private Totals readTotals() {
        Collection<Timer> http = requestTimers();
        Map<String, Long> byStatus = new TreeMap<>();
        http.forEach(t -> byStatus.merge(String.valueOf(t.getId().getTag("status")), t.count(), Long::sum));
        Collection<Timer> redis = meters.find("lettuce.command.completion").timers();
        Collection<Timer> lock = meters.find("app.lock.wait").timers();
        List<GarbageCollectorMXBean> gc = ManagementFactory.getGarbageCollectorMXBeans().stream()
                .filter(bean -> !bean.getName().contains("Concurrent")) // concurrent work is not a pause
                .toList();
        return new Totals(
                System.nanoTime(), byStatus, count(http), totalMs(http),
                count(redis), totalMs(redis),
                gc.stream().mapToLong(GarbageCollectorMXBean::getCollectionCount).sum(),
                gc.stream().mapToLong(GarbageCollectorMXBean::getCollectionTime).sum(),
                counterTotal("app.cache.requests", "result", "hit"),
                counterTotal("app.cache.requests", "result", "miss"),
                count(lock), totalMs(lock),
                counterTotal("app.lock.timeouts"),
                counterTotal("hikaricp.connections.timeout"),
                rateRejected.sum(), breakerRejected.sum(), breakerErrors.sum());
    }

    private Map<String, Long> statusDelta(Totals before, Totals now) {
        Map<String, Long> delta = new TreeMap<>();
        now.byStatus().forEach((status, total) -> {
            long change = total - before.byStatus().getOrDefault(status, 0L);
            if (change > 0) {
                delta.put(status, change);
            }
        });
        return delta;
    }

    private List<String> breakerStates() {
        List<String> states = new ArrayList<>();
        circuitBreakers.ifAvailable(registry -> registry.getAllCircuitBreakers()
                .forEach(b -> states.add(b.getName() + ":" + b.getState())));
        return states;
    }

    private Collection<Timer> requestTimers() {
        return meters.find("http.server.requests").timers().stream()
                .filter(t -> !String.valueOf(t.getId().getTag("uri")).startsWith("/actuator"))
                .toList();
    }

    private static long count(Collection<Timer> timers) {
        return timers.stream().mapToLong(Timer::count).sum();
    }

    private static double totalMs(Collection<Timer> timers) {
        return timers.stream().mapToDouble(t -> t.totalTime(TimeUnit.MILLISECONDS)).sum();
    }

    private static double average(double total, long count) {
        return count == 0 ? 0 : total / count;
    }

    private double counterTotal(String name, String... tags) {
        return meters.find(name).tags(tags).counters().stream().mapToDouble(Counter::count).sum();
    }

    private HikariPoolMXBean hikariPool() {
        return dataSource instanceof HikariDataSource h ? h.getHikariPoolMXBean() : null;
    }

    private AbstractProtocol<?> protocol() {
        if (webServerContext.getWebServer() instanceof TomcatWebServer server
                && server.getTomcat().getConnector().getProtocolHandler() instanceof AbstractProtocol<?> p) {
            return p;
        }
        return null;
    }

    private ThreadPoolExecutor threadPool() {
        AbstractProtocol<?> p = protocol();
        return p != null && p.getExecutor() instanceof ThreadPoolExecutor pool ? pool : null;
    }
}
