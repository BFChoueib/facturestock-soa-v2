package com.choueib.facturestock.invoice.client;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * Business refusal from a partner (unknown product, insufficient stock, invalid tax
 * request). Never retried and ignored by the circuit breaker.
 */
public class DownstreamRefusedException extends ResponseStatusException {

    public DownstreamRefusedException(HttpStatus status, String reason) {
        super(status, reason);
    }
}
