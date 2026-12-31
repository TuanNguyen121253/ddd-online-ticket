package com.ddd.controller.model.vo;

/**
 * HTTP response data for a successful stock deduction.
 *
 * <p>A future controller can construct this payload after receiving a
 * successful application outcome and return it inside
 * {@link ResultMessage}. The response envelope carries the status and message.
 *
 * @param ticketItemId identifier of the inventory item
 * @param quantity number of tickets deducted
 */
public record StockDeductionResponse(long ticketItemId, int quantity) {
}
