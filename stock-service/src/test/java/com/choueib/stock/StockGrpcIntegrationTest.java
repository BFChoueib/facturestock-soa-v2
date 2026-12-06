package com.choueib.stock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.choueib.stock.grpc.GetStockRequest;
import com.choueib.stock.grpc.ReserveStockRequest;
import com.choueib.stock.grpc.SetStockRequest;
import com.choueib.stock.grpc.StockItem;
import com.choueib.stock.grpc.StockLevel;
import com.choueib.stock.grpc.StockServiceGrpc;
import com.choueib.stock.grpc.StreamStockLevelsRequest;
import com.choueib.stock.repository.StockEntryRepository;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(properties = {
        "grpc.server.in-process-name=test",
        "grpc.server.port=-1",
        "grpc.client.in-process.address=in-process:test",
        "spring.datasource.password=unused"
})
@Testcontainers
class StockGrpcIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private StockEntryRepository stockEntryRepository;

    @GrpcClient("in-process")
    private StockServiceGrpc.StockServiceBlockingStub stub;

    @BeforeEach
    void cleanDatabase() {
        stockEntryRepository.deleteAll();
    }

    @Test
    void setThenGetStock() {
        StockLevel set = stub.setStock(SetStockRequest.newBuilder()
                .setProductId(42L).setQuantity(7).build());

        assertThat(set.getProductId()).isEqualTo(42L);
        assertThat(set.getQuantity()).isEqualTo(7);
        assertThat(stub.getStock(GetStockRequest.newBuilder().setProductId(42L).build()).getQuantity())
                .isEqualTo(7);
    }

    @Test
    void getUnknownProductReturnsNotFound() {
        StatusRuntimeException error = statusOf(() ->
                stub.getStock(GetStockRequest.newBuilder().setProductId(999L).build()));

        assertThat(error.getStatus().getCode()).isEqualTo(Status.Code.NOT_FOUND);
    }

    @Test
    void reserveDecrementsStock() {
        stub.setStock(SetStockRequest.newBuilder().setProductId(1L).setQuantity(10).build());

        var response = stub.reserveStock(ReserveStockRequest.newBuilder()
                .setReference("INV-1")
                .addItems(StockItem.newBuilder().setProductId(1L).setQuantity(3))
                .build());

        assertThat(response.getRemainingList()).hasSize(1);
        assertThat(response.getRemaining(0).getQuantity()).isEqualTo(7);
        assertThat(stub.getStock(GetStockRequest.newBuilder().setProductId(1L).build()).getQuantity())
                .isEqualTo(7);
    }

    @Test
    void insufficientStockReturnsFailedPreconditionAndKeepsStock() {
        stub.setStock(SetStockRequest.newBuilder().setProductId(2L).setQuantity(1).build());

        StatusRuntimeException error = statusOf(() -> stub.reserveStock(ReserveStockRequest.newBuilder()
                .setReference("INV-2")
                .addItems(StockItem.newBuilder().setProductId(2L).setQuantity(2))
                .build()));

        assertThat(error.getStatus().getCode()).isEqualTo(Status.Code.FAILED_PRECONDITION);
        assertThat(stub.getStock(GetStockRequest.newBuilder().setProductId(2L).build()).getQuantity())
                .isEqualTo(1);
    }

    @Test
    void invalidQuantityReturnsInvalidArgument() {
        StatusRuntimeException error = statusOf(() -> stub.reserveStock(ReserveStockRequest.newBuilder()
                .setReference("INV-3")
                .addItems(StockItem.newBuilder().setProductId(3L).setQuantity(0))
                .build()));

        assertThat(error.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT);
    }

    @Test
    void releaseRestoresStock() {
        stub.setStock(SetStockRequest.newBuilder().setProductId(4L).setQuantity(10).build());
        stub.reserveStock(ReserveStockRequest.newBuilder()
                .setReference("INV-4")
                .addItems(StockItem.newBuilder().setProductId(4L).setQuantity(4))
                .build());

        var released = stub.releaseStock(ReserveStockRequest.newBuilder()
                .setReference("INV-4")
                .addItems(StockItem.newBuilder().setProductId(4L).setQuantity(4))
                .build());

        assertThat(released.getRemaining(0).getQuantity()).isEqualTo(10);
    }

    @Test
    void streamsAllStockLevels() {
        stub.setStock(SetStockRequest.newBuilder().setProductId(10L).setQuantity(5).build());
        stub.setStock(SetStockRequest.newBuilder().setProductId(11L).setQuantity(9).build());

        List<StockLevel> levels = collect(stub.streamStockLevels(
                StreamStockLevelsRequest.newBuilder().build()));

        assertThat(levels).extracting(StockLevel::getProductId).contains(10L, 11L);
    }

    @Test
    void streamsOnlyLowStockLevels() {
        stub.setStock(SetStockRequest.newBuilder().setProductId(20L).setQuantity(2).build());
        stub.setStock(SetStockRequest.newBuilder().setProductId(21L).setQuantity(50).build());

        List<StockLevel> levels = collect(stub.streamStockLevels(
                StreamStockLevelsRequest.newBuilder().setLowStockOnly(true).setThreshold(5).build()));

        assertThat(levels).extracting(StockLevel::getProductId).contains(20L).doesNotContain(21L);
    }

    private List<StockLevel> collect(Iterator<StockLevel> iterator) {
        List<StockLevel> levels = new ArrayList<>();
        iterator.forEachRemaining(levels::add);
        return levels;
    }

    private StatusRuntimeException statusOf(Runnable call) {
        try {
            call.run();
        } catch (StatusRuntimeException ex) {
            return ex;
        }
        throw new AssertionError("Expected a StatusRuntimeException");
    }
}
