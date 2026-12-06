package com.choueib.facturestock.invoice.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record InvoiceResponse(
        Long id,
        String number,
        LocalDate date,
        BigDecimal total,
        boolean degraded,
        ClientSummary client,
        List<InvoiceLineResponse> lines
) {
    public record ClientSummary(Long id, String name) {
    }
}
