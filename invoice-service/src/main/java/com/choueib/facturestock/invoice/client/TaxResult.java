package com.choueib.facturestock.invoice.client;

import java.math.BigDecimal;

/**
 * Result of a tax computation. degraded=true means the local fallback was used because
 * the tax-authority partner was unavailable.
 */
public record TaxResult(
        BigDecimal totalExcludingTax,
        BigDecimal totalTax,
        BigDecimal stampDuty,
        BigDecimal totalIncludingTax,
        boolean degraded
) {
}
