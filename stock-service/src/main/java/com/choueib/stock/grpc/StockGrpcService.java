package com.choueib.stock.grpc;

import com.choueib.stock.service.StockException;
import com.choueib.stock.service.StockItem;
import com.choueib.stock.service.StockLevelService;
import com.choueib.stock.service.StockLevelView;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import java.util.List;
import net.devh.boot.grpc.server.service.GrpcService;

@GrpcService
public class StockGrpcService extends StockServiceGrpc.StockServiceImplBase {

    private final StockLevelService stockLevelService;

    public StockGrpcService(StockLevelService stockLevelService) {
        this.stockLevelService = stockLevelService;
    }

    @Override
    public void getStock(GetStockRequest request, StreamObserver<StockLevel> responseObserver) {
        try {
            responseObserver.onNext(toProto(stockLevelService.get(request.getProductId())));
            responseObserver.onCompleted();
        } catch (Exception ex) {
            responseObserver.onError(toStatus(ex));
        }
    }

    @Override
    public void setStock(SetStockRequest request, StreamObserver<StockLevel> responseObserver) {
        try {
            responseObserver.onNext(toProto(
                    stockLevelService.set(request.getProductId(), request.getQuantity())));
            responseObserver.onCompleted();
        } catch (Exception ex) {
            responseObserver.onError(toStatus(ex));
        }
    }

    @Override
    public void reserveStock(ReserveStockRequest request,
                             StreamObserver<ReserveStockResponse> responseObserver) {
        try {
            List<StockLevelView> remaining =
                    stockLevelService.reserve(request.getReference(), toDomain(request.getItemsList()));
            responseObserver.onNext(toResponse(remaining));
            responseObserver.onCompleted();
        } catch (Exception ex) {
            responseObserver.onError(toStatus(ex));
        }
    }

    @Override
    public void releaseStock(ReserveStockRequest request,
                             StreamObserver<ReserveStockResponse> responseObserver) {
        try {
            List<StockLevelView> remaining =
                    stockLevelService.release(request.getReference(), toDomain(request.getItemsList()));
            responseObserver.onNext(toResponse(remaining));
            responseObserver.onCompleted();
        } catch (Exception ex) {
            responseObserver.onError(toStatus(ex));
        }
    }

    @Override
    public void streamStockLevels(StreamStockLevelsRequest request,
                                  StreamObserver<StockLevel> responseObserver) {
        try {
            for (StockLevelView level : stockLevelService.levels(
                    request.getLowStockOnly(), request.getThreshold())) {
                responseObserver.onNext(toProto(level));
            }
            responseObserver.onCompleted();
        } catch (Exception ex) {
            responseObserver.onError(toStatus(ex));
        }
    }

    private List<StockItem> toDomain(List<com.choueib.stock.grpc.StockItem> items) {
        return items.stream()
                .map(item -> new StockItem(item.getProductId(), item.getQuantity()))
                .toList();
    }

    private ReserveStockResponse toResponse(List<StockLevelView> views) {
        return ReserveStockResponse.newBuilder()
                .addAllRemaining(views.stream().map(this::toProto).toList())
                .build();
    }

    private StockLevel toProto(StockLevelView view) {
        return StockLevel.newBuilder()
                .setProductId(view.productId())
                .setQuantity(view.quantity())
                .build();
    }

    static StatusRuntimeException toStatus(Throwable throwable) {
        if (throwable instanceof StockException stockException) {
            Status status = switch (stockException.getKind()) {
                case NOT_FOUND -> Status.NOT_FOUND;
                case INSUFFICIENT_STOCK -> Status.FAILED_PRECONDITION;
                case INVALID -> Status.INVALID_ARGUMENT;
            };
            return status.withDescription(stockException.getMessage())
                    .withCause(stockException)
                    .asRuntimeException();
        }
        return Status.INTERNAL
                .withDescription("Unexpected stock service error")
                .withCause(throwable)
                .asRuntimeException();
    }
}
