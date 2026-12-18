package com.hhl.wms.common.validation;

/** Hai bên của 1 đơn: Nhà cung cấp (NCC) và Bên nhận hàng (BNH). */
public enum PartyRole {
    SUPPLIER("supplier", "NCC"),
    RECEIVER("receiver", "BNH");

    private final String jsonName;
    private final String label;

    PartyRole(String jsonName, String label) {
        this.jsonName = jsonName;
        this.label = label;
    }

    /** Tên object trong JSON request (API-05). */
    public String jsonName() {
        return jsonName;
    }

    /** Hậu tố trong tên cột file import, ví dụ "NCC" trong "SĐT NCC". */
    public String label() {
        return label;
    }
}
