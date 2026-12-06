package com.choueib.facturestock.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiGatewayTest {

    private static final String SECRET = "gateway-test-secret-with-at-least-32-characters";
    private static final String CORS_ORIGIN = "http://localhost:5173";
    private static final MockWebServer BACKEND = startBackend();

    @LocalServerPort
    private int port;

    private WebTestClient client;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("INVOICE_SERVICE_URL", () -> BACKEND.url("/").toString());
        registry.add("app.jwt.secret", () -> SECRET);
    }

    @BeforeEach
    void setUp() throws InterruptedException {
        client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .responseTimeout(Duration.ofSeconds(10))
                .build();
        while (BACKEND.takeRequest(10, TimeUnit.MILLISECONDS) != null) {
            // Drain requests recorded by previous tests.
        }
    }

    @AfterAll
    static void stopBackend() throws IOException {
        BACKEND.shutdown();
    }

    @Test
    void requestWithoutTokenIsRejectedWith401() {
        int requestsBefore = BACKEND.getRequestCount();

        client.get().uri("/api/v1/clients")
                .exchange()
                .expectStatus().isUnauthorized();

        assertThat(BACKEND.getRequestCount()).isEqualTo(requestsBefore);
    }

    @Test
    void tamperedAndExpiredTokensAreRejected() throws Exception {
        int requestsBefore = BACKEND.getRequestCount();
        String valid = token(Duration.ofHours(1));
        String tampered = valid.substring(0, valid.length() - 1)
                + (valid.endsWith("A") ? "B" : "A");

        client.get().uri("/api/v1/clients")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tampered)
                .exchange()
                .expectStatus().isUnauthorized();

        client.get().uri("/api/v1/clients")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(Duration.ofMinutes(-5)))
                .exchange()
                .expectStatus().isUnauthorized();

        assertThat(BACKEND.getRequestCount()).isEqualTo(requestsBefore);
    }

    @Test
    void validTokenIsForwardedWithAuthorizationHeader() throws Exception {
        BACKEND.enqueue(new MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("[]"));
        String token = token(Duration.ofHours(1));

        client.get().uri("/api/v1/clients")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header(HttpHeaders.HOST, "localhost")
                .exchange()
                .expectStatus().isOk()
                .expectBody().json("[]");

        RecordedRequest request = BACKEND.takeRequest(2, TimeUnit.SECONDS);
        assertThat(request).isNotNull();
        assertThat(request.getPath()).isEqualTo("/api/v1/clients");
        assertThat(request.getHeader(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer " + token);
    }

    @Test
    void publicPathsNeedNoToken() {
        BACKEND.enqueue(new MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("{\"token\":\"jwt\",\"username\":\"admin\"}"));

        client.post().uri("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.HOST, "localhost")
                .bodyValue("{\"username\":\"admin\",\"password\":\"secret\"}")
                .exchange()
                .expectStatus().isOk();

        client.get().uri("/actuator/health")
                .exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("UP");
    }

    @Test
    void corsPreflightFromFrontendSucceeds() {
        WebTestClient.ResponseSpec response = client.options().uri("/api/v1/clients")
                .header(HttpHeaders.ORIGIN, CORS_ORIGIN)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, HttpMethod.GET.name())
                .header(HttpHeaders.HOST, "localhost")
                .exchange()
                .expectStatus().isOk();

        List<String> origins = response.returnResult(String.class)
                .getResponseHeaders().get(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
        assertThat(origins).containsExactly(CORS_ORIGIN);
    }

    @Test
    void corsHeadersAreNotDuplicated() throws Exception {
        BACKEND.enqueue(new MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, CORS_ORIGIN)
                .setHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true")
                .setBody("[]"));

        WebTestClient.ResponseSpec response = client.get().uri("/api/v1/clients")
                .header(HttpHeaders.ORIGIN, CORS_ORIGIN)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(Duration.ofHours(1)))
                .header(HttpHeaders.HOST, "localhost")
                .exchange()
                .expectStatus().isOk();

        HttpHeaders headers = response.returnResult(String.class).getResponseHeaders();
        assertThat(headers.get(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN))
                .containsExactly(CORS_ORIGIN);
        assertThat(headers.get(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS))
                .hasSize(1);
    }

    private String token(Duration validity) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("admin")
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(validity)))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }

    private static MockWebServer startBackend() {
        MockWebServer server = new MockWebServer();
        try {
            server.start();
        } catch (IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
        return server;
    }
}
