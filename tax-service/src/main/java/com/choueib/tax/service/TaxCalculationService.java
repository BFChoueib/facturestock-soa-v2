package com.choueib.tax.service;

import com.choueib.tax.exception.InvalidTaxRequestException;
import com.choueib.tax.exception.UnknownTaxCategoryException;
import com.choueib.tax.model.TaxRate;
import com.choueib.tax.repository.TaxRateRepository;
import com.choueib.tax.ws.ComputeTaxRequest;
import com.choueib.tax.ws.ComputeTaxResponse;
import com.choueib.tax.ws.TaxableLine;
import com.choueib.tax.ws.TaxedLine;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Computes VAT per line (HALF_UP to 3 decimals) plus exactly one stamp duty per request.
 * Rates are read from the tax_rate table so the tax authority can change them at runtime.
 */
@Service
public class TaxCalculationService {

    private static final int SCALE = 3;
    private static final String DEFAULT_CATEGORY = "STANDARD";

    private final TaxRateRepository taxRateRepository;
    private final BigDecimal stampDuty;

    public TaxCalculationService(TaxRateRepository taxRateRepository,
                                 @Value("${app.tax.stamp-duty:1.000}") BigDecimal stampDuty) {
        this.taxRateRepository = taxRateRepository;
        this.stampDuty = stampDuty.setScale(SCALE, RoundingMode.HALF_UP);
    }

    @Transactional(readOnly = true)
    public ComputeTaxResponse compute(ComputeTaxRequest request) {
        if (request == null || request.getLine().isEmpty()) {
            throw new InvalidTaxRequestException("at least one taxable line is required");
        }

        ComputeTaxResponse response = new ComputeTaxResponse();
        BigDecimal totalExcludingTax = BigDecimal.ZERO;
        BigDecimal totalTax = BigDecimal.ZERO;

        for (TaxableLine line : request.getLine()) {
            if (line.getAmount() == null || line.getAmount().signum() < 0) {
                throw new InvalidTaxRequestException("line amount must be zero or positive");
            }
            String category = normalizeCategory(line.getCategory());
            TaxRate taxRate = taxRateRepository.findById(category)
                    .orElseThrow(() -> new UnknownTaxCategoryException(category));

            BigDecimal amount = line.getAmount().setScale(SCALE, RoundingMode.HALF_UP);
            BigDecimal taxAmount = amount.multiply(taxRate.getRate()).setScale(SCALE, RoundingMode.HALF_UP);

            TaxedLine taxedLine = new TaxedLine();
            taxedLine.setDescription(line.getDescription());
            taxedLine.setAmountExcludingTax(amount);
            taxedLine.setCategory(category);
            taxedLine.setRate(taxRate.getRate());
            taxedLine.setTaxAmount(taxAmount);
            response.getLine().add(taxedLine);

            totalExcludingTax = totalExcludingTax.add(amount);
            totalTax = totalTax.add(taxAmount);
        }

        totalExcludingTax = totalExcludingTax.setScale(SCALE, RoundingMode.HALF_UP);
        totalTax = totalTax.setScale(SCALE, RoundingMode.HALF_UP);
        response.setTotalExcludingTax(totalExcludingTax);
        response.setTotalTax(totalTax);
        response.setStampDuty(stampDuty);
        response.setTotalIncludingTax(totalExcludingTax.add(totalTax).add(stampDuty).setScale(SCALE, RoundingMode.HALF_UP));
        return response;
    }

    private String normalizeCategory(String category) {
        if (category == null || category.isBlank()) {
            return DEFAULT_CATEGORY;
        }
        return category.trim().toUpperCase(Locale.ROOT);
    }
}
