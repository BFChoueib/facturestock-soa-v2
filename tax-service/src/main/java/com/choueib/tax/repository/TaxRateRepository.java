package com.choueib.tax.repository;

import com.choueib.tax.model.TaxRate;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TaxRateRepository extends JpaRepository<TaxRate, String> {
}
