package com.choueib.tax.service;

import com.choueib.tax.exception.InvalidTaxRequestException;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Validates Tunisian tax identifiers. The canonical form is 7 digits followed by a
 * check letter (I, O and U excluded), optionally completed by /L/L/NNN.
 */
@Component
public class TaxIdValidator {

    private static final Pattern TAX_ID_PATTERN =
            Pattern.compile("^\\d{7}[A-HJ-NP-TV-Z](/[A-Z]/[A-Z]/\\d{3})?$");

    public ValidationResult validate(String rawTaxId) {
        String taxId = normalize(rawTaxId);
        if (!TAX_ID_PATTERN.matcher(taxId).matches()) {
            return new ValidationResult(taxId, false,
                    "Invalid Tunisian tax ID format, expected 7 digits followed by a check letter");
        }
        return new ValidationResult(taxId, true, "Tax ID is valid");
    }

    /** Trims and uppercases the identifier; a blank value is a request error (SOAP fault). */
    public String normalize(String rawTaxId) {
        if (rawTaxId == null || rawTaxId.isBlank()) {
            throw new InvalidTaxRequestException("taxId must not be blank");
        }
        return rawTaxId.trim().toUpperCase(Locale.ROOT);
    }

    public record ValidationResult(String taxId, boolean valid, String message) {
    }
}
