package com.choueib.facturestock.invoice.service;

import com.choueib.facturestock.invoice.client.DownstreamUnavailableException;
import com.choueib.facturestock.invoice.client.StockClient;
import com.choueib.facturestock.invoice.domain.Product;
import com.choueib.facturestock.invoice.domain.TaxCategory;
import com.choueib.facturestock.invoice.dto.ProductRequest;
import com.choueib.facturestock.invoice.dto.ProductResponse;
import com.choueib.facturestock.invoice.repository.InvoiceRepository;
import com.choueib.facturestock.invoice.repository.ProductRepository;
import com.choueib.stock.grpc.StockLevel;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ProductService {

    private static final Logger log = LoggerFactory.getLogger(ProductService.class);
    private static final int MONEY_SCALE = 3;

    private final ProductRepository productRepository;
    private final InvoiceRepository invoiceRepository;
    private final StockClient stockClient;

    public ProductService(ProductRepository productRepository,
                          InvoiceRepository invoiceRepository,
                          StockClient stockClient) {
        this.productRepository = productRepository;
        this.invoiceRepository = invoiceRepository;
        this.stockClient = stockClient;
    }

    @Transactional(readOnly = true)
    public List<ProductResponse> findAll() {
        Map<Long, Integer> stocks = remoteStocks();
        return productRepository.findAll().stream()
                .map(product -> toResponse(product,
                        stocks.getOrDefault(product.getId(), product.getStock())))
                .toList();
    }

    @Transactional(readOnly = true)
    public ProductResponse findById(Long id) {
        Product product = requireProduct(id);
        Map<Long, Integer> stocks = remoteStocks();
        return toResponse(product, stocks.getOrDefault(product.getId(), product.getStock()));
    }

    public ProductResponse create(ProductRequest request) {
        Product product = new Product();
        apply(product, request);
        Product saved = productRepository.save(product);
        try {
            StockLevel level = stockClient.set(saved.getId(), saved.getStock());
            return toResponse(saved, level.getQuantity());
        } catch (RuntimeException ex) {
            log.warn("Rolling back product {} because stock-service SetStock failed", saved.getId());
            productRepository.deleteById(saved.getId());
            throw ex;
        }
    }

    public ProductResponse update(Long id, ProductRequest request) {
        Product product = requireProduct(id);
        apply(product, request);
        Product saved = productRepository.save(product);
        StockLevel level = stockClient.set(saved.getId(), saved.getStock());
        return toResponse(saved, level.getQuantity());
    }

    @Transactional
    public void delete(Long id) {
        Product product = requireProduct(id);
        if (invoiceRepository.existsByProductId(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Product " + id + " is used by an invoice");
        }
        productRepository.delete(product);
    }

    /** One-time migration: creates the stock records missing from stock-service. */
    public int syncStock() {
        Set<Long> existing = stockClient.levels(false, 0).stream()
                .map(StockLevel::getProductId)
                .collect(Collectors.toSet());
        int created = 0;
        for (Product product : productRepository.findAll()) {
            if (!existing.contains(product.getId())) {
                stockClient.set(product.getId(), product.getStock());
                created++;
            }
        }
        return created;
    }

    private Map<Long, Integer> remoteStocks() {
        try {
            return stockClient.levels(false, 0).stream()
                    .collect(Collectors.toMap(StockLevel::getProductId, StockLevel::getQuantity));
        } catch (DownstreamUnavailableException ex) {
            log.warn("Stock service unavailable, falling back to locally stored stock values");
            return Map.of();
        }
    }

    private Product requireProduct(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Product " + id + " not found"));
    }

    private void apply(Product product, ProductRequest request) {
        product.setName(request.name());
        product.setPrice(request.price().setScale(MONEY_SCALE, RoundingMode.HALF_UP));
        product.setStock(request.stock());
        product.setTaxCategory(request.taxCategory() == null ? TaxCategory.STANDARD : request.taxCategory());
    }

    private ProductResponse toResponse(Product product, int stock) {
        return new ProductResponse(product.getId(), product.getName(), product.getPrice(),
                stock, product.getTaxCategory());
    }
}
