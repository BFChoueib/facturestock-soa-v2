package com.choueib.facturestock.invoice.repository;

import com.choueib.facturestock.invoice.domain.Client;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ClientRepository extends JpaRepository<Client, Long> {
}
