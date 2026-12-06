package com.choueib.facturestock.invoice.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.choueib.facturestock.tax.ws.TaxableLine;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.oxm.jaxb.Jaxb2Marshaller;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.ws.client.core.WebServiceTemplate;
import org.springframework.ws.transport.http.ClientHttpRequestMessageSender;

/** Proves SOAP fault mapping and the degraded fallback when tax-service is unreachable. */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = TaxClientResilienceTest.TestApp.class)
@TestPropertySource(properties = {
        "resilience4j.retry.instances.tax.max-attempts=3",
        "resilience4j.retry.instances.tax.wait-duration=10ms",
        "resilience4j.retry.instances.tax.enable-exponential-backoff=true",
        "resilience4j.retry.instances.tax.exponential-backoff-multiplier=2",
        "resilience4j.retry.instances.tax.retry-exceptions=com.choueib.facturestock.invoice.client.DownstreamCallException",
        "resilience4j.circuitbreaker.instances.tax.sliding-window-size=6",
        "resilience4j.circuitbreaker.instances.tax.minimum-number-of-calls=3",
        "resilience4j.circuitbreaker.instances.tax.failure-rate-threshold=50",
        "resilience4j.circuitbreaker.instances.tax.wait-duration-in-open-state=60s",
        "resilience4j.circuitbreaker.instances.tax.permitted-number-of-calls-in-half-open-state=2",
        "resilience4j.circuitbreaker.instances.tax.automatic-transition-from-open-to-half-open-enabled=true",
        "resilience4j.circuitbreaker.instances.tax.ignore-exceptions=com.choueib.facturestock.invoice.client.DownstreamRefusedException"
})
class TaxClientResilienceTest {

    private static final AtomicInteger FAULT_REQUESTS = new AtomicInteger();
    private static final HttpServer FAULT_SERVER = startFaultServer();
    private static final String FAULT_URL =
            "http://127.0.0.1:" + FAULT_SERVER.getAddress().getPort() + "/ws";
    private static final String UNREACHABLE_URL = "http://127.0.0.1:1/ws";

    @Autowired
    @Qualifier("faultTaxClient")
    private TaxClient faultTaxClient;

    @Autowired
    @Qualifier("unreachableTaxClient")
    private TaxClient unreachableTaxClient;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @BeforeEach
    void reset() {
        FAULT_REQUESTS.set(0);
        circuitBreakerRegistry.circuitBreaker("tax").reset();
    }

    @Test
    void soapClientFaultBecomes422AndIsNotRetried() {
        assertThatThrownBy(() -> faultTaxClient.computeTax(lines()))
                .isInstanceOf(DownstreamRefusedException.class)
                .satisfies(ex -> assertThat(((DownstreamRefusedException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY))
                .hasMessageContaining("UNKNOWN_TAX_CATEGORY");

        assertThat(FAULT_REQUESTS).hasValue(1);
    }

    @Test
    void unreachableTaxServiceUsesDegradedFallback() {
        TaxResult result = unreachableTaxClient.computeTax(lines());

        assertThat(result.degraded()).isTrue();
        assertThat(result.totalExcludingTax()).isEqualByComparingTo("150.000");
        assertThat(result.totalTax()).isEqualByComparingTo("28.500");
        assertThat(result.stampDuty()).isEqualByComparingTo("1.000");
        assertThat(result.totalIncludingTax()).isEqualByComparingTo("179.500");
    }

    @Test
    void unreachableTaxServiceAcceptsTaxIdWithAWarning() {
        TaxIdValidation validation = unreachableTaxClient.validateTaxId("1234567A");

        assertThat(validation.valid()).isTrue();
        assertThat(validation.message()).contains("unavailable");
    }

    private List<TaxableLine> lines() {
        TaxableLine line = new TaxableLine();
        line.setDescription("Widget");
        line.setAmount(new BigDecimal("150.000"));
        line.setCategory("STANDARD");
        return List.of(line);
    }

    private static HttpServer startFaultServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/ws", exchange -> {
                FAULT_REQUESTS.incrementAndGet();
                exchange.getRequestBody().readAllBytes();
                String fault = """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <SOAP-ENV:Envelope xmlns:SOAP-ENV="http://schemas.xmlsoap.org/soap/envelope/">
                          <SOAP-ENV:Body>
                            <SOAP-ENV:Fault>
                              <faultcode>SOAP-ENV:Client</faultcode>
                              <faultstring>UNKNOWN_TAX_CATEGORY: 'XYZ' is not a known tax category</faultstring>
                            </SOAP-ENV:Fault>
                          </SOAP-ENV:Body>
                        </SOAP-ENV:Envelope>
                        """;
                byte[] body = fault.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/xml; charset=utf-8");
                exchange.sendResponseHeaders(500, body.length);
                try (OutputStream output = exchange.getResponseBody()) {
                    output.write(body);
                }
            });
            server.start();
            return server;
        } catch (IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
    static class TestApp {

        @Bean
        Jaxb2Marshaller taxMarshaller() {
            Jaxb2Marshaller marshaller = new Jaxb2Marshaller();
            marshaller.setContextPath("com.choueib.facturestock.tax.ws");
            return marshaller;
        }

        @Bean
        WebServiceTemplate faultWebServiceTemplate(Jaxb2Marshaller taxMarshaller) {
            return template(FAULT_URL, taxMarshaller);
        }

        @Bean
        WebServiceTemplate unreachableWebServiceTemplate(Jaxb2Marshaller taxMarshaller) {
            return template(UNREACHABLE_URL, taxMarshaller);
        }

        @Bean
        TaxClient faultTaxClient(WebServiceTemplate faultWebServiceTemplate) {
            return new TaxClient(faultWebServiceTemplate, new BigDecimal("0.19"), new BigDecimal("1.000"));
        }

        @Bean
        TaxClient unreachableTaxClient(WebServiceTemplate unreachableWebServiceTemplate) {
            return new TaxClient(unreachableWebServiceTemplate, new BigDecimal("0.19"), new BigDecimal("1.000"));
        }

        private WebServiceTemplate template(String uri, Jaxb2Marshaller marshaller) {
            SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
            factory.setConnectTimeout(Duration.ofMillis(2000));
            factory.setReadTimeout(Duration.ofMillis(3000));
            WebServiceTemplate template = new WebServiceTemplate();
            template.setDefaultUri(uri);
            template.setMarshaller(marshaller);
            template.setUnmarshaller(marshaller);
            template.setMessageSender(new ClientHttpRequestMessageSender(factory));
            return template;
        }
    }
}
