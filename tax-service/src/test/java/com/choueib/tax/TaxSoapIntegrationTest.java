package com.choueib.tax;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.password=unused")
@Testcontainers
class TaxSoapIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void validatesAValidTaxId() {
        ResponseEntity<String> response = post(validateEnvelope("1234567A"));

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getBody())
                .containsPattern("<(\\w+:)?valid>true</(\\w+:)?valid>")
                .contains("taxId>1234567A<");
    }

    @Test
    void reportsAnInvalidTaxIdAsAResponseNotAFault() {
        ResponseEntity<String> response = post(validateEnvelope("12345"));

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getBody())
                .containsPattern("<(\\w+:)?valid>false</(\\w+:)?valid>")
                .contains("Invalid Tunisian tax ID format");
        assertThat(response.getBody()).doesNotContain("<faultcode>");
    }

    @Test
    void blankTaxIdProducesAClientFault() {
        ResponseEntity<String> response = post(validateEnvelope("   "));

        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody())
                .contains("Client")
                .contains("INVALID_REQUEST");
    }

    @Test
    void computesTotalsIncludingStampDuty() {
        ResponseEntity<String> response = post(computeEnvelope(
                "<tax:line><tax:description>Widget</tax:description><tax:amount>100.000</tax:amount><tax:category>STANDARD</tax:category></tax:line>"
                        + "<tax:line><tax:description>Book</tax:description><tax:amount>50.000</tax:amount><tax:category>REDUCED</tax:category></tax:line>"));

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getBody())
                .contains("totalExcludingTax>150.000<")
                .contains("totalTax>22.500<")
                .contains("stampDuty>1.000<")
                .contains("totalIncludingTax>173.500<");
    }

    @Test
    void unknownCategoryProducesAClientFault() {
        ResponseEntity<String> response = post(computeEnvelope(
                "<tax:line><tax:amount>10.000</tax:amount><tax:category>XYZ</tax:category></tax:line>"));

        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody())
                .contains("Client")
                .contains("UNKNOWN_TAX_CATEGORY: 'XYZ' is not a known tax category");
    }

    @Test
    void generatedWsdlContainsBothOperations() {
        String wsdl = restTemplate.getForObject("/ws/tax.wsdl", String.class);

        assertThat(wsdl).isNotNull();
        assertThat(wsdl)
                .contains("ValidateTaxId")
                .contains("ComputeTax")
                .contains("http://facturestock.com/tax/v1");
    }

    private ResponseEntity<String> post(String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("text/xml; charset=utf-8"));
        return restTemplate.postForEntity("/ws", new HttpEntity<>(body, headers), String.class);
    }

    private String validateEnvelope(String taxId) {
        return """
                <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                                  xmlns:tax="http://facturestock.com/tax/v1">
                  <soapenv:Header/>
                  <soapenv:Body>
                    <tax:ValidateTaxIdRequest>
                      <tax:taxId>%s</tax:taxId>
                    </tax:ValidateTaxIdRequest>
                  </soapenv:Body>
                </soapenv:Envelope>
                """.formatted(taxId);
    }

    private String computeEnvelope(String lines) {
        return """
                <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                                  xmlns:tax="http://facturestock.com/tax/v1">
                  <soapenv:Header/>
                  <soapenv:Body>
                    <tax:ComputeTaxRequest>%s</tax:ComputeTaxRequest>
                  </soapenv:Body>
                </soapenv:Envelope>
                """.formatted(lines);
    }
}
