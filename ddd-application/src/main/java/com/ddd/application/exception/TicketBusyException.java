package com.ddd.application.exception;

/** Thrown when a request could not get the ticket lock and the cache is still empty. */
public class TicketBusyException extends RuntimeException {

    public TicketBusyException(Long ticketId) {
        super("Ticket " + ticketId + " is busy, please retry");
    }
}