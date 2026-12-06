package com.choueib.facturestock.invoice.dto;

import com.choueib.facturestock.invoice.domain.TaxCategory;
import java.math.BigDecimal;

public record ProductResponse(
        Long id,
        String name,
        BigDecimal price,
        int stock,
        TaxCategory taxCategory
) {
}
