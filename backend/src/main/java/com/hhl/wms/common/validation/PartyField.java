package com.hhl.wms.common.validation;

/** 6 thông tin của 1 bên (thiết kế 2.5.4 item ① → ⑥, cột B → G / H → M của file import). */
public enum PartyField {
    NAME("name", "Tên"),
    ADDRESS("address", "Địa chỉ"),
    PHONE("phone", "SĐT"),
    EMAIL("email", "Email"),
    LATITUDE("latitude", "Vĩ độ"),
    LONGITUDE("longitude", "Kinh độ");

    private final String jsonName;
    private final String label;

    PartyField(String jsonName, String label) {
        this.jsonName = jsonName;
        this.label = label;
    }

    public String jsonName() {
        return jsonName;
    }

    /** Tiền tố tên cột file import, ví dụ "SĐT" trong "SĐT NCC". */
    public String label() {
        return label;
    }
}
