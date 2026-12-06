package com.choueib.facturestock.invoice.client;

/** Technical failure of a downstream call: retried and counted by the circuit breaker. */
public class DownstreamCallException extends RuntimeException {

    public DownstreamCallException(String message) {
        super(message);
    }

    public DownstreamCallException(String message, Throwable cause) {
        super(message, cause);
    }
}
