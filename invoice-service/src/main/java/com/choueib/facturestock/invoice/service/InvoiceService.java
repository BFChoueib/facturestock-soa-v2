package com.choueib.facturestock.invoice.service;

import com.choueib.facturestock.invoice.client.StockClient;
import com.choueib.facturestock.invoice.client.TaxClient;
import com.choueib.facturestock.invoice.client.TaxResult;
import com.choueib.facturestock.invoice.domain.Client;
import com.choueib.facturestock.invoice.domain.Invoice;
import com.choueib.facturestock.invoice.domain.InvoiceLine;
import com.choueib.facturestock.invoice.domain.Product;
import com.choueib.facturestock.invoice.dto.InvoiceCreateRequest;
import com.choueib.facturestock.invoice.dto.InvoiceLineRequest;
import com.choueib.facturestock.invoice.dto.InvoiceLineResponse;
import com.choueib.facturestock.invoice.dto.InvoiceResponse;
import com.choueib.facturestock.invoice.repository.ClientRepository;
import com.choueib.facturestock.invoice.repository.InvoiceRepository;
import com.choueib.facturestock.invoice.repository.ProductRepository;
import com.choueib.facturestock.tax.ws.TaxableLine;
import com.choueib.stock.grpc.StockItem;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class InvoiceService {

    private static final Logger log = LoggerFactory.getLogger(InvoiceService.class);
    private static final int MONEY_SCALE = 3;

    private final ClientRepository clientRepository;
    private final ProductRepository productRepository;
    private final InvoiceRepository invoiceRepository;
    private final StockClient stockClient;
    private final TaxClient taxClient;
    private final TransactionTemplate transactionTemplate;

    public InvoiceService(ClientRepository clientRepository,
                          ProductRepository productRepository,
                          InvoiceRepository invoiceRepository,
                          StockClient stockClient,
                          TaxClient taxClient,
                          TransactionTemplate transactionTemplate) {
        this.clientRepository = clientRepository;
        this.productRepository = productRepository;
        this.invoiceRepository = invoiceRepository;
        this.stockClient = stockClient;
        this.taxClient = taxClient;
        this.transactionTemplate = transactionTemplate;
    }

    @Transactional(readOnly = true)
    public List<InvoiceResponse> findAll() {
        return invoiceRepository.findAll().stream()
                .map(invoice -> toResponse(invoice, false))
                .toList();
    }

    @Transactional(readOnly = true)
    public InvoiceResponse findById(Long id) {
        return toResponse(requireInvoice(id), false);
    }

    /**
     * Creation order is deliberate: tax first (side-effect free), stock reservation last
     * (compensable). Only the persistence step runs inside a database transaction.
     */
    public InvoiceResponse create(InvoiceCreateRequest request) {
        Client client = clientRepository.findById(request.clientId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Client " + request.clientId() + " not found"));

        List<ResolvedLine> resolved = new ArrayList<>();
        List<TaxableLine> taxLines = new ArrayList<>();
        List<StockItem> stockItems = new ArrayList<>();

        for (InvoiceLineRequest line : request.lines()) {
            if (line.quantity() == null || line.quantity() <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Quantity must be at least 1");
            }
            Product product = productRepository.findById(line.productId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                            "Product " + line.productId() + " not found"));

            BigDecimal amount = product.getPrice()
                    .multiply(BigDecimal.valueOf(line.quantity()))
                    .setScale(MONEY_SCALE, RoundingMode.HALF_UP);

            TaxableLine taxableLine = new TaxableLine();
            taxableLine.setDescription(product.getName());
            taxableLine.setAmount(amount);
            taxableLine.setCategory(product.getTaxCategory().name());
            taxLines.add(taxableLine);

            stockItems.add(StockItem.newBuilder()
                    .setProductId(product.getId())
                    .setQuantity(line.quantity())
                    .build());
            resolved.add(new ResolvedLine(product, line.quantity(), product.getPrice()));
        }

        TaxResult tax = taxClient.computeTax(taxLines);
        if (tax.degraded()) {
            log.warn("Invoice for client {} created in DEGRADED tax mode", client.getId());
        }

        String reference = "INV-PENDING-" + UUID.randomUUID();
        stockClient.reserve(reference, stockItems);

        try {
            Invoice saved = transactionTemplate.execute(status -> {
                Invoice invoice = new Invoice();
                invoice.setClient(client);
                invoice.setDate(LocalDate.now());
                invoice.setTotal(tax.totalIncludingTax());
                for (ResolvedLine line : resolved) {
                    InvoiceLine invoiceLine = new InvoiceLine();
                    invoiceLine.setProduct(line.product());
                    invoiceLine.setQuantity(line.quantity());
                    invoiceLine.setUnitPrice(line.unitPrice());
                    invoice.addLine(invoiceLine);
                }
                return invoiceRepository.save(invoice);
            });
            if (saved == null) {
                throw new IllegalStateException("Invoice persistence returned no entity");
            }
            return toResponse(saved, tax.degraded());
        } catch (RuntimeException persistenceFailure) {
            try {
                stockClient.release(reference, stockItems);
            } catch (RuntimeException compensationFailure) {
                log.error("COMPENSATION FAILED for reference {}", reference, compensationFailure);
            }
            throw persistenceFailure;
        }
    }

    private Invoice requireInvoice(Long id) {
        return invoiceRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Invoice " + id + " not found"));
    }

    private InvoiceResponse toResponse(Invoice invoice, boolean degraded) {
        List<InvoiceLineResponse> lines = invoice.getLines().stream()
                .map(line -> new InvoiceLineResponse(
                        line.getProduct().getId(),
                        line.getProduct().getName(),
                        line.getQuantity(),
                        line.getUnitPrice(),
                        line.getUnitPrice()
                                .multiply(BigDecimal.valueOf(line.getQuantity()))
                                .setScale(MONEY_SCALE, RoundingMode.HALF_UP)))
                .toList();
        return new InvoiceResponse(
                invoice.getId(),
                invoice.getNumber(),
                invoice.getDate(),
                invoice.getTotal(),
                degraded,
                new InvoiceResponse.ClientSummary(invoice.getClient().getId(), invoice.getClient().getName()),
                lines);
    }

    private record ResolvedLine(Product product, int quantity, BigDecimal unitPrice) {
    }
}
