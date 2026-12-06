package com.choueib.facturestock.invoice.dto;

import java.math.BigDecimal;

public record InvoiceLineResponse(
        Long productId,
        String productName,
        int quantity,
        BigDecimal unitPrice,
        BigDecimal lineTotal
) {
}
