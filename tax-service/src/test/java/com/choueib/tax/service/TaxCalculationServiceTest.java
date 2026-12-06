package com.choueib.tax.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.choueib.tax.exception.InvalidTaxRequestException;
import com.choueib.tax.exception.UnknownTaxCategoryException;
import com.choueib.tax.model.TaxRate;
import com.choueib.tax.repository.TaxRateRepository;
import com.choueib.tax.ws.ComputeTaxRequest;
import com.choueib.tax.ws.ComputeTaxResponse;
import com.choueib.tax.ws.TaxableLine;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TaxCalculationServiceTest {

    @Mock
    private TaxRateRepository taxRateRepository;

    private TaxCalculationService service;

    @BeforeEach
    void setUp() {
        service = new TaxCalculationService(taxRateRepository, new BigDecimal("1.000"));
    }

    @Test
    void computesTheReferenceExampleWithStampDuty() {
        when(taxRateRepository.findById("STANDARD"))
                .thenReturn(Optional.of(new TaxRate("STANDARD", new BigDecimal("0.1900"))));
        when(taxRateRepository.findById("REDUCED"))
                .thenReturn(Optional.of(new TaxRate("REDUCED", new BigDecimal("0.0700"))));

        ComputeTaxRequest request = new ComputeTaxRequest();
        request.getLine().add(line("Widget", "100.000", "STANDARD"));
        request.getLine().add(line("Book", "50.000", "REDUCED"));

        ComputeTaxResponse response = service.compute(request);

        assertThat(response.getTotalExcludingTax()).isEqualByComparingTo("150.000");
        assertThat(response.getTotalTax()).isEqualByComparingTo("22.500");
        assertThat(response.getStampDuty()).isEqualByComparingTo("1.000");
        assertThat(response.getTotalIncludingTax()).isEqualByComparingTo("173.500");
        assertThat(response.getLine()).hasSize(2);
        assertThat(response.getLine().get(0).getTaxAmount()).isEqualByComparingTo("19.000");
        assertThat(response.getLine().get(1).getTaxAmount()).isEqualByComparingTo("3.500");
    }

    @Test
    void defaultsMissingCategoryToStandard() {
        when(taxRateRepository.findById("STANDARD"))
                .thenReturn(Optional.of(new TaxRate("STANDARD", new BigDecimal("0.1900"))));

        ComputeTaxRequest request = new ComputeTaxRequest();
        request.getLine().add(line("Widget", "10.000", null));

        ComputeTaxResponse response = service.compute(request);

        assertThat(response.getLine().get(0).getCategory()).isEqualTo("STANDARD");
        assertThat(response.getLine().get(0).getTaxAmount()).isEqualByComparingTo("1.900");
    }

    @Test
    void roundsTaxHalfUpToThreeDecimals() {
        when(taxRateRepository.findById("STANDARD"))
                .thenReturn(Optional.of(new TaxRate("STANDARD", new BigDecimal("0.1900"))));

        ComputeTaxRequest request = new ComputeTaxRequest();
        request.getLine().add(line("Odd", "33.333", "STANDARD"));

        ComputeTaxResponse response = service.compute(request);

        assertThat(response.getLine().get(0).getTaxAmount()).isEqualByComparingTo("6.333");
    }

    @Test
    void rejectsUnknownCategory() {
        when(taxRateRepository.findById(anyString())).thenReturn(Optional.empty());

        ComputeTaxRequest request = new ComputeTaxRequest();
        request.getLine().add(line("Luxury", "100.000", "XYZ"));

        assertThatThrownBy(() -> service.compute(request))
                .isInstanceOf(UnknownTaxCategoryException.class)
                .hasMessage("UNKNOWN_TAX_CATEGORY: 'XYZ' is not a known tax category");
    }

    @Test
    void rejectsEmptyRequestAndNegativeAmounts() {
        assertThatThrownBy(() -> service.compute(new ComputeTaxRequest()))
                .isInstanceOf(InvalidTaxRequestException.class)
                .hasMessageContaining("INVALID_REQUEST");

        ComputeTaxRequest negative = new ComputeTaxRequest();
        negative.getLine().add(line("Refund", "-1.000", "STANDARD"));
        assertThatThrownBy(() -> service.compute(negative))
                .isInstanceOf(InvalidTaxRequestException.class)
                .hasMessageContaining("INVALID_REQUEST");
    }

    private TaxableLine line(String description, String amount, String category) {
        TaxableLine line = new TaxableLine();
        line.setDescription(description);
        line.setAmount(new BigDecimal(amount));
        line.setCategory(category);
        return line;
    }
}
