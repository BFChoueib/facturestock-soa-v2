package com.choueib.stock.service;

/** Domain view of a stock level, independent from the generated protobuf classes. */
public record StockLevelView(long productId, int quantity) {
}
