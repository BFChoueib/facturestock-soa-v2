package com.choueib.facturestock.invoice.repository;

import com.choueib.facturestock.invoice.domain.Invoice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InvoiceRepository extends JpaRepository<Invoice, Long> {

    @Query("select count(i) > 0 from Invoice i where i.client.id = :clientId")
    boolean existsByClientId(@Param("clientId") Long clientId);

    @Query("select count(i) > 0 from Invoice i join i.lines l where l.product.id = :productId")
    boolean existsByProductId(@Param("productId") Long productId);
}
