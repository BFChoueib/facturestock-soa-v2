package com.choueib.stock.service;

import com.choueib.stock.model.StockEntry;
import com.choueib.stock.repository.StockEntryRepository;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stock business rules, deliberately independent of gRPC types.
 * Reservation and release merge duplicate product ids, lock the rows and check every
 * line before mutating anything (all-or-nothing inside one database transaction).
 */
@Service
public class StockLevelService {

    private final StockEntryRepository stockEntryRepository;

    public StockLevelService(StockEntryRepository stockEntryRepository) {
        this.stockEntryRepository = stockEntryRepository;
    }

    @Transactional(readOnly = true)
    public StockLevelView get(long productId) {
        requireValidProductId(productId);
        return stockEntryRepository.findById(productId)
                .map(this::view)
                .orElseThrow(() -> new StockException(StockException.Kind.NOT_FOUND,
                        "Stock for product " + productId + " not found"));
    }

    @Transactional
    public StockLevelView set(long productId, int quantity) {
        requireValidProductId(productId);
        if (quantity < 0) {
            throw new StockException(StockException.Kind.INVALID, "Quantity must not be negative");
        }
        StockEntry entry = stockEntryRepository.findById(productId)
                .orElseGet(() -> new StockEntry(productId, 0));
        entry.setQuantity(quantity);
        return view(stockEntryRepository.save(entry));
    }

    @Transactional
    public List<StockLevelView> reserve(String reference, List<StockItem> items) {
        Map<Long, Integer> requested = mergeAndValidate(items);
        List<StockEntry> entries = lockAll(requested.keySet());

        for (StockEntry entry : entries) {
            int wanted = requested.get(entry.getProductId());
            if (entry.getQuantity() < wanted) {
                throw new StockException(StockException.Kind.INSUFFICIENT_STOCK,
                        "Insufficient stock for product " + entry.getProductId()
                                + ": requested " + wanted + ", available " + entry.getQuantity());
            }
        }
        roleLog(reference);
        for (StockEntry entry : entries) {
            entry.setQuantity(entry.getQuantity() - requested.get(entry.getProductId()));
        }
        stockEntryRepository.saveAll(entries);
        return entries.stream().map(this::view).toList();
    }

    @Transactional
    public List<StockLevelView> release(String reference, List<StockItem> items) {
        Map<Long, Integer> released = mergeAndValidate(items);
        List<StockEntry> entries = lockAll(released.keySet());

        for (StockEntry entry : entries) {
            long updated = (long) entry.getQuantity() + released.get(entry.getProductId());
            if (updated > Integer.MAX_VALUE) {
                throw new StockException(StockException.Kind.INVALID,
                        "Quantity overflow for product " + entry.getProductId());
            }
            entry.setQuantity((int) updated);
        }
        roleLog(reference);
        stockEntryRepository.saveAll(entries);
        return entries.stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public List<StockLevelView> levels(boolean lowStockOnly, int threshold) {
        List<StockEntry> entries = lowStockOnly
                ? stockEntryRepository.findByQuantityLessThanEqualOrderByProductIdAsc(threshold)
                : stockEntryRepository.findAllByOrderByProductIdAsc();
        return entries.stream().map(this::view).toList();
    }

    private Map<Long, Integer> mergeAndValidate(List<StockItem> items) {
        if (items == null || items.isEmpty()) {
            throw new StockException(StockException.Kind.INVALID, "At least one stock item is required");
        }
        Map<Long, Integer> merged = new TreeMap<>();
        for (StockItem item : items) {
            if (item.productId() <= 0) {
                throw new StockException(StockException.Kind.INVALID, "product_id must be positive");
            }
            if (item.quantity() <= 0) {
                throw new StockException(StockException.Kind.INVALID, "quantity must be positive");
            }
            int total = merged.merge(item.productId(), item.quantity(), StockLevelService::safeAdd);
            if (total < 0) {
                throw new StockException(StockException.Kind.INVALID, "quantity must be positive");
            }
        }
        return merged;
    }

    private List<StockEntry> lockAll(Iterable<Long> ids) {
        List<Long> idList = java.util.stream.StreamSupport.stream(ids.spliterator(), false).toList();
        List<StockEntry> entries = stockEntryRepository.findAllForUpdate(idList);
        if (entries.size() != idList.size()) {
            List<Long> found = entries.stream().map(StockEntry::getProductId).toList();
            Long missing = idList.stream().filter(id -> !found.contains(id)).findFirst().orElse(null);
            throw new StockException(StockException.Kind.NOT_FOUND, "Stock for product " + missing + " not found");
        }
        return entries;
    }

    private static int safeAdd(int left, int right) {
        long sum = (long) left + right;
        if (sum > Integer.MAX_VALUE) {
            throw new StockException(StockException.Kind.INVALID, "Quantity overflow while merging duplicate items");
        }
        return (int) sum;
    }

    private void roleLog(String reference) {
        // The reference is useful for tracing; logging keeps the service stateless.
        org.slf4j.LoggerFactory.getLogger(StockLevelService.class)
                .info("Stock mutation applied for reference {}", reference);
    }

    private void requireValidProductId(long productId) {
        if (productId <= 0) {
            throw new StockException(StockException.Kind.INVALID, "product_id must be positive");
        }
    }

    private StockLevelView view(StockEntry entry) {
        return new StockLevelView(entry.getProductId(), entry.getQuantity());
    }
}
