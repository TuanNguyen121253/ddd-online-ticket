package com.ddd.application.service.order;

public enum StockDeductionMode {
    NON_IDEMPOTENT_DECREMENT,
    COMPARE_AND_SWAP
}
