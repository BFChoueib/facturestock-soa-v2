package com.choueib.facturestock.invoice.dto;

public record ClientResponse(
        Long id,
        String name,
        String email,
        String phone,
        String address,
        String taxId
) {
}
