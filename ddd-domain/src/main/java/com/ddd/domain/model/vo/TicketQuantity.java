package com.ddd.domain.model.vo;

/**
 * The positive number of tickets requested in one purchase.
 *
 * <p>The application layer constructs this value when preparing a stock
 * deduction. Domain code can then rely on the quantity being positive.
 * Available inventory is a separate value and may be zero. The conditional
 * database update still decides whether enough stock remains.
 */
public record TicketQuantity(int value) {
    public TicketQuantity {
        if (value <= 0) {
            throw new IllegalArgumentException("Ticket quantity must be positive");
        }
    }
}
