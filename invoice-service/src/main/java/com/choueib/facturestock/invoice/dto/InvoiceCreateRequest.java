package com.choueib.facturestock.invoice.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;

public record InvoiceCreateRequest(
        @NotNull(message = "clientId must not be null")
        Long clientId,

        @NotEmpty(message = "lines must not be empty")
        List<@Valid InvoiceLineRequest> lines
) {
}
