package com.choueib.stock.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.choueib.stock.model.StockEntry;
import com.choueib.stock.repository.StockEntryRepository;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class StockLevelServiceTest {

    @Mock
    private StockEntryRepository stockEntryRepository;

    private StockLevelService service;

    @BeforeEach
    void setUp() {
        service = new StockLevelService(stockEntryRepository);
    }

    @Test
    void reserveRemovesQuantity() {
        StockEntry entry = new StockEntry(1L, 10);
        when(stockEntryRepository.findAllForUpdate(anyCollection())).thenReturn(List.of(entry));

        List<StockLevelView> remaining = service.reserve("INV-1", List.of(new StockItem(1L, 3)));

        assertThat(entry.getQuantity()).isEqualTo(7);
        assertThat(remaining).containsExactly(new StockLevelView(1L, 7));
    }

    @Test
    void insufficientStockChangesNothing() {
        StockEntry entry = new StockEntry(1L, 2);
        when(stockEntryRepository.findAllForUpdate(anyCollection())).thenReturn(List.of(entry));

        assertThatThrownBy(() -> service.reserve("INV-2", List.of(new StockItem(1L, 3))))
                .isInstanceOf(StockException.class)
                .extracting("kind").isEqualTo(StockException.Kind.INSUFFICIENT_STOCK);

        assertThat(entry.getQuantity()).isEqualTo(2);
        verify(stockEntryRepository, never()).saveAll(anyCollection());
    }

    @Test
    void reservationIsAllOrNothingAcrossProducts() {
        StockEntry enough = new StockEntry(1L, 10);
        StockEntry notEnough = new StockEntry(2L, 1);
        when(stockEntryRepository.findAllForUpdate(anyCollection()))
                .thenReturn(List.of(enough, notEnough));

        assertThatThrownBy(() -> service.reserve("INV-3",
                List.of(new StockItem(1L, 5), new StockItem(2L, 2))))
                .isInstanceOf(StockException.class);

        assertThat(enough.getQuantity()).isEqualTo(10);
        assertThat(notEnough.getQuantity()).isEqualTo(1);
    }

    @Test
    void duplicateProductIdsAreMerged() {
        StockEntry entry = new StockEntry(1L, 10);
        when(stockEntryRepository.findAllForUpdate(anyCollection())).thenReturn(List.of(entry));

        List<StockLevelView> remaining = service.reserve("INV-4",
                List.of(new StockItem(1L, 2), new StockItem(1L, 3)));

        assertThat(entry.getQuantity()).isEqualTo(5);
        assertThat(remaining).containsExactly(new StockLevelView(1L, 5));
    }

    @Test
    void unknownProductIsRejected() {
        StockEntry entry = new StockEntry(1L, 10);
        when(stockEntryRepository.findAllForUpdate(anyCollection())).thenReturn(List.of(entry));

        assertThatThrownBy(() -> service.reserve("INV-5",
                List.of(new StockItem(1L, 1), new StockItem(2L, 1))))
                .isInstanceOf(StockException.class)
                .hasMessageContaining("product 2")
                .extracting("kind").isEqualTo(StockException.Kind.NOT_FOUND);
    }

    @Test
    void emptyListIsRejected() {
        assertThatThrownBy(() -> service.reserve("INV-6", List.of()))
                .isInstanceOf(StockException.class)
                .extracting("kind").isEqualTo(StockException.Kind.INVALID);
    }

    @Test
    void releaseAddsQuantity() {
        StockEntry entry = new StockEntry(1L, 5);
        when(stockEntryRepository.findAllForUpdate(anyCollection())).thenReturn(List.of(entry));

        List<StockLevelView> remaining = service.release("INV-7", List.of(new StockItem(1L, 3)));

        assertThat(entry.getQuantity()).isEqualTo(8);
        assertThat(remaining).containsExactly(new StockLevelView(1L, 8));
    }

    @Test
    void negativeSetIsRejected() {
        assertThatThrownBy(() -> service.set(1L, -1))
                .isInstanceOf(StockException.class)
                .extracting("kind").isEqualTo(StockException.Kind.INVALID);

        verify(stockEntryRepository, never()).save(org.mockito.ArgumentMatchers.any());
    }
}
