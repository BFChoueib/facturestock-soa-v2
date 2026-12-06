package com.choueib.facturestock.invoice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.choueib.facturestock.invoice.client.StockClient;
import com.choueib.facturestock.invoice.client.TaxClient;
import com.choueib.facturestock.invoice.client.TaxResult;
import com.choueib.facturestock.invoice.repository.ClientRepository;
import com.choueib.facturestock.invoice.repository.InvoiceRepository;
import com.choueib.facturestock.invoice.repository.ProductRepository;
import com.choueib.stock.grpc.StockLevel;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(properties = {
        "spring.datasource.password=unused",
        "app.jwt.secret=integration-test-secret-with-32-characters-minimum",
        "app.admin.username=admin",
        "app.admin.password=admin-secret",
        "grpc.client.stock.address=static://localhost:1"
})
@AutoConfigureMockMvc
@Testcontainers
class InvoiceRestIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ClientRepository clientRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private InvoiceRepository invoiceRepository;

    @MockBean
    private StockClient stockClient;

    @MockBean
    private TaxClient taxClient;

    @BeforeEach
    void cleanDatabase() {
        invoiceRepository.deleteAll();
        productRepository.deleteAll();
        clientRepository.deleteAll();
    }

    @Test
    void clientCrudUsesExpectedStatusCodes() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/clients")
                        .with(jwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Acme","email":"contact@acme.tn",
                                 "phone":"+216 12 345 678","address":"Tunis"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", matchesPattern("/api/v1/clients/\\d+")))
                .andExpect(jsonPath("$.name").value("Acme"))
                .andReturn();

        long id = idOf(created);

        mockMvc.perform(get("/api/v1/clients/{id}", id).with(jwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("contact@acme.tn"));

        mockMvc.perform(put("/api/v1/clients/{id}", id)
                        .with(jwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Acme Updated","email":"new@acme.tn"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Acme Updated"));

        mockMvc.perform(delete("/api/v1/clients/{id}", id).with(jwt()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/clients/{id}", id).with(jwt()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Client " + id + " not found"));
    }

    @Test
    void invalidClientReturnsFieldErrors() throws Exception {
        mockMvc.perform(post("/api/v1/clients")
                        .with(jwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"","email":"not-an-email","phone":"abc"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.phone").exists());
    }

    @Test
    void deletingEntitiesUsedByAnInvoiceReturns409() throws Exception {
        long clientId = createClient("Acme");
        long productId = createProduct("Widget", "10.500", 10);
        when(taxClient.computeTax(anyList()))
                .thenReturn(new TaxResult(new BigDecimal("21.000"), new BigDecimal("3.990"),
                        new BigDecimal("1.000"), new BigDecimal("25.990"), false));
        when(stockClient.reserve(anyString(), anyList())).thenReturn(List.of());

        mockMvc.perform(post("/api/v1/invoices")
                        .with(jwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clientId":%d,"lines":[{"productId":%d,"quantity":2}]}
                                """.formatted(clientId, productId)))
                .andExpect(status().isCreated());

        mockMvc.perform(delete("/api/v1/clients/{id}", clientId).with(jwt()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        mockMvc.perform(delete("/api/v1/products/{id}", productId).with(jwt()))
                .andExpect(status().isConflict());
    }

    @Test
    void productStockComesFromStockService() throws Exception {
        long productId = createProduct("Widget", "10.000", 10);
        when(stockClient.levels(false, 0)).thenReturn(List.of(
                StockLevel.newBuilder().setProductId(productId).setQuantity(42).build()));

        mockMvc.perform(get("/api/v1/products").with(jwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].stock").value(42));

        mockMvc.perform(get("/api/v1/products/{id}", productId).with(jwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stock").value(42));
    }

    @Test
    void invoiceCreationReturns201WithTaxTotal() throws Exception {
        long clientId = createClient("Acme");
        long productId = createProduct("Widget", "12.500", 10);
        when(taxClient.computeTax(anyList()))
                .thenReturn(new TaxResult(new BigDecimal("25.000"), new BigDecimal("4.750"),
                        new BigDecimal("1.000"), new BigDecimal("30.750"), false));
        when(stockClient.reserve(anyString(), anyList())).thenReturn(List.of());

        MvcResult created = mockMvc.perform(post("/api/v1/invoices")
                        .with(jwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clientId":%d,"lines":[{"productId":%d,"quantity":2}]}
                                """.formatted(clientId, productId)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", matchesPattern("/api/v1/invoices/\\d+")))
                .andExpect(jsonPath("$.total").value(30.750))
                .andExpect(jsonPath("$.number", matchesPattern("INV-\\d{5}")))
                .andExpect(jsonPath("$.client.id").value(clientId))
                .andReturn();

        long invoiceId = idOf(created);
        mockMvc.perform(get("/api/v1/invoices/{id}", invoiceId).with(jwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[0].productId").value(productId))
                .andExpect(jsonPath("$.lines[0].quantity").value(2));
    }

    @Test
    void clientTaxIdIsValidatedThroughSoap() throws Exception {
        when(taxClient.validateTaxId("1234567A"))
                .thenReturn(new com.choueib.facturestock.invoice.client.TaxIdValidation(
                        "1234567A", true, "Tax ID is valid"));
        when(taxClient.validateTaxId("INVALID"))
                .thenReturn(new com.choueib.facturestock.invoice.client.TaxIdValidation(
                        "INVALID", false, "Invalid Tunisian tax ID format"));

        mockMvc.perform(post("/api/v1/clients")
                        .with(jwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Taxed Client","taxId":"1234567A"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.taxId").value("1234567A"));

        mockMvc.perform(post("/api/v1/clients")
                        .with(jwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Bad Tax Client","taxId":"INVALID"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid Tunisian tax ID format"));
    }

    @Test
    void requestsWithoutTokenAreRejected() throws Exception {
        mockMvc.perform(get("/api/v1/clients"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void loginSucceedsWithAdminCredentialsAndFailsOtherwise() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"admin","password":"admin-secret"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.username").value("admin"));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"admin","password":"wrong"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Wrong username or password"));
    }

    private long createClient(String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/clients")
                        .with(jwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s"}
                                """.formatted(name)))
                .andExpect(status().isCreated())
                .andReturn();
        return idOf(result);
    }

    private long createProduct(String name, String price, int stock) throws Exception {
        when(stockClient.set(anyLong(), anyInt())).thenAnswer(invocation ->
                StockLevel.newBuilder()
                        .setProductId(invocation.getArgument(0))
                        .setQuantity(invocation.getArgument(1))
                        .build());
        MvcResult result = mockMvc.perform(post("/api/v1/products")
                        .with(jwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","price":%s,"stock":%d}
                                """.formatted(name, price, stock)))
                .andExpect(status().isCreated())
                .andReturn();
        return idOf(result);
    }

    private long idOf(MvcResult result) throws Exception {
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(json.has("id")).isTrue();
        return json.get("id").asLong();
    }
}
