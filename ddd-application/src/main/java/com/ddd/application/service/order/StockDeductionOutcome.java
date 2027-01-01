package com.ddd.application.service.order;

/**
 * Business result that an order use case can return to its caller.
 *
 * <p>The application layer determines the result from the domain and
 * persistence operations. The controller translates it into an HTTP status
 * and response. Database failures should be handled separately from these
 * business outcomes.
 */
public enum StockDeductionOutcome {
    /** The requested quantity was deducted. */
    DEDUCTED,

    /** The requested ticket item was missing. */
    ITEM_NOT_FOUND,

    /** The item exists and has fewer tickets available than requested. */
    INSUFFICIENT_STOCK
}
