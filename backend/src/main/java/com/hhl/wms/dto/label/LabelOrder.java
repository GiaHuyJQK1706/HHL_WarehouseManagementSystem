package com.hhl.wms.dto.label;

import com.hhl.wms.entity.OrderStatus;
import java.time.OffsetDateTime;

/**
 * Dữ liệu in trên 1 nhãn (Q-LB-1). {@code warehouse} chỉ null khi đơn chưa điều phối (status 0).
 */
public record LabelOrder(
        String orderCode,
        OrderStatus status,
        OffsetDateTime createdAt,
        Party supplier,
        Party receiver,
        Warehouse warehouse) {

    public record Party(String name, String address, String phone) {}

    public record Warehouse(String code, String name, String address) {}
}
