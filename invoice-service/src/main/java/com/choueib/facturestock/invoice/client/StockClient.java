package com.choueib.facturestock.invoice.client;

import com.choueib.stock.grpc.ReserveStockRequest;
import com.choueib.stock.grpc.SetStockRequest;
import com.choueib.stock.grpc.StockItem;
import com.choueib.stock.grpc.StockLevel;
import com.choueib.stock.grpc.StockServiceGrpc;
import com.choueib.stock.grpc.StreamStockLevelsRequest;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * gRPC client for stock-service. Every call carries a 2000 ms deadline. Refusals are mapped
 * to business HTTP statuses and never retried; technical failures are retried three times
 * (exponential backoff) and counted by the "stock" circuit breaker.
 */
@Component
public class StockClient {

    private static final Logger log = LoggerFactory.getLogger(StockClient.class);
    private static final long DEADLINE_MS = 2000L;

    private final StockServiceGrpc.StockServiceBlockingStub stub;

    public StockClient(@GrpcClient("stock") StockServiceGrpc.StockServiceBlockingStub stub) {
        this.stub = stub;
    }

    @Retry(name = "stock", fallbackMethod = "reserveFallback")
    @CircuitBreaker(name = "stock", fallbackMethod = "reserveCircuitFallback")
    public List<StockLevel> reserve(String reference, List<StockItem> items) {
        ReserveStockRequest request = ReserveStockRequest.newBuilder()
                .setReference(reference)
                .addAllItems(items)
                .build();
        try {
            return stub.withDeadlineAfter(DEADLINE_MS, TimeUnit.MILLISECONDS)
                    .reserveStock(request)
                    .getRemainingList();
        } catch (StatusRuntimeException ex) {
            throw mapStatus(ex);
        }
    }

    @Retry(name = "stock", fallbackMethod = "releaseFallback")
    @CircuitBreaker(name = "stock", fallbackMethod = "releaseCircuitFallback")
    public void release(String reference, List<StockItem> items) {
        ReserveStockRequest request = ReserveStockRequest.newBuilder()
                .setReference(reference)
                .addAllItems(items)
                .build();
        try {
            stub.withDeadlineAfter(DEADLINE_MS, TimeUnit.MILLISECONDS).releaseStock(request);
        } catch (StatusRuntimeException ex) {
            throw mapStatus(ex);
        }
    }

    @Retry(name = "stock", fallbackMethod = "setFallback")
    @CircuitBreaker(name = "stock", fallbackMethod = "setCircuitFallback")
    public StockLevel set(long productId, int quantity) {
        SetStockRequest request = SetStockRequest.newBuilder()
                .setProductId(productId)
                .setQuantity(quantity)
                .build();
        try {
            return stub.withDeadlineAfter(DEADLINE_MS, TimeUnit.MILLISECONDS).setStock(request);
        } catch (StatusRuntimeException ex) {
            throw mapStatus(ex);
        }
    }

    @Retry(name = "stock", fallbackMethod = "levelsFallback")
    @CircuitBreaker(name = "stock", fallbackMethod = "levelsCircuitFallback")
    public List<StockLevel> levels(boolean lowStockOnly, int threshold) {
        StreamStockLevelsRequest request = StreamStockLevelsRequest.newBuilder()
                .setLowStockOnly(lowStockOnly)
                .setThreshold(threshold)
                .build();
        try {
            Iterator<StockLevel> iterator =
                    stub.withDeadlineAfter(DEADLINE_MS, TimeUnit.MILLISECONDS)
                            .streamStockLevels(request);
            List<StockLevel> levels = new ArrayList<>();
            while (iterator.hasNext()) {
                levels.add(iterator.next());
            }
            return levels;
        } catch (StatusRuntimeException ex) {
            throw mapStatus(ex);
        }
    }

    private List<StockLevel> reserveCircuitFallback(String reference, List<StockItem> items, Throwable throwable) {
        throw asCallFailure("Stock reservation", throwable);
    }

    private List<StockLevel> reserveFallback(String reference, List<StockItem> items, Throwable throwable) {
        throw asUnavailable("Stock reservation", throwable);
    }

    private void releaseCircuitFallback(String reference, List<StockItem> items, Throwable throwable) {
        throw asCallFailure("Stock release", throwable);
    }

    private void releaseFallback(String reference, List<StockItem> items, Throwable throwable) {
        log.error("COMPENSATION FAILED for reference {}: {}", reference, throwable.toString());
    }

    private StockLevel setCircuitFallback(long productId, int quantity, Throwable throwable) {
        throw asCallFailure("Stock set", throwable);
    }

    private StockLevel setFallback(long productId, int quantity, Throwable throwable) {
        throw asUnavailable("Stock set", throwable);
    }

    private List<StockLevel> levelsCircuitFallback(boolean lowStockOnly, int threshold, Throwable throwable) {
        throw asCallFailure("Stock levels", throwable);
    }

    private List<StockLevel> levelsFallback(boolean lowStockOnly, int threshold, Throwable throwable) {
        throw asUnavailable("Stock levels", throwable);
    }

    private RuntimeException asCallFailure(String operation, Throwable throwable) {
        if (throwable instanceof DownstreamRefusedException refused) {
            return refused;
        }
        if (throwable instanceof DownstreamCallException call) {
            return call;
        }
        return new DownstreamCallException(operation + " failed", throwable);
    }

    private RuntimeException asUnavailable(String operation, Throwable throwable) {
        if (throwable instanceof DownstreamRefusedException refused) {
            return refused;
        }
        log.warn("{} unavailable after retries: {}", operation, throwable.toString());
        return new DownstreamUnavailableException();
    }

    static RuntimeException mapStatus(StatusRuntimeException exception) {
        Status status = exception.getStatus();
        String description = status.getDescription();
        return switch (status.getCode()) {
            case NOT_FOUND -> new DownstreamRefusedException(HttpStatus.NOT_FOUND,
                    description != null ? description : "Stock not found");
            case FAILED_PRECONDITION -> new DownstreamRefusedException(HttpStatus.CONFLICT,
                    description != null ? description : "Stock operation refused");
            case INVALID_ARGUMENT -> new DownstreamRefusedException(HttpStatus.BAD_REQUEST,
                    description != null ? description : "Invalid stock request");
            default -> new DownstreamCallException(
                    "Stock service call failed with " + status.getCode(), exception);
        };
    }
}
