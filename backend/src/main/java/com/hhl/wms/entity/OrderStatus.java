package com.hhl.wms.entity;

import java.util.Arrays;

/** Trạng thái đơn, lưu ở cột {@code orders.status} (SMALLINT 0..4). */
public enum OrderStatus {
    NEW(0, "Đơn hàng mới"),
    STORED(1, "Lưu kho"),
    DELIVERED(2, "Giao thành công"),
    FAILED(3, "Giao thất bại"),
    RETURNED(4, "Hoàn hàng");

    private final short value;
    private final String label;

    OrderStatus(int value, String label) {
        this.value = (short) value;
        this.label = label;
    }

    public short value() {
        return value;
    }

    public String label() {
        return label;
    }

    /** Chỉ đơn Lưu kho hoặc Giao thất bại mới được xác nhận giao (FR-08, SYSS-1101). */
    public boolean canConfirmDelivery() {
        return this == STORED || this == FAILED;
    }

    /** Chỉ in nhãn cho đơn Lưu kho hoặc Giao thất bại (Q-11, SYSS-0014). */
    public boolean canPrintLabel() {
        return this == STORED || this == FAILED;
    }

    public static OrderStatus of(short value) {
        return Arrays.stream(values())
                .filter(s -> s.value == value)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown order status: " + value));
    }
}
