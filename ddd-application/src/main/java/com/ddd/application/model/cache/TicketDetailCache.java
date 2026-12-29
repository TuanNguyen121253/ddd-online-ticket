package com.ddd.application.model.cache;

import com.ddd.domain.model.entity.TicketDetail;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Internal cache wrapper carrying {@link TicketDetail} alongside cache-consistency metadata ({@code version}).
 *
 * <p><b>Why this class lives in {@code ddd-application} (not {@code ddd-domain} or {@code ddd-infrastructure}):</b>
 * <ul>
 *   <li><b>Domain isolation ({@code ddd-domain}):</b> Cache versioning is an application-level L1/L2
 *       synchronization concern, not a core business rule. Keeping {@code TicketDetailCache} out of
 *       {@code ddd-domain} prevents cache concerns from leaking into pure domain entities.</li>
 *   <li><b>Infrastructure decoupling ({@code ddd-infrastructure}):</b> {@code RedisInfrasService} uses
 *       generic serialization ({@code getObject(key, Class<T>)}), so {@code ddd-infrastructure} does not
 *       need to depend on this class, preserving downward dependency flow.</li>
 *   <li><b>API boundary separation ({@code TicketDetailDTO}):</b> {@code TicketDetailDTO} shapes outward
 *       HTTP responses for {@code ddd-controller}, whereas {@code TicketDetailCache} encapsulates internal
 *       cache metadata so {@code version} never leaks to external REST clients.</li>
 * </ul>
 *
 * <p><b>Why this follows the Open/Closed Principle ("O" in SOLID):</b>
 * <ul>
 *   <li>{@link TicketDetail} remains <b>closed for modification</b>—we do not alter the core domain
 *       entity whenever caching requirements (such as {@code version}, TTL metadata, or cache flags) evolve.</li>
 *   <li>Instead, we <b>extend behavior via composition</b> by wrapping {@link TicketDetail} inside
 *       {@code TicketDetailCache}.</li>
 * </ul>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class TicketDetailCache {

    private TicketDetail ticketDetail;
    private Long version;

    /**
     * Fluent builder setter for {@link TicketDetail}.
     *
     * <p><b>WARNING — Guava L1 Shared Reference &amp; Thread-Safety:</b>
     * <ul>
     *   <li>This method mutates {@code this} and stores the direct {@link TicketDetail} reference
     *       (it does <b>not</b> create a defensive copy).</li>
     *   <li>Because Guava L1 returns the exact same {@code TicketDetailCache} and {@link TicketDetail}
     *       instances in JVM heap to thousands of concurrent threads, <b>only call {@code withTicketDetail}
     *       when constructing a new entry before putting it into L1</b>, and <b>never mutate</b>
     *       {@code ticketDetail} fields after it is cached.</li>
     * </ul>
     */
    public TicketDetailCache withTicketDetail(TicketDetail ticketDetail) {
        this.ticketDetail = ticketDetail;
        return this;
    }

    /**
     * Fluent builder setter for cache {@code version}.
     *
     * <p><b>WARNING:</b> Only call when constructing a new {@code TicketDetailCache} instance prior to
     * storing it in Guava L1 or Redis L2—never mutate {@code version} in place on an already-cached L1 object.
     */
    public TicketDetailCache withVersion(Long version) {
        this.version = version;
        return this;
    }

//    /**
//     * Returns a shallow defensive copy of the cached {@link TicketDetail}.
//     *
//     * <p><b>When to use {@code withCopy()}:</b>
//     * <ul>
//     *   <li><b>Use it</b> if any caller or downstream service modifies fields on the returned
//     *       {@link TicketDetail}. Because Guava L1 returns the exact same Java object reference in JVM heap
//     *       to all concurrent threads, mutating it without copying corrupts the L1 cache for every user.</li>
//     *   <li><b>Skip it (read-only fast path)</b> when callers only read fields (e.g., mapping directly to
//     *       {@link com.ddd.application.model.TicketDetailDTO} in {@code TicketDetailMapper}), avoiding
//     *       extra object allocations and GC overhead at 20,000+ RPS.</li>
//     * </ul>
//     */
//    public TicketDetail withCopy() {
//        if (this.ticketDetail == null) {
//            return null;
//        }
//        TicketDetail copy = new TicketDetail();
//        BeanUtils.copyProperties(this.ticketDetail, copy);
//        return copy;
//    }
}
