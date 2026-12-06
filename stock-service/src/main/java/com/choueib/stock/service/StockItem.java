package com.choueib.stock.service;

/** Domain input item, independent from the generated protobuf classes. */
public record StockItem(long productId, int quantity) {
}
