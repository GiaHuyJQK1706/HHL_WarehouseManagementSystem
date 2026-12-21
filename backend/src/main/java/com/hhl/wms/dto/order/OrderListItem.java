package com.hhl.wms.dto.order;

import java.time.OffsetDateTime;

/** 1 dòng của API-04. {@code warehouse} = {@code null} khi đơn chưa điều phối (status 0). */
public record OrderListItem(
        String orderCode,
        OffsetDateTime createdAt,
        int status,
        String statusName,
        WarehouseRef warehouse,
        PartyView supplier,
        PartyView receiver,
        OffsetDateTime storedAt,
        OffsetDateTime deliveredAt,
        int failCount,
        OffsetDateTime returnedAt) {

    public record WarehouseRef(String code, String name) {}

    /** Thông tin 1 bên hiển thị ở danh sách (không có tọa độ). */
    public record PartyView(String name, String address, String phone, String email) {}
}
