package com.hhl.wms.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hhl.wms.entity.OrderStatus;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;

/** Ràng buộc của 1 dòng lịch sử được chặn trong Java trước khi tới DB. */
class HistoryEntryTest {

    private static final OffsetDateTime AT = OffsetDateTime.parse("2026-12-07T14:30:05+07:00");

    @Test
    void factoriesSetStatusWarehouseAndReason() {
        assertThat(HistoryEntry.created(1, "admin", AT))
                .extracting(HistoryEntry::status, HistoryEntry::warehouseId)
                .containsExactly(OrderStatus.NEW, null);
        assertThat(HistoryEntry.failed(1, 7, "LD2", "admin", AT))
                .extracting(HistoryEntry::status, HistoryEntry::failReasonCode)
                .containsExactly(OrderStatus.FAILED, "LD2");
        assertThat(HistoryEntry.returned(1, 7, HistoryEntry.SYSTEM, AT))
                .extracting(HistoryEntry::status, HistoryEntry::performedBy)
                .containsExactly(OrderStatus.RETURNED, "system");
    }

    @Test
    void reasonOnlyAllowedForFailed() {
        assertThatThrownBy(() -> new HistoryEntry(1, 7L, OrderStatus.DELIVERED, "LD1", "admin", AT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HistoryEntry(1, 7L, OrderStatus.FAILED, null, "admin", AT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void warehouseNullOnlyForNewOrder() {
        assertThatThrownBy(() -> new HistoryEntry(1, 7L, OrderStatus.NEW, null, "admin", AT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HistoryEntry(1, null, OrderStatus.STORED, null, "admin", AT))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
