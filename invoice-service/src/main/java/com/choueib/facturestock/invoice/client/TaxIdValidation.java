package com.choueib.facturestock.invoice.client;

/** Result of the SOAP ValidateTaxId operation (a business answer, not a fault). */
public record TaxIdValidation(String taxId, boolean valid, String message) {
}
