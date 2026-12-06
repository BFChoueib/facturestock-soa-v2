package com.choueib.tax.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

@Entity
@Table(name = "tax_rate")
public class TaxRate {

    @Id
    @Column(name = "category", length = 30, nullable = false)
    private String category;

    @Column(name = "rate", precision = 6, scale = 4, nullable = false)
    private BigDecimal rate;

    protected TaxRate() {
    }

    public TaxRate(String category, BigDecimal rate) {
        this.category = category;
        this.rate = rate;
    }

    public String getCategory() {
        return category;
    }

    public BigDecimal getRate() {
        return rate;
    }
}
