package com.choueib.tax.service;

import com.choueib.tax.model.TaxRate;
import com.choueib.tax.repository.TaxRateRepository;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Seeds the tax rate table at startup without overwriting rates an operator changed. */
@Component
public class TaxRateSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(TaxRateSeeder.class);

    private static final Map<String, BigDecimal> DEFAULT_RATES = new LinkedHashMap<>();

    static {
        DEFAULT_RATES.put("STANDARD", new BigDecimal("0.1900"));
        DEFAULT_RATES.put("INTERMEDIATE", new BigDecimal("0.1300"));
        DEFAULT_RATES.put("REDUCED", new BigDecimal("0.0700"));
        DEFAULT_RATES.put("EXEMPT", new BigDecimal("0.0000"));
    }

    private final TaxRateRepository taxRateRepository;

    public TaxRateSeeder(TaxRateRepository taxRateRepository) {
        this.taxRateRepository = taxRateRepository;
    }

    @Override
    public void run(ApplicationArguments args) {
        DEFAULT_RATES.forEach((category, rate) -> {
            if (!taxRateRepository.existsById(category)) {
                taxRateRepository.save(new TaxRate(category, rate));
                log.info("Seeded tax category {} with rate {}", category, rate);
            }
        });
    }
}
