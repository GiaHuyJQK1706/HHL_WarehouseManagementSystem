package com.hhl.wms.common;

import com.hhl.wms.entity.OrderStatus;
import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * 1 dòng {@code order_history} (thiết kế 2.2 bảng ⑥): trạng thái sau thay đổi, kho tại thời điểm
 * ghi, lý do (chỉ khi giao thất bại), người và thời điểm thực hiện.
 *
 * <p>Dùng factory theo từng nghiệp vụ thay vì constructor để không truyền sai tổ hợp. Constructor
 * vẫn kiểm tra lại 2 ràng buộc của bảng, báo lỗi ngay trong Java thay vì đợi DB:
 *
 * <ul>
 *   <li>Đơn mới (0) không có kho; các trạng thái khác bắt buộc có kho;
 *   <li>Có lý do khi và chỉ khi trạng thái là Giao thất bại (3) — {@code ck_history_reason}.
 * </ul>
 */
public record HistoryEntry(
        long orderId,
        Long warehouseId,
        OrderStatus status,
        String failReasonCode,
        String performedBy,
        OffsetDateTime performedAt) {

    /** {@code performed_by} của batch (BATCH-01 chạy theo lịch, BATCH-02). */
    public static final String SYSTEM = "system";

    public HistoryEntry {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(performedBy, "performedBy");
        Objects.requireNonNull(performedAt, "performedAt");
        if ((status == OrderStatus.NEW) != (warehouseId == null)) {
            throw new IllegalArgumentException("warehouseId must be null iff status is NEW");
        }
        if ((status == OrderStatus.FAILED) != (failReasonCode != null)) {
            throw new IllegalArgumentException("failReasonCode is required iff status is FAILED");
        }
    }

    /** Tạo đơn (F-03): trạng thái 0, chưa có kho. */
    public static HistoryEntry created(long orderId, String by, OffsetDateTime at) {
        return new HistoryEntry(orderId, null, OrderStatus.NEW, null, by, at);
    }

    /** Điều phối vào kho (F-05): trạng thái 1. */
    public static HistoryEntry stored(
            long orderId, long warehouseId, String by, OffsetDateTime at) {
        return new HistoryEntry(orderId, warehouseId, OrderStatus.STORED, null, by, at);
    }

    /** Giao thành công (F-08): trạng thái 2. */
    public static HistoryEntry delivered(
            long orderId, long warehouseId, String by, OffsetDateTime at) {
        return new HistoryEntry(orderId, warehouseId, OrderStatus.DELIVERED, null, by, at);
    }

    /** Giao thất bại (F-08): trạng thái 3 kèm mã lý do LD1–LD5. */
    public static HistoryEntry failed(
            long orderId, long warehouseId, String reasonCode, String by, OffsetDateTime at) {
        Objects.requireNonNull(reasonCode, "reasonCode");
        return new HistoryEntry(orderId, warehouseId, OrderStatus.FAILED, reasonCode, by, at);
    }

    /** Hoàn hàng (F-09): trạng thái 4, luôn do batch nên người thực hiện là {@link #SYSTEM}. */
    public static HistoryEntry returned(long orderId, long warehouseId, OffsetDateTime at) {
        return new HistoryEntry(orderId, warehouseId, OrderStatus.RETURNED, null, SYSTEM, at);
    }
}
