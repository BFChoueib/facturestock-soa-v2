package com.choueib.stock.repository;

import com.choueib.stock.model.StockEntry;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StockEntryRepository extends JpaRepository<StockEntry, Long> {

    /** Locks all matching rows in product-id order to avoid deadlocks between concurrent reservations. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from StockEntry s where s.productId in :ids order by s.productId")
    List<StockEntry> findAllForUpdate(@Param("ids") Collection<Long> ids);

    List<StockEntry> findAllByOrderByProductIdAsc();

    List<StockEntry> findByQuantityLessThanEqualOrderByProductIdAsc(int threshold);
}
