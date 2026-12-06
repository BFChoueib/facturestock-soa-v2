package com.choueib.facturestock.invoice.web;

import java.time.Instant;
import java.util.Map;

/** Single error envelope used by every handled failure. */
public record ApiError(Instant timestamp, int status, String message, Map<String, String> errors) {
}
