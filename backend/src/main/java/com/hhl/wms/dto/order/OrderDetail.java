package com.hhl.wms.dto.order;

import com.hhl.wms.dto.master.FailReasonDto;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * {@code data} của API-06: thông tin đơn và lịch sử (mới nhất trước, luôn ≥ 1 dòng vì tạo đơn đã
 * ghi 1 dòng). {@code warehouse} = {@code null} khi đơn chưa điều phối (status 0).
 */
public record OrderDetail(
        String orderCode,
        OffsetDateTime createdAt,
        int status,
        String statusName,
        boolean canConfirmDelivery,
        WarehouseDetail warehouse,
        OffsetDateTime storedAt,
        OffsetDateTime deliveredAt,
        int failCount,
        OffsetDateTime returnedAt,
        PartyDetail supplier,
        PartyDetail receiver,
        List<History> histories) {

    public record WarehouseDetail(String code, String name, String address) {}

    public record PartyDetail(
            String name,
            String address,
            String phone,
            String email,
            double latitude,
            double longitude) {}

    /**
     * 1 lần đổi trạng thái. {@code warehouseCode} = {@code null} ở dòng tạo đơn (Q-14); {@code
     * failReason} chỉ có ở dòng Giao thất bại; {@code performedBy} là username hoặc {@code system}.
     */
    public record History(
            OffsetDateTime performedAt,
            int status,
            String statusName,
            String warehouseCode,
            FailReasonDto failReason,
            String performedBy) {}
}
