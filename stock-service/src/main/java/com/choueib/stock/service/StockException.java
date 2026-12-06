package com.choueib.stock.service;

/** Business failure of the stock domain, translated to a gRPC status by the grpc layer. */
public class StockException extends RuntimeException {

    public enum Kind {
        NOT_FOUND,
        INSUFFICIENT_STOCK,
        INVALID
    }

    private final Kind kind;

    public StockException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind getKind() {
        return kind;
    }
}
