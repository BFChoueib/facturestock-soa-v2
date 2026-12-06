package com.choueib.facturestock.invoice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.choueib.facturestock.invoice.client.DownstreamRefusedException;
import com.choueib.facturestock.invoice.client.StockClient;
import com.choueib.facturestock.invoice.client.TaxClient;
import com.choueib.facturestock.invoice.client.TaxResult;
import com.choueib.facturestock.invoice.domain.Client;
import com.choueib.facturestock.invoice.domain.Invoice;
import com.choueib.facturestock.invoice.domain.Product;
import com.choueib.facturestock.invoice.domain.TaxCategory;
import com.choueib.facturestock.invoice.dto.InvoiceCreateRequest;
import com.choueib.facturestock.invoice.dto.InvoiceLineRequest;
import com.choueib.facturestock.invoice.dto.InvoiceResponse;
import com.choueib.facturestock.invoice.repository.ClientRepository;
import com.choueib.facturestock.invoice.repository.InvoiceRepository;
import com.choueib.facturestock.invoice.repository.ProductRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class InvoiceServiceTest {

    @Mock
    private ClientRepository clientRepository;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private InvoiceRepository invoiceRepository;
    @Mock
    private StockClient stockClient;
    @Mock
    private TaxClient taxClient;
    @Mock
    private TransactionTemplate transactionTemplate;

    private InvoiceService service;

    @BeforeEach
    void setUp() {
        service = new InvoiceService(clientRepository, productRepository, invoiceRepository,
                stockClient, taxClient, transactionTemplate);
        lenient().when(transactionTemplate.execute(any())).thenAnswer(invocation -> {
            TransactionCallback<?> callback = invocation.getArgument(0);
            return callback.doInTransaction(org.mockito.Mockito.mock(TransactionStatus.class));
        });
    }

    @Test
    void createsInvoiceInTaxReservePersistOrder() {
        givenClientAndProduct(20, 3, "50.000");
        when(taxClient.computeTax(anyList()))
                .thenReturn(new TaxResult(new BigDecimal("300.000"), new BigDecimal("57.000"),
                        new BigDecimal("1.000"), new BigDecimal("358.000"), false));
        when(stockClient.reserve(anyString(), anyList())).thenReturn(List.of());
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(invocation -> {
            Invoice invoice = invocation.getArgument(0);
            ReflectionTestUtils.setField(invoice, "id", 7L);
            return invoice;
        });

        InvoiceResponse response = service.create(request(20, 3, 2));

        InOrder inOrder = org.mockito.Mockito.inOrder(taxClient, stockClient, invoiceRepository);
        inOrder.verify(taxClient).computeTax(anyList());
        inOrder.verify(stockClient).reserve(anyString(), anyList());
        inOrder.verify(invoiceRepository).save(any(Invoice.class));

        ArgumentCaptor<Invoice> captor = ArgumentCaptor.forClass(Invoice.class);
        verify(invoiceRepository).save(captor.capture());
        assertThat(captor.getValue().getTotal()).isEqualByComparingTo("358.000");
        assertThat(response.total()).isEqualByComparingTo("358.000");
        assertThat(response.number()).isEqualTo("INV-00007");
        assertThat(response.degraded()).isFalse();
    }

    @Test
    void releasesStockWhenPersistenceFails() {
        givenClientAndProduct(20, 3, "50.000");
        when(taxClient.computeTax(anyList()))
                .thenReturn(new TaxResult(new BigDecimal("100.000"), new BigDecimal("19.000"),
                        new BigDecimal("1.000"), new BigDecimal("120.000"), false));
        when(stockClient.reserve(anyString(), anyList())).thenReturn(List.of());
        when(invoiceRepository.save(any(Invoice.class))).thenThrow(new IllegalStateException("database down"));

        assertThatThrownBy(() -> service.create(request(20, 3, 1)))
                .isInstanceOf(IllegalStateException.class);

        verify(stockClient).release(anyString(), anyList());
    }

    @Test
    void propagatesStockRefusalWithoutPersisting() {
        givenClientAndProduct(20, 3, "50.000");
        when(taxClient.computeTax(anyList()))
                .thenReturn(new TaxResult(new BigDecimal("100.000"), new BigDecimal("19.000"),
                        new BigDecimal("1.000"), new BigDecimal("120.000"), false));
        when(stockClient.reserve(anyString(), anyList()))
                .thenThrow(new DownstreamRefusedException(HttpStatus.CONFLICT,
                        "Insufficient stock for product 3"));

        assertThatThrownBy(() -> service.create(request(20, 3, 2)))
                .isInstanceOf(DownstreamRefusedException.class)
                .hasMessageContaining("Insufficient stock");

        verify(invoiceRepository, never()).save(any(Invoice.class));
    }

    @Test
    void unknownClientIs404() {
        when(clientRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(request(99, 3, 1)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Client 99 not found");
    }

    @Test
    void unknownProductIs404() {
        Client client = client(20);
        when(clientRepository.findById(20L)).thenReturn(Optional.of(client));
        when(productRepository.findById(3L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(request(20, 3, 1)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Product 3 not found");
    }

    @Test
    void nonPositiveQuantityIs400() {
        Client client = client(20);
        when(clientRepository.findById(20L)).thenReturn(Optional.of(client));

        assertThatThrownBy(() -> service.create(request(20, 3, 0)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Quantity must be at least 1");
    }

    @Test
    void degradedTaxFlagIsPropagated() {
        givenClientAndProduct(20, 3, "50.000");
        when(taxClient.computeTax(anyList()))
                .thenReturn(new TaxResult(new BigDecimal("100.000"), new BigDecimal("19.000"),
                        new BigDecimal("1.000"), new BigDecimal("120.000"), true));
        when(stockClient.reserve(anyString(), anyList())).thenReturn(List.of());
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(invocation -> {
            Invoice invoice = invocation.getArgument(0);
            ReflectionTestUtils.setField(invoice, "id", 8L);
            return invoice;
        });

        InvoiceResponse response = service.create(request(20, 3, 1));

        assertThat(response.degraded()).isTrue();
        assertThat(response.total()).isEqualByComparingTo("120.000");
    }

    @Test
    void sendsProductTaxCategoryOnTaxLines() {
        givenClientAndProduct(20, 3, "50.000");
        Product product = productRepository.findById(3L).orElseThrow();
        product.setTaxCategory(TaxCategory.REDUCED);
        when(taxClient.computeTax(anyList()))
                .thenReturn(new TaxResult(new BigDecimal("100.000"), new BigDecimal("7.000"),
                        new BigDecimal("1.000"), new BigDecimal("108.000"), false));
        when(stockClient.reserve(anyString(), anyList())).thenReturn(List.of());
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(invocation -> {
            Invoice invoice = invocation.getArgument(0);
            ReflectionTestUtils.setField(invoice, "id", 9L);
            return invoice;
        });

        service.create(request(20, 3, 1));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<com.choueib.facturestock.tax.ws.TaxableLine>> captor =
                ArgumentCaptor.forClass(List.class);
        verify(taxClient).computeTax(captor.capture());
        assertThat(captor.getValue()).singleElement()
                .satisfies(line -> assertThat(line.getCategory()).isEqualTo("REDUCED"));
    }

    private void givenClientAndProduct(long clientId, long productId, String price) {
        Client client = client(clientId);
        Product product = new Product();
        ReflectionTestUtils.setField(product, "id", productId);
        product.setName("Widget");
        product.setPrice(new BigDecimal(price));
        product.setStock(10);
        product.setTaxCategory(TaxCategory.STANDARD);
        when(clientRepository.findById(clientId)).thenReturn(Optional.of(client));
        when(productRepository.findById(productId)).thenReturn(Optional.of(product));
    }

    private Client client(long id) {
        Client client = new Client();
        ReflectionTestUtils.setField(client, "id", id);
        client.setName("Acme");
        return client;
    }

    private InvoiceCreateRequest request(long clientId, long productId, int quantity) {
        return new InvoiceCreateRequest(clientId,
                List.of(new InvoiceLineRequest(productId, quantity)));
    }
}
