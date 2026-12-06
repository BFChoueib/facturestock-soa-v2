package com.choueib.facturestock.invoice.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.choueib.stock.grpc.ReserveStockRequest;
import com.choueib.stock.grpc.ReserveStockResponse;
import com.choueib.stock.grpc.StockItem;
import com.choueib.stock.grpc.StockLevel;
import com.choueib.stock.grpc.StockServiceGrpc;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringExtension;

/**
 * Uses a real in-process gRPC server to prove status mapping, retry behaviour and the
 * resilience4j circuit breaker.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = StockClientResilienceTest.TestApp.class)
@TestPropertySource(properties = {
        "resilience4j.retry.instances.stock.max-attempts=3",
        "resilience4j.retry.instances.stock.wait-duration=10ms",
        "resilience4j.retry.instances.stock.enable-exponential-backoff=true",
        "resilience4j.retry.instances.stock.exponential-backoff-multiplier=2",
        "resilience4j.retry.instances.stock.retry-exceptions=com.choueib.facturestock.invoice.client.DownstreamCallException",
        "resilience4j.circuitbreaker.instances.stock.sliding-window-size=6",
        "resilience4j.circuitbreaker.instances.stock.minimum-number-of-calls=3",
        "resilience4j.circuitbreaker.instances.stock.failure-rate-threshold=50",
        "resilience4j.circuitbreaker.instances.stock.wait-duration-in-open-state=60s",
        "resilience4j.circuitbreaker.instances.stock.permitted-number-of-calls-in-half-open-state=2",
        "resilience4j.circuitbreaker.instances.stock.automatic-transition-from-open-to-half-open-enabled=true",
        "resilience4j.circuitbreaker.instances.stock.ignore-exceptions=com.choueib.facturestock.invoice.client.DownstreamRefusedException"
})
class StockClientResilienceTest {

    private static final String SERVER_NAME = "stock-resilience-test";

    @Autowired
    private StockClient stockClient;

    @Autowired
    private TestStockService stockService;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @BeforeEach
    void reset() {
        stockService.behavior = Behavior.OK;
        stockService.calls.set(0);
        circuitBreakerRegistry.circuitBreaker("stock").reset();
    }

    @Test
    void notFoundRefusalMapsTo404AndIsNotRetried() {
        stockService.behavior = Behavior.NOT_FOUND;

        assertThatThrownBy(() -> stockClient.reserve("ref-1", items()))
                .isInstanceOf(DownstreamRefusedException.class)
                .satisfies(ex -> assertThat(((DownstreamRefusedException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));

        assertThat(stockService.calls).hasValue(1);
        assertThat(circuitBreakerRegistry.circuitBreaker("stock").getState())
                .isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void failedPreconditionRefusalMapsTo409AndIsNotRetried() {
        stockService.behavior = Behavior.FAILED_PRECONDITION;

        assertThatThrownBy(() -> stockClient.reserve("ref-2", items()))
                .isInstanceOf(DownstreamRefusedException.class)
                .satisfies(ex -> assertThat(((DownstreamRefusedException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));

        assertThat(stockService.calls).hasValue(1);
    }

    @Test
    void invalidArgumentRefusalMapsTo400AndIsNotRetried() {
        stockService.behavior = Behavior.INVALID_ARGUMENT;

        assertThatThrownBy(() -> stockClient.reserve("ref-3", items()))
                .isInstanceOf(DownstreamRefusedException.class)
                .satisfies(ex -> assertThat(((DownstreamRefusedException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));

        assertThat(stockService.calls).hasValue(1);
    }

    @Test
    void unavailableIsRetriedThreeTimesThenBecomes503() {
        stockService.behavior = Behavior.UNAVAILABLE;

        assertThatThrownBy(() -> stockClient.reserve("ref-4", items()))
                .isInstanceOf(DownstreamUnavailableException.class)
                .satisfies(ex -> assertThat(((DownstreamUnavailableException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));

        assertThat(stockService.calls).hasValue(3);
    }

    @Test
    void circuitBreakerOpensAfterRepeatedFailuresAndStopsCallingTheServer() {
        stockService.behavior = Behavior.UNAVAILABLE;
        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker("stock");
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);

        assertThatThrownBy(() -> stockClient.reserve("ref-5", items()))
                .isInstanceOf(DownstreamUnavailableException.class);

        int callsAfterFirstFailure = stockService.calls.get();
        assertThat(callsAfterFirstFailure).isEqualTo(3);
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        assertThatThrownBy(() -> stockClient.reserve("ref-6", items()))
                .isInstanceOf(DownstreamUnavailableException.class);
        assertThat(stockService.calls).hasValue(callsAfterFirstFailure);
    }

    private List<StockItem> items() {
        return List.of(StockItem.newBuilder().setProductId(1L).setQuantity(2).build());
    }

    enum Behavior {
        OK,
        NOT_FOUND,
        FAILED_PRECONDITION,
        INVALID_ARGUMENT,
        UNAVAILABLE
    }

    static class TestStockService extends StockServiceGrpc.StockServiceImplBase {

        final AtomicInteger calls = new AtomicInteger();
        volatile Behavior behavior = Behavior.OK;

        @Override
        public void reserveStock(ReserveStockRequest request,
                                 StreamObserver<ReserveStockResponse> responseObserver) {
            calls.incrementAndGet();
            switch (behavior) {
                case OK -> {
                    ReserveStockResponse.Builder response = ReserveStockResponse.newBuilder();
                    for (StockItem item : request.getItemsList()) {
                        response.addRemaining(StockLevel.newBuilder()
                                .setProductId(item.getProductId())
                                .setQuantity(0)
                                .build());
                    }
                    responseObserver.onNext(response.build());
                    responseObserver.onCompleted();
                }
                case NOT_FOUND -> responseObserver.onError(Status.NOT_FOUND
                        .withDescription("Stock for product 1 not found").asRuntimeException());
                case FAILED_PRECONDITION -> responseObserver.onError(Status.FAILED_PRECONDITION
                        .withDescription("Insufficient stock for product 1").asRuntimeException());
                case INVALID_ARGUMENT -> responseObserver.onError(Status.INVALID_ARGUMENT
                        .withDescription("quantity must be positive").asRuntimeException());
                case UNAVAILABLE -> responseObserver.onError(Status.UNAVAILABLE
                        .withDescription("stock-service is down").asRuntimeException());
            }
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
    static class TestApp {

        @Bean
        TestStockService testStockService() {
            return new TestStockService();
        }

        @Bean(destroyMethod = "shutdownNow")
        Server inProcessServer(TestStockService testStockService) throws IOException {
            return InProcessServerBuilder.forName(SERVER_NAME)
                    .directExecutor()
                    .addService(testStockService)
                    .build()
                    .start();
        }

        @Bean(destroyMethod = "shutdownNow")
        ManagedChannel inProcessChannel() {
            return InProcessChannelBuilder.forName(SERVER_NAME).directExecutor().build();
        }

        @Bean
        StockServiceGrpc.StockServiceBlockingStub stockStub(ManagedChannel inProcessChannel) {
            return StockServiceGrpc.newBlockingStub(inProcessChannel);
        }

        @Bean
        StockClient stockClient(StockServiceGrpc.StockServiceBlockingStub stockStub) {
            return new StockClient(stockStub);
        }
    }
}
