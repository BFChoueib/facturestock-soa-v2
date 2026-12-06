package com.choueib.tax.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.choueib.tax.exception.InvalidTaxRequestException;
import org.junit.jupiter.api.Test;

class TaxIdValidatorTest {

    private final TaxIdValidator validator = new TaxIdValidator();

    @Test
    void acceptsSevenDigitsAndCheckLetter() {
        assertThat(validator.validate("1234567A").valid()).isTrue();
    }

    @Test
    void acceptsIdentifierWithSlashSuffix() {
        TaxIdValidator.ValidationResult result = validator.validate("1234567A/A/B/123");
        assertThat(result.valid()).isTrue();
        assertThat(result.taxId()).isEqualTo("1234567A/A/B/123");
    }

    @Test
    void trimsAndUppercasesInput() {
        TaxIdValidator.ValidationResult result = validator.validate("  1234567a ");
        assertThat(result.valid()).isTrue();
        assertThat(result.taxId()).isEqualTo("1234567A");
    }

    @Test
    void rejectsLetterIInCheckPosition() {
        assertThat(validator.validate("1234567I").valid()).isFalse();
    }

    @Test
    void rejectsLetterOInCheckPosition() {
        assertThat(validator.validate("1234567O").valid()).isFalse();
    }

    @Test
    void rejectsLetterUInCheckPosition() {
        assertThat(validator.validate("1234567U").valid()).isFalse();
    }

    @Test
    void rejectsTooFewDigits() {
        assertThat(validator.validate("123456A").valid()).isFalse();
    }

    @Test
    void rejectsTooManyDigits() {
        assertThat(validator.validate("12345678A").valid()).isFalse();
    }

    @Test
    void rejectsNonDigitPrefix() {
        assertThat(validator.validate("12345AA").valid()).isFalse();
    }

    @Test
    void acceptsLowercaseSuffixAfterNormalization() {
        assertThat(validator.validate("1234567a/a/b/123").valid()).isTrue();
        assertThat(validator.validate("1234567A/a/b/123").valid()).isTrue();
    }

    @Test
    void rejectsMalformedSuffix() {
        assertThat(validator.validate("1234567A/A/B/12").valid()).isFalse();
    }

    @Test
    void rejectsSuffixWithExtraSegment() {
        assertThat(validator.validate("1234567A/A/B/123/X").valid()).isFalse();
    }

    @Test
    void rejectsSpecialCharacters() {
        assertThat(validator.validate("12345-7A").valid()).isFalse();
    }

    @Test
    void blankIdentifierIsARequestError() {
        assertThatThrownBy(() -> validator.validate("   "))
                .isInstanceOf(InvalidTaxRequestException.class)
                .hasMessageContaining("INVALID_REQUEST");
    }

    @Test
    void nullIdentifierIsARequestError() {
        assertThatThrownBy(() -> validator.validate(null))
                .isInstanceOf(InvalidTaxRequestException.class)
                .hasMessageContaining("INVALID_REQUEST");
    }
}
