package com.ddd.controller.exception;

import com.ddd.application.exception.TicketBusyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/** Turns TicketBusyException into HTTP 503, so Vegeta counts it as a failure, not a success. */
@RestControllerAdvice
public class TicketExceptionHandler {

    @ExceptionHandler(TicketBusyException.class)
    public ResponseEntity<Map<String, Object>> handleBusy(TicketBusyException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("success", false, "code", 503, "message", e.getMessage()));
    }
}