package com.choueib.facturestock.invoice.client;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Raised by fallbacks when a dependency stays unavailable after retries. */
public class DownstreamUnavailableException extends ResponseStatusException {

    public DownstreamUnavailableException() {
        super(HttpStatus.SERVICE_UNAVAILABLE,
                "Stock service is temporarily unavailable, please try again later");
    }
}
