package com.choueib.facturestock.invoice.dto;

import com.choueib.facturestock.invoice.domain.TaxCategory;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record ProductRequest(
        @NotBlank(message = "name must not be blank")
        @Size(max = 100, message = "name must be at most 100 characters")
        String name,

        @NotNull(message = "price must not be null")
        @DecimalMin(value = "0.00", message = "price must be positive")
        @Digits(integer = 9, fraction = 3, message = "price must have at most 3 decimals")
        BigDecimal price,

        @Min(value = 0, message = "stock must not be negative")
        int stock,

        TaxCategory taxCategory
) {
}
